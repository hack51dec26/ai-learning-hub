package com.klx.learninghub.training.service;

import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.core.service.AuditService;
import com.klx.learninghub.core.service.ConfigService;
import com.klx.learninghub.people.service.EmployeeAccess;
import com.klx.learninghub.training.domain.ComplianceStatus;
import com.klx.learninghub.training.domain.ValidationState;
import com.klx.learninghub.training.service.compliance.ComplianceEngine;
import com.klx.learninghub.training.service.compliance.ComplianceRules;
import com.klx.learninghub.training.service.compliance.ObligationSyncService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Certificações (AT08). O colaborador regista com evidência obrigatória; a Training valida. Só uma certificação VALIDADA e relevante
 * para o cargo cria obrigação (o motor de conformidade aplica a janela de aviso e o prazo de expiração). Uma renovação liga-se
 * explicitamente à anterior; enquanto não for validada (ou se for rejeitada) a anterior continua a contar, e quando a Training
 * valida a renovação ela substitui a anterior a partir dessa data. Ambos os registos e a ligação ficam preservados.
 */
@Service
@RequiredArgsConstructor
public class CertificationService {

    public record RegisterRequest(String name, String issuer, LocalDate obtainedDate, LocalDate expirationDate, Boolean roleRelevant,
                                  String evidenceReference, BigDecimal costEur, String replacesCertificationId) {
    }

    public record ValidationRequest(ValidationState decision, Boolean roleRelevant, String comment) {
    }

    /**
     * @param inForce       conta como obrigação hoje
     * @param status        por que razão não conta: PENDING, REJECTED, NOT_RELEVANT, REPLACED; ou IN_FORCE
     * @param compliance    conformidade (só se em vigor)
     * @param replacedBy    renovação validada que a substituiu
     * @param requestId     pedido de aprovação, quando a certificação é paga
     */
    public record View(String certificationId, Long employeeId, String name, String issuer, LocalDate obtainedDate, LocalDate expirationDate,
                       boolean roleRelevant, ValidationState validationState, String evidenceReference, BigDecimal costEur,
                       String replacesCertificationId, Long validatedBy, LocalDate validatedAt, boolean inForce, String status,
                       ComplianceStatus compliance, Long daysToExpiry, String replacedBy, String requestId,
                       String employeeName, String businessUnit, ComplianceStatus expiryStatus) {
    }

    private final JdbcTemplate jdbc;
    private final ConfigService config;
    private final EmployeeAccess access;
    private final AuditService audit;
    private final RequestService requests;
    private final ComplianceEngine engine;
    private final ObligationSyncService sync;

    @Transactional
    public View register(Session s, RegisterRequest in) {
        List<String> errors = new ArrayList<>();
        if (in.name() == null || in.name().isBlank()) {
            errors.add("Name is required.");
        }
        if (in.evidenceReference() == null || in.evidenceReference().isBlank()) {
            errors.add("Evidence reference is required.");
        }
        if (in.obtainedDate() == null) {
            errors.add("Date awarded is required.");
        }
        if (in.obtainedDate() != null && in.expirationDate() != null && in.expirationDate().isBefore(in.obtainedDate())) {
            errors.add("Expiry date must be on or after the date awarded.");
        }
        if (in.costEur() != null && in.costEur().signum() < 0) {
            errors.add("Cost must be zero or greater.");
        }
        if (!errors.isEmpty()) {
            throw new ApiException.BadRequest("VALIDATION_FAILED", String.join("; ", errors));
        }
        if (in.replacesCertificationId() != null && !in.replacesCertificationId().isBlank()) {
            List<Long> owner = jdbc.queryForList("select employee_id from certification where certification_id = ?", Long.class, in.replacesCertificationId());
            if (owner.isEmpty()) {
                throw new ApiException.BadRequest("REPLACED_NOT_FOUND", "The certification to renew was not found.");
            }
            if (!owner.get(0).equals(s.employeeId())) {
                throw new ApiException.Forbidden("You can renew only your own certifications.");
            }
        }
        jdbc.execute("select pg_advisory_xact_lock(7004)");
        String id = jdbc.queryForObject("select 'CERT' || lpad((coalesce(max(substr(certification_id, 5)::int), 0) + 1)::text, 3, '0') from certification "
                + "where certification_id ~ '^CERT[0-9]+$'", String.class);
        BigDecimal cost = in.costEur() == null ? BigDecimal.ZERO : in.costEur();
        jdbc.update("insert into certification (certification_id, employee_id, name, issuer, obtained_date, expiration_date, role_relevant, validation_state, "
                + "evidence_reference, cost_eur, replaces_certification_id, provenance) values (?, ?, ?, ?, ?, ?, ?, 'PENDING', ?, ?, ?, 'api')",
                id, s.employeeId(), in.name().trim(), in.issuer(), in.obtainedDate(), in.expirationDate(), Boolean.TRUE.equals(in.roleRelevant()),
                in.evidenceReference().trim(), cost, in.replacesCertificationId() == null || in.replacesCertificationId().isBlank() ? null : in.replacesCertificationId());
        audit.record("CERTIFICATION_REGISTERED", "certification", id, null, snapshot(view(id)), null);
        if (cost.signum() > 0) {
            requests.submitForCertification(s, id, cost, "Certificação paga: " + in.name().trim());
        }
        return view(id);
    }

    @Transactional
    public View validate(Session training, String certificationId, ValidationRequest in) {
        if (in.decision() != ValidationState.VALIDATED && in.decision() != ValidationState.REJECTED) {
            throw new ApiException.BadRequest("DECISION_REQUIRED", "Choose VALIDATED or REJECTED.");
        }
        View before = view(certificationId);
        if (before.validationState() != ValidationState.PENDING) {
            throw new ApiException.BusinessRule("ALREADY_DECIDED", "The certification is already " + before.validationState() + ".");
        }
        if (training.employeeId().equals(before.employeeId())) {
            throw new ApiException.Forbidden("You cannot validate your own certification.");
        }
        if (before.requestId() != null && in.decision() == ValidationState.VALIDATED) {
            var req = requests.load(before.requestId());
            if (req.state() != com.klx.learninghub.training.domain.RequestState.APPROVED) {
                throw new ApiException.BusinessRule("APPROVAL_NOT_COMPLETED", "Validation requires approval of paid certification request " + before.requestId() + ".");
            }
        }
        boolean relevant = in.roleRelevant() != null ? in.roleRelevant() : before.roleRelevant();
        jdbc.update("update certification set validation_state = ?::validation_state, validated_by = ?, validated_at = ?, role_relevant = ? where certification_id = ?",
                in.decision().name(), training.employeeId(), config.referenceDate(), relevant, certificationId);
        View after = view(certificationId);
        audit.record(in.decision() == ValidationState.VALIDATED ? "CERTIFICATION_VALIDATED" : "CERTIFICATION_REJECTED", "certification", certificationId,
                snapshot(before), snapshot(after), in.comment() == null ? null : Map.of("comment", in.comment()));
        sync.syncIfInitialized("certification");
        return after;
    }

    @Transactional(readOnly = true)
    public List<View> forEmployee(Session s, Long employeeId) {
        access.requireView(s, employeeId);
        return jdbc.queryForList("select certification_id from certification where employee_id = ? order by obtained_date desc nulls last, certification_id", String.class, employeeId)
                .stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public List<View> search(ValidationState state, int limit) {
        return jdbc.queryForList("select certification_id from certification where (?::text is null or validation_state::text = ?) "
                + "order by certification_id limit ?", String.class, state == null ? null : state.name(), state == null ? null : state.name(), Math.min(Math.max(limit, 1), 500))
                .stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public View get(Session s, String certificationId) {
        View v = view(certificationId);
        access.requireView(s, v.employeeId());
        return v;
    }

    /** Visão com o motivo de contar ou não e a conformidade das que estão em vigor (mesmas regras do motor). */
    View view(String id) {
        List<Map<String, Object>> rows = jdbc.queryForList("select certification_id, employee_id, name, issuer, obtained_date, expiration_date, role_relevant, "
                + "validation_state::text vs, evidence_reference, cost_eur, replaces_certification_id, validated_by, validated_at, e.full_name employee_name, e.primary_bu bu_code " +
                "from certification c join employee e using (employee_id) where c.certification_id = ?", id);
        if (rows.isEmpty()) {
            throw new ApiException.NotFound("Certification not found.");
        }
        Map<String, Object> r = rows.get(0);
        ValidationState vs = ValidationState.valueOf((String) r.get("vs"));
        boolean relevant = (Boolean) r.get("role_relevant");
        LocalDate validatedAt = r.get("validated_at") == null ? null : ((java.sql.Date) r.get("validated_at")).toLocalDate();
        LocalDate exp = r.get("expiration_date") == null ? null : ((java.sql.Date) r.get("expiration_date")).toLocalDate();
        var params = engine.params();
        LocalDate ref = params.referenceDate();
        List<String> renewals = jdbc.queryForList("select certification_id from certification where replaces_certification_id = ? and validation_state = 'VALIDATED' "
                + "and role_relevant and validated_at <= ? order by validated_at, certification_id", String.class, id, ref);
        String status;
        if (vs == ValidationState.PENDING) {
            status = "PENDING";
        } else if (vs == ValidationState.REJECTED) {
            status = "REJECTED";
        } else if (!relevant) {
            status = "NOT_RELEVANT";
        } else if (validatedAt == null || validatedAt.isAfter(ref)) {
            status = "PENDING";
        } else if (!renewals.isEmpty()) {
            status = "REPLACED";
        } else {
            status = "IN_FORCE";
        }
        boolean inForce = status.equals("IN_FORCE");
        List<String> req = jdbc.queryForList("select request_id from training_request where certification_id = ? order by request_id limit 1", String.class, id);
        return new View(id, ((Number) r.get("employee_id")).longValue(), (String) r.get("name"), (String) r.get("issuer"),
                r.get("obtained_date") == null ? null : ((java.sql.Date) r.get("obtained_date")).toLocalDate(), exp, relevant, vs,
                (String) r.get("evidence_reference"), (BigDecimal) r.get("cost_eur"), (String) r.get("replaces_certification_id"),
                r.get("validated_by") == null ? null : ((Number) r.get("validated_by")).longValue(), validatedAt, inForce, status,
                inForce ? ComplianceRules.certificationCompliance(exp, params) : null,
                exp == null ? null : java.time.temporal.ChronoUnit.DAYS.between(ref, exp), renewals.isEmpty() ? null : renewals.get(0),
                req.isEmpty() ? null : req.get(0), (String) r.get("employee_name"), (String) r.get("bu_code"),
                exp == null ? null : ComplianceRules.certificationCompliance(exp, params));
    }

    private static Map<String, Object> snapshot(View v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("certificationId", v.certificationId());
        m.put("employeeId", v.employeeId());
        m.put("name", v.name());
        m.put("validationState", v.validationState().name());
        m.put("roleRelevant", v.roleRelevant());
        m.put("expirationDate", v.expirationDate() == null ? null : v.expirationDate().toString());
        m.put("replaces", v.replacesCertificationId());
        return m;
    }
}
