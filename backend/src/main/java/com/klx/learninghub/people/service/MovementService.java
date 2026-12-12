package com.klx.learninghub.people.service;

import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.service.AuditService;
import com.klx.learninghub.core.service.ConfigService;
import com.klx.learninghub.people.domain.BusinessUnit;
import com.klx.learninghub.people.domain.Employee;
import com.klx.learninghub.people.domain.EmployeeEmailAlias;
import com.klx.learninghub.people.domain.EmployeeMovement;
import com.klx.learninghub.people.repository.BuAliasRepository;
import com.klx.learninghub.people.repository.BusinessUnitRepository;
import com.klx.learninghub.people.repository.EmployeeEmailAliasRepository;
import com.klx.learninghub.people.repository.EmployeeMovementRepository;
import com.klx.learninghub.people.repository.EmployeeRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Movimentos de RH (Employee_Movements). Cada MovementID é aplicado no máximo UMA vez, e só se a data efetiva
 * não for posterior à data de referência (FD 3.3/4.1). Cada movimento corre na sua própria transação: se for
 * rejeitado, nada dele fica gravado e os restantes seguem. A identidade da pessoa é preservada (mesmo employee_id,
 * mesmo ifcam_external_id); quando o email muda, o antigo fica como alias para continuar a resolver para a pessoa.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MovementService {

    public enum Status { APPLIED, ALREADY_APPLIED, NOT_YET_EFFECTIVE, REJECTED }

    public record Result(String movementId, String scenario, Status status, String detail, Long employeeId) {
    }

    public record MovementView(String movementId, String scenario, LocalDate effectiveDate, String state,
                               Instant appliedAt, Long employeeId, String employeeName, List<String> changedFields) {
    }

    private final EmployeeMovementRepository movements;
    private final EmployeeRepository employees;
    private final EmployeeEmailAliasRepository aliases;
    private final BusinessUnitRepository businessUnits;
    private final BuAliasRepository buAliases;
    private final IdentityResolver identity;
    private final AuditService audit;
    private final ConfigService config;
    private final Clock clock;
    private final PlatformTransactionManager txManager;

    @Transactional(readOnly = true)
    public List<MovementView> list() {
        LocalDate ref = config.referenceDate();
        return movements.findAllByOrderByMovementIdAsc().stream().map(m -> new MovementView(
                m.getMovementId(), m.getScenario(), m.getEffectiveDate(),
                m.getAppliedAt() != null ? "APPLIED" : m.getEffectiveDate().isAfter(ref) ? "NOT_YET_EFFECTIVE" : "PENDING",
                m.getAppliedAt(), m.getEmployee() == null ? null : m.getEmployee().getEmployeeId(),
                m.getEmployee() != null ? m.getEmployee().getFullName()
                        : java.util.Objects.toString(m.getAfterJson().getOrDefault("Full Name", m.getBeforeJson().get("Full Name")), null),
                m.getAfterJson().entrySet().stream()
                        .filter(e -> !java.util.Objects.equals(e.getValue(), m.getBeforeJson().get(e.getKey())))
                        .map(Map.Entry::getKey).sorted().toList())).toList();
    }

    /** Aplica todos os movimentos elegíveis. Repetir a chamada não altera nada. */
    public List<Result> applyAll() {
        LocalDate ref = config.referenceDate();
        List<String> ids = movements.findAllByOrderByMovementIdAsc().stream().map(EmployeeMovement::getMovementId).toList();
        return ids.stream().map(id -> applyOne(id, ref)).toList();
    }

    public Result apply(String movementId) {
        if (!movements.existsById(movementId)) {
            throw new ApiException.NotFound("HR movement not found: " + movementId);
        }
        return applyOne(movementId, config.referenceDate());
    }

    private Result applyOne(String movementId, LocalDate ref) {
        try {
            return new TransactionTemplate(txManager).execute(tx -> doApply(movementId, ref));
        } catch (ApiException.BusinessRule e) {
            log.warn("Movimento {} rejeitado: {}", movementId, e.getMessage());
            String scenario = movements.findById(movementId).map(EmployeeMovement::getScenario).orElse(null);
            return new Result(movementId, scenario, Status.REJECTED, e.getMessage(), null);
        }
    }

    private Result doApply(String movementId, LocalDate ref) {
        EmployeeMovement m = movements.lockById(movementId)
                .orElseThrow(() -> new ApiException.NotFound("HR movement not found: " + movementId));
        Long linked = m.getEmployee() == null ? null : m.getEmployee().getEmployeeId();
        if (m.getAppliedAt() != null) {
            return new Result(movementId, m.getScenario(), Status.ALREADY_APPLIED, "Já aplicado em " + m.getAppliedAt() + ".", linked);
        }
        if (m.getEffectiveDate().isAfter(ref)) {
            return new Result(movementId, m.getScenario(), Status.NOT_YET_EFFECTIVE,
                    "Efetivo em " + m.getEffectiveDate() + ", depois da data de referência " + ref + ".", linked);
        }

        Map<String, Object> after = m.getAfterJson();
        boolean created = false;
        Employee target = locateTarget(m);
        if (target == null) {
            target = new Employee();
            created = true;
        }

        Map<String, Object> beforeAudit = new LinkedHashMap<>();
        Map<String, Object> afterAudit = new LinkedHashMap<>();
        Set<String> notes = new HashSet<>();
        for (Map.Entry<String, Object> change : after.entrySet()) {
            String key = change.getKey();
            String value = MovementFields.norm(change.getValue());
            Object oldValue;
            switch (key) {
                case "Email K Lx" -> oldValue = applyEmail(target, value, movementId);
                case "Business Unit" -> oldValue = applyBusinessUnit(target, value);
                case "Manager Email" -> oldValue = applyManager(target, value, notes);
                default -> oldValue = applySimple(target, key, value);
            }
            String oldNorm = MovementFields.norm(oldValue);
            MovementFields.Field simple = MovementFields.SIMPLE.get(key);
            String newNorm = simple != null ? MovementFields.norm(simple.get().apply(target)) : value;   // datas já normalizadas
            if (!java.util.Objects.equals(oldNorm, newNorm) || created) {
                beforeAudit.put(key, oldNorm);
                afterAudit.put(key, newNorm);
            }
        }
        if (created) {
            requireForNewJoiner(target);
        }
        target = employees.save(target);

        m.setEmployee(target);
        m.setAppliedAt(Instant.now(clock));
        movements.save(m);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("scenario", m.getScenario());
        details.put("employeeId", target.getEmployeeId());
        details.put("effectiveDate", m.getEffectiveDate().toString());
        details.put("referenceDate", ref.toString());
        details.put("created", created);
        if (!notes.isEmpty()) {
            details.put("notes", new ArrayList<>(notes));
        }
        audit.record("MOVEMENT_APPLIED", "employee_movement", movementId, beforeAudit, afterAudit, details);

        String detail = created ? "Pessoa criada." : afterAudit.isEmpty() ? "Sem alterações de negócio." : afterAudit.size() + " campo(s) alterado(s).";
        return new Result(movementId, m.getScenario(), Status.APPLIED, detail, target.getEmployeeId());
    }

    /** Pessoa-alvo: a ligada ao movimento; senão resolve-se pelo email "antes"; sem identidade prévia, é um novo ingresso. */
    private Employee locateTarget(EmployeeMovement m) {
        if (m.getEmployee() != null) {
            return employees.findById(m.getEmployee().getEmployeeId()).orElseThrow();
        }
        if (m.getEmployeeEmailBefore() != null && !m.getEmployeeEmailBefore().isBlank()) {
            var r = identity.resolve(m.getEmployeeEmailBefore());
            if (!r.found()) {
                throw new ApiException.BusinessRule("MOVEMENT_IDENTITY_UNRESOLVED",
                        "Identity " + r.status() + " for '" + m.getEmployeeEmailBefore() + "'. The HR movement was not applied.");
            }
            return employees.findById(r.employeeId()).orElseThrow();
        }
        Object email = m.getAfterJson().get("Email K Lx");
        if (email != null) {
            var r = identity.resolve(email.toString());
            if (r.found()) {
                return employees.findById(r.employeeId()).orElseThrow();   // já existe: apenas fica ligado, não duplica
            }
            if (r.status() == IdentityResolver.Status.AMBIGUOUS) {
                throw new ApiException.BusinessRule("MOVEMENT_IDENTITY_AMBIGUOUS", "The email address '" + email + "' matches more than one employee.");
            }
        }
        return null;
    }

    private static void requireForNewJoiner(Employee e) {
        if (e.getPrimaryEmail() == null || e.getFullName() == null || e.getEmployeeType() == null) {
            throw new ApiException.BusinessRule("MOVEMENT_INCOMPLETE_JOINER",
                    "Um novo ingresso precisa de Email K Lx, Full Name e Employee Type.");
        }
    }

    private Object applySimple(Employee e, String key, String value) {
        MovementFields.Field f = MovementFields.SIMPLE.get(key);
        if (f != null) {
            Object old = f.get().apply(e);
            f.set().accept(e, value);
            return old;
        }
        Map<String, Object> extra = new HashMap<>(e.getHrExtra());
        Object old = extra.put(key, value);
        e.setHrExtra(extra);
        return old;
    }

    private Object applyEmail(Employee e, String newEmail, String movementId) {
        String old = e.getPrimaryEmail();
        if (newEmail == null) {
            throw new ApiException.BusinessRule("MOVEMENT_INVALID_VALUE", "KLx email is required.");
        }
        String normalized = newEmail.toLowerCase(Locale.ROOT);
        if (old != null && old.equalsIgnoreCase(normalized)) {
            return old;
        }
        var r = identity.resolve(normalized);
        boolean takenByOther = !r.candidates().isEmpty()
                && (e.getEmployeeId() == null || !r.candidates().equals(Set.of(e.getEmployeeId())));
        if (takenByOther) {
            throw new ApiException.BusinessRule("MOVEMENT_EMAIL_CONFLICT",
                    "The email address '" + normalized + "' belongs to another employee. The HR movement was not applied.");
        }
        if (old != null && !aliases.existsById(old.toLowerCase(Locale.ROOT))) {
            EmployeeEmailAlias alias = new EmployeeEmailAlias();
            alias.setEmail(old.toLowerCase(Locale.ROOT));
            alias.setEmployee(e);
            alias.setOrigin("MOVEMENT:" + movementId);
            aliases.save(alias);
        }
        e.setPrimaryEmail(normalized);
        e.setEmailKlx(normalized);
        return old;
    }

    private Object applyBusinessUnit(Employee e, String raw) {
        String old = e.getPrimaryBu() == null ? null : e.getPrimaryBu().getBuCode();
        if (raw == null) {
            e.setPrimaryBu(null);
            e.setPrimaryBuRaw(null);
            return old;
        }
        BusinessUnit bu = resolveBu(raw).orElseThrow(() -> new ApiException.BusinessRule("MOVEMENT_UNKNOWN_BU",
                "Unknown business unit '" + raw + "'. No matching alias was found and the HR movement was not applied."));
        e.setPrimaryBu(bu);
        e.setPrimaryBuRaw(raw);
        return old;
    }

    private Optional<BusinessUnit> resolveBu(String raw) {
        return businessUnits.findAll().stream().filter(b -> b.getBuCode().equalsIgnoreCase(raw)).findFirst()
                .or(() -> buAliases.findAll().stream().filter(a -> a.getSourceName().equalsIgnoreCase(raw))
                        .map(a -> a.getBusinessUnit()).findFirst());
    }

    private Object applyManager(Employee e, String newEmail, Set<String> notes) {
        String old = e.getManagerEmailRaw();
        if (newEmail == null) {
            e.setManager(null);
            e.setManagerEmailRaw(null);
            return old;
        }
        var r = identity.resolve(newEmail);
        if (r.found()) {
            Employee manager = employees.findById(r.employeeId()).orElseThrow();
            rejectIfCycle(e, manager);
            e.setManager(manager);
        } else {
            e.setManager(null);   // gestor por resolver nunca concede acesso; fica a referência bruta
            notes.add("Gestor '" + newEmail + "' não resolvido (" + r.status() + "): ligação não criada.");
        }
        e.setManagerEmailRaw(newEmail);
        return old;
    }

    private static void rejectIfCycle(Employee e, Employee newManager) {
        Set<Long> seen = new HashSet<>();
        for (Employee cur = newManager; cur != null; cur = cur.getManager()) {
            if (e.getEmployeeId() != null && e.getEmployeeId().equals(cur.getEmployeeId())) {
                throw new ApiException.BusinessRule("MOVEMENT_MANAGER_CYCLE",
                        "The manager change would create a reporting cycle. The HR movement was not applied.");
            }
            if (!seen.add(cur.getEmployeeId())) {
                break;
            }
        }
    }
}
