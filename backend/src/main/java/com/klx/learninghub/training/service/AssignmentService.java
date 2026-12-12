package com.klx.learninghub.training.service;

import com.klx.learninghub.catalog.service.CatalogService;
import com.klx.learninghub.catalog.service.CatalogService.CourseFact;
import com.klx.learninghub.core.domain.NotificationType;
import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.core.service.AuditService;
import com.klx.learninghub.core.service.ConfigService;
import com.klx.learninghub.core.service.NotificationService;
import com.klx.learninghub.people.service.ActivePopulationService;
import com.klx.learninghub.people.service.ActivePopulationService.PersonFact;
import com.klx.learninghub.people.service.EmployeeAccess;
import com.klx.learninghub.people.service.HierarchyService;
import com.klx.learninghub.shared.domain.AppRole;
import com.klx.learninghub.training.domain.AssignmentType;
import com.klx.learninghub.training.service.compliance.ObligationSyncService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Atribuições, recomendações e inscrições voluntárias (AT01). Só as OBRIGATÓRIAS (com prazo) criam obrigação e entram no
 * denominador da conformidade; recomendações (aceites ou não) e inscrições voluntárias ficam visíveis mas nunca contam.
 * Nada se apaga: cada atribuição fica como histórico (e na auditoria). A data de atribuição é a data de referência configurada.
 */
@Service
@RequiredArgsConstructor
public class AssignmentService {

    /** Seleção de pessoas: ids explícitos e/ou filtros sobre a população ativa (a união, sem repetições). */
    public record Selection(List<Long> employeeIds, String businessUnit, String hrRoleRegex, Boolean internal) {
    }

    public record AssignRequest(String courseId, AssignmentType type, LocalDate targetDate, List<Long> employeeIds, String businessUnit,
                                String hrRoleRegex, Boolean internal) {
    }

    public record Line(String assignmentId, Long employeeId, String courseId, String courseTitle, AssignmentType type, LocalDate assignedDate,
                       LocalDate targetDate, Long assignedBy, java.time.Instant acceptedAt, UUID bulkBatchId, String provenance) {
    }

    public record Skipped(Long employeeId, String reason) {
    }

    public record AssignResult(UUID batchId, int requested, List<Line> created, List<Skipped> skipped) {
    }

    public record AcceptResult(int accepted, List<Line> assignments) {
    }

    public record Page(List<Line> items, int page, int size, long totalElements) {
    }

    private final JdbcTemplate jdbc;
    private final CatalogService catalog;
    private final ConfigService config;
    private final ActivePopulationService population;
    private final HierarchyService hierarchy;
    private final EmployeeAccess access;
    private final NotificationService notifications;
    private final AuditService audit;
    private final ObligationSyncService sync;

    // ---------------------------------------------------------------- atribuir (Training em lote, Manager à equipa)

    @Transactional
    public AssignResult assign(Session actor, AssignRequest in) {
        if (in.courseId() == null || in.courseId().isBlank()) {
            throw new ApiException.BadRequest("COURSE_REQUIRED", "Indique o curso.");
        }
        if (in.type() != AssignmentType.MANDATORY && in.type() != AssignmentType.RECOMMENDATION) {
            throw new ApiException.BadRequest("INVALID_TYPE", "O tipo tem de ser MANDATORY ou RECOMMENDATION (a inscrição voluntária é feita pelo próprio).");
        }
        if (in.type() == AssignmentType.MANDATORY && in.targetDate() == null) {
            throw new ApiException.BusinessRule("TARGET_DATE_REQUIRED", "Uma atribuição obrigatória exige data-alvo.");
        }
        if (in.type() == AssignmentType.RECOMMENDATION && in.targetDate() != null) {
            throw new ApiException.BadRequest("TARGET_DATE_NOT_ALLOWED", "Uma recomendação não tem data-alvo.");
        }
        CourseFact course = catalog.requireActiveFact(in.courseId());
        List<PersonFact> people = select(actor, new Selection(in.employeeIds(), in.businessUnit(), in.hrRoleRegex(), in.internal()));

        LocalDate ref = config.referenceDate();
        UUID batch = UUID.randomUUID();
        List<Line> created = new ArrayList<>();
        List<Skipped> skipped = new ArrayList<>();
        for (PersonFact p : people) {
            String reason = duplicateReason(p.employeeId(), course.courseId(), in.type());
            if (reason != null) {
                skipped.add(new Skipped(p.employeeId(), reason));
                continue;
            }
            String id = insert(p.employeeId(), course.courseId(), in.type(), ref, in.targetDate(), actor.employeeId(), null, batch, "api");
            Line line = line(id);
            created.add(line);
            audit.record("ASSIGNMENT_CREATED", "training_assignment", id, null, snapshot(line), Map.of("batchId", batch.toString()));
            boolean mandatory = in.type() == AssignmentType.MANDATORY;
            notifications.send(p.employeeId(), AppRole.EMPLOYEE, mandatory ? NotificationType.MANDATORY_ASSIGNMENT : NotificationType.RECOMMENDATION,
                    "training_assignment", id, (mandatory ? "assignment:" : "recommendation:") + id,
                    mandatory ? "Formação obrigatória atribuída: " + course.title() + ", até " + in.targetDate() + "."
                            : "Recomendação de formação: " + course.title() + ".", actor.employeeId());
        }
        if (in.type() == AssignmentType.MANDATORY && !created.isEmpty()) {
            sync.syncIfInitialized("assignment");
        }
        return new AssignResult(batch, people.size(), created, skipped);
    }

    private List<PersonFact> select(Session actor, Selection sel) {
        boolean hasIds = sel.employeeIds() != null && !sel.employeeIds().isEmpty();
        boolean hasFilter = sel.businessUnit() != null || sel.hrRoleRegex() != null || sel.internal() != null;
        if (!hasIds && !hasFilter) {
            throw new ApiException.BadRequest("NO_SELECTION", "Indique pessoas (employeeIds) e/ou um filtro (businessUnit, hrRoleRegex, internal).");
        }
        Pattern role = null;
        if (sel.hrRoleRegex() != null) {
            try {
                role = Pattern.compile(sel.hrRoleRegex(), Pattern.CASE_INSENSITIVE);
            } catch (PatternSyntaxException e) {
                throw new ApiException.BadRequest("INVALID_REGEX", "Expressão regular inválida em hrRoleRegex.");
            }
        }
        Set<Long> scope = actor.role() == AppRole.MANAGER ? hierarchy.directReportIds(actor.employeeId()) : null;
        if (actor.role() == AppRole.MANAGER && hasIds) {
            for (Long id : sel.employeeIds()) {
                if (!scope.contains(id)) {
                    throw new ApiException.Forbidden("O colaborador " + id + " não é um subordinado direto.");
                }
            }
        }
        List<PersonFact> active = population.activeFacts();
        Map<Long, PersonFact> chosen = new LinkedHashMap<>();
        if (hasIds) {
            Map<Long, PersonFact> byId = new LinkedHashMap<>();
            active.forEach(p -> byId.put(p.employeeId(), p));
            for (Long id : new LinkedHashSet<>(sel.employeeIds())) {
                PersonFact p = byId.get(id);
                if (p == null) {
                    throw new ApiException.BusinessRule("EMPLOYEE_NOT_ACTIVE", "O colaborador " + id + " não está ativo na data de referência.");
                }
                chosen.put(id, p);
            }
        }
        if (hasFilter) {
            Pattern rx = role;
            for (PersonFact p : active) {
                if (scope != null && !scope.contains(p.employeeId())) {
                    continue;
                }
                if (sel.businessUnit() != null && !sel.businessUnit().equalsIgnoreCase(p.businessUnit() == null ? "Unknown" : p.businessUnit())) {
                    continue;
                }
                if (sel.internal() != null && sel.internal() != p.internal()) {
                    continue;
                }
                if (rx != null && !rx.matcher(p.hrRole() == null ? "" : p.hrRole()).find()) {
                    continue;
                }
                chosen.putIfAbsent(p.employeeId(), p);
            }
        }
        if (chosen.isEmpty()) {
            throw new ApiException.BusinessRule("EMPTY_SELECTION", "A seleção não corresponde a nenhuma pessoa ativa.");
        }
        return new ArrayList<>(chosen.values());
    }

    /** Já tem uma obrigatória para o curso, ou uma recomendação ainda por aceitar? Repetir não cria histórico duplicado. */
    private String duplicateReason(Long employeeId, String courseId, AssignmentType type) {
        Long n = jdbc.queryForObject("select count(*) from training_assignment where employee_id = ? and course_id = ? and type = ?::assignment_type"
                + (type == AssignmentType.RECOMMENDATION ? " and accepted_at is null" : ""), Long.class, employeeId, courseId, type.name());
        return n != null && n > 0 ? (type == AssignmentType.MANDATORY ? "ALREADY_MANDATORY" : "RECOMMENDATION_ALREADY_PENDING") : null;
    }

    // ---------------------------------------------------------------- aceitar recomendações e inscrição voluntária

    @Transactional
    public Line accept(Session s, String assignmentId) {
        Line a = find(assignmentId);
        if (!a.employeeId().equals(s.employeeId())) {
            throw new ApiException.Forbidden("Só pode aceitar as suas próprias recomendações.");
        }
        if (a.type() != AssignmentType.RECOMMENDATION) {
            throw new ApiException.BusinessRule("NOT_A_RECOMMENDATION", "Só as recomendações se aceitam.");
        }
        if (a.acceptedAt() == null) {
            jdbc.update("update training_assignment set accepted_at = now() where assignment_id = ?", assignmentId);
            audit.record("RECOMMENDATION_ACCEPTED", "training_assignment", assignmentId, null, snapshot(line(assignmentId)), null);
        }
        return line(assignmentId);
    }

    @Transactional
    public AcceptResult acceptAll(Session s) {
        List<String> ids = jdbc.queryForList("select assignment_id from training_assignment where employee_id = ? and type = 'RECOMMENDATION' "
                + "and accepted_at is null order by assignment_id", String.class, s.employeeId());
        ids.forEach(id -> accept(s, id));
        return new AcceptResult(ids.size(), ids.stream().map(this::line).toList());
    }

    /** Inscrição voluntária: só em cursos ativos e GRÁTIS, sem aprovação. Um curso pago exige um pedido (AT09). */
    @Transactional
    public Line enrolVoluntarily(Session s, String courseId) {
        CourseFact course = catalog.requireActiveFact(courseId);
        if (course.costEur() != null && course.costEur().compareTo(BigDecimal.ZERO) > 0) {
            throw new ApiException.BusinessRule("PAID_COURSE_REQUIRES_REQUEST", "O curso tem custo: submeta um pedido de aprovação.");
        }
        List<String> existing = jdbc.queryForList("select assignment_id from training_assignment where employee_id = ? and course_id = ? and type = 'VOLUNTARY'",
                String.class, s.employeeId(), courseId);
        if (!existing.isEmpty()) {
            return line(existing.get(0));
        }
        String id = insert(s.employeeId(), courseId, AssignmentType.VOLUNTARY, config.referenceDate(), null, s.employeeId(), true, null, "api");
        audit.record("VOLUNTARY_ENROLMENT", "training_assignment", id, null, snapshot(line(id)), null);
        return line(id);
    }

    /** Usado pelo fluxo de aprovações: a atribuição que nasce de um pedido aprovado (VOLUNTARY, nunca entra na conformidade). */
    @Transactional
    public String createFromApprovedRequest(Long employeeId, String courseId, String requestId) {
        return insert(employeeId, courseId, AssignmentType.VOLUNTARY, config.referenceDate(), null, null, true, null, "request:" + requestId);
    }

    // ---------------------------------------------------------------- consultas

    @Transactional(readOnly = true)
    public List<Line> forEmployee(Session s, Long employeeId, AssignmentType type) {
        access.requireView(s, employeeId);
        return jdbc.query(SELECT + " where a.employee_id = ?" + (type == null ? "" : " and a.type = '" + type.name() + "'::assignment_type")
                + " order by a.assigned_date desc, a.assignment_id desc", MAPPER, employeeId);
    }

    @Transactional(readOnly = true)
    public Page search(Long employeeId, String courseId, AssignmentType type, int page, int size) {
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" where 1=1");
        if (employeeId != null) {
            where.append(" and a.employee_id = ?");
            args.add(employeeId);
        }
        if (courseId != null) {
            where.append(" and a.course_id = ?");
            args.add(courseId);
        }
        if (type != null) {
            where.append(" and a.type = ?::assignment_type");
            args.add(type.name());
        }
        Long total = jdbc.queryForObject("select count(*) from training_assignment a" + where, Long.class, args.toArray());
        int sz = Math.min(Math.max(size, 1), 200);
        int pg = Math.max(page, 0);
        args.add(sz);
        args.add(pg * sz);
        return new Page(jdbc.query(SELECT + where + " order by a.assigned_date desc, a.assignment_id desc limit ? offset ?", MAPPER, args.toArray()),
                pg, sz, total == null ? 0 : total);
    }

    @Transactional(readOnly = true)
    public Line get(Session s, String assignmentId) {
        Line a = find(assignmentId);
        access.requireView(s, a.employeeId());
        return a;
    }

    // ---------------------------------------------------------------- internos

    private static final String SELECT = "select a.assignment_id, a.employee_id, a.course_id, c.title, a.type::text, a.assigned_date, a.target_date, a.assigned_by, "
            + "a.accepted_at, a.bulk_batch_id, a.provenance from training_assignment a join course c using (course_id)";

    private static final org.springframework.jdbc.core.RowMapper<Line> MAPPER = (rs, i) -> new Line(rs.getString(1), rs.getLong(2), rs.getString(3),
            rs.getString(4), AssignmentType.valueOf(rs.getString(5)), rs.getObject(6, LocalDate.class), rs.getObject(7, LocalDate.class),
            rs.getObject(8) == null ? null : rs.getLong(8), rs.getTimestamp(9) == null ? null : rs.getTimestamp(9).toInstant(),
            (UUID) rs.getObject(10), rs.getString(11));

    private Line find(String id) {
        List<Line> l = jdbc.query(SELECT + " where a.assignment_id = ?", MAPPER, id);
        if (l.isEmpty()) {
            throw new ApiException.NotFound("Atribuição não encontrada.");
        }
        return l.get(0);
    }

    private Line line(String id) {
        return find(id);
    }

    private String insert(Long employeeId, String courseId, AssignmentType type, LocalDate assigned, LocalDate target, Long by, Boolean accepted,
                          UUID batch, String provenance) {
        jdbc.execute("select pg_advisory_xact_lock(7002)");
        String id = jdbc.queryForObject("select 'A' || lpad((coalesce(max(substr(assignment_id, 2)::int), 0) + 1)::text, 4, '0') "
                + "from training_assignment where assignment_id ~ '^A[0-9]+$'", String.class);
        jdbc.update("insert into training_assignment (assignment_id, employee_id, course_id, type, assigned_date, target_date, assigned_by, accepted_at, bulk_batch_id, provenance) "
                + "values (?, ?, ?, ?::assignment_type, ?, ?, ?, " + (Boolean.TRUE.equals(accepted) ? "now()" : "null") + ", ?, ?)",
                id, employeeId, courseId, type.name(), assigned, target, by, batch, provenance);
        return id;
    }

    private static Map<String, Object> snapshot(Line l) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("assignmentId", l.assignmentId());
        m.put("employeeId", l.employeeId());
        m.put("courseId", l.courseId());
        m.put("type", l.type().name());
        m.put("assignedDate", String.valueOf(l.assignedDate()));
        m.put("targetDate", l.targetDate() == null ? null : l.targetDate().toString());
        m.put("acceptedAt", l.acceptedAt() == null ? null : l.acceptedAt().toString());
        return m;
    }
}
