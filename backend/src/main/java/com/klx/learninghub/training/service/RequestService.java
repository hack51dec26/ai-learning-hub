package com.klx.learninghub.training.service;

import com.klx.learninghub.catalog.service.CatalogService;
import com.klx.learninghub.catalog.service.CatalogService.CourseFact;
import com.klx.learninghub.core.domain.NotificationType;
import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.core.service.AuditService;
import com.klx.learninghub.core.service.ConfigService;
import com.klx.learninghub.core.service.NotificationService;
import com.klx.learninghub.people.service.EmployeeAccess;
import com.klx.learninghub.people.service.HierarchyService;
import com.klx.learninghub.shared.domain.AppRole;
import com.klx.learninghub.training.domain.ApprovalDecision;
import com.klx.learninghub.training.domain.ApprovalRole;
import com.klx.learninghub.training.domain.RequestState;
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
 * Pedidos e aprovações de formação (AT09). A sequência é fixa: Manager, depois Training, e só então Finance se o pedido tiver custo.
 * Todas as etapas aplicáveis têm de aprovar e qualquer rejeição termina o pedido. O estado (Pending/Approved/Rejected) é DERIVADO
 * das decisões; a coluna {@code state} é só uma cópia mantida em sincronia. A Training define quem aprova em Training/Finance
 * (o manager é sempre o gestor direto do requerente). Uma aprovação final de um curso cria a atribuição, ligada ao pedido.
 */
@Service
@RequiredArgsConstructor
public class RequestService {

    public record SubmitRequest(String courseId, String certificationId, BigDecimal costEur, BigDecimal durationHours, String justification, String costCentre) {
    }

    public record DecisionRequest(ApprovalDecision decision, String comment) {
    }

    public record ApprovalLine(String approvalId, int sequence, ApprovalRole role, ApprovalDecision decision, LocalDate decisionDate, Long approverEmployeeId, String comment) {
    }

    public record RequestView(String requestId, Long employeeId, String courseId, String certificationId, String title, LocalDate requestDate,
                              BigDecimal costEur, BigDecimal durationHours, String justification, String costCentre, RequestState state,
                              List<ApprovalRole> stages, ApprovalRole currentStage, List<ApprovalLine> approvals, String resultingAssignmentId,
                              boolean implemented, String employeeName, String businessUnit, String provider) {
    }

    public record Page(List<RequestView> items, int page, int size, long totalElements) {
    }

    public record Approver(ApprovalRole role, Long employeeId, String fullName, java.time.Instant configuredAt) {
    }

    private final JdbcTemplate jdbc;
    private final CatalogService catalog;
    private final ConfigService config;
    private final HierarchyService hierarchy;
    private final EmployeeAccess access;
    private final NotificationService notifications;
    private final AuditService audit;
    private final AssignmentService assignments;

    // ---------------------------------------------------------------- regras puras

    /** Etapas aplicáveis, por ordem: Manager, Training e, só com custo, Finance. */
    public static List<ApprovalRole> stagesFor(BigDecimal costEur) {
        boolean paid = costEur != null && costEur.compareTo(BigDecimal.ZERO) > 0;
        return paid ? List.of(ApprovalRole.MANAGER, ApprovalRole.TRAINING, ApprovalRole.FINANCE) : List.of(ApprovalRole.MANAGER, ApprovalRole.TRAINING);
    }

    /** Estado derivado do histórico: qualquer rejeição → Rejected; todas as etapas aprovadas → Approved; senão Pending. */
    public static RequestState derive(List<ApprovalRole> stages, List<ApprovalLine> approvals) {
        if (approvals.stream().anyMatch(a -> a.decision() == ApprovalDecision.REJECTED)) {
            return RequestState.REJECTED;
        }
        boolean all = stages.stream().allMatch(r -> approvals.stream().anyMatch(a -> a.role() == r && a.decision() == ApprovalDecision.APPROVED));
        return all ? RequestState.APPROVED : RequestState.PENDING;
    }

    /** A etapa que agora pode agir: a primeira sem decisão, enquanto o pedido está pendente. */
    public static ApprovalRole currentStage(List<ApprovalRole> stages, List<ApprovalLine> approvals) {
        if (derive(stages, approvals) != RequestState.PENDING) {
            return null;
        }
        return stages.stream().filter(r -> approvals.stream().noneMatch(a -> a.role() == r)).findFirst().orElse(null);
    }

    // ---------------------------------------------------------------- submeter

    @Transactional
    public RequestView submit(Session s, SubmitRequest in) {
        boolean hasCourse = in.courseId() != null && !in.courseId().isBlank();
        boolean hasCert = in.certificationId() != null && !in.certificationId().isBlank();
        if (hasCourse == hasCert) {
            throw new ApiException.BadRequest("TARGET_REQUIRED", "Provide either courseId or certificationId.");
        }
        if (in.justification() == null || in.justification().isBlank()) {
            throw new ApiException.BadRequest("JUSTIFICATION_REQUIRED", "Enter a justification.");
        }
        BigDecimal cost;
        BigDecimal hours = in.durationHours();
        if (hasCourse) {
            CourseFact course = catalog.requireActiveFact(in.courseId());
            cost = course.costEur() == null ? BigDecimal.ZERO : course.costEur();   // o custo vem do catálogo, não de quem pede
            hours = hours != null ? hours : course.durationHours();
        } else {
            requireOwnCertification(s, in.certificationId());
            cost = in.costEur() == null ? BigDecimal.ZERO : in.costEur();
        }
        if (cost.signum() < 0) {
            throw new ApiException.BadRequest("INVALID_COST", "The cost must be zero or greater.");
        }
        return create(s.employeeId(), hasCourse ? in.courseId() : null, hasCert ? in.certificationId() : null, cost, hours, in.justification().trim(), in.costCentre(), s);
    }

    /** Pedido gerado ao registar uma certificação paga (AT08): segue a mesma sequência. */
    @Transactional
    public RequestView submitForCertification(Session s, String certificationId, BigDecimal costEur, String justification) {
        return create(s.employeeId(), null, certificationId, costEur, null, justification, null, s);
    }

    private RequestView create(Long employeeId, String courseId, String certificationId, BigDecimal cost, BigDecimal hours, String justification,
                               String costCentre, Session actor) {
        jdbc.execute("select pg_advisory_xact_lock(7003)");
        String id = jdbc.queryForObject("select 'R' || lpad((coalesce(max(substr(request_id, 2)::int), 0) + 1)::text, 3, '0') from training_request where request_id ~ '^R[0-9]+$'", String.class);
        jdbc.update("insert into training_request (request_id, employee_id, course_id, certification_id, request_date, cost_eur, duration_hours, justification, cost_centre, state, provenance) "
                + "values (?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', 'api')", id, employeeId, courseId, certificationId, config.referenceDate(), cost, hours, justification, costCentre);
        RequestView v = load(id);
        audit.record("REQUEST_SUBMITTED", "training_request", id, null, snapshot(v), null);
        notifyStage(v, ApprovalRole.MANAGER, actor.employeeId());
        return v;
    }

    // ---------------------------------------------------------------- decidir

    @Transactional
    public RequestView decide(Session s, String requestId, DecisionRequest in) {
        if (in.decision() == null) {
            throw new ApiException.BadRequest("DECISION_REQUIRED", "Choose APPROVED or REJECTED.");
        }
        jdbc.query("select request_id from training_request where request_id = ? for update", rs -> { }, requestId);   // serializa decisões concorrentes
        RequestView v = load(requestId);
        ApprovalRole role = switch (s.role()) {
            case MANAGER -> ApprovalRole.MANAGER;
            case TRAINING -> ApprovalRole.TRAINING;
            case FINANCE -> ApprovalRole.FINANCE;
            default -> throw new ApiException.Forbidden("This role cannot approve requests.");
        };
        if (v.state() != RequestState.PENDING) {
            throw new ApiException.BusinessRule("REQUEST_CLOSED", "The request is already " + v.state() + " and can no longer be decided.");
        }
        if (!v.stages().contains(role)) {
            throw new ApiException.BusinessRule("STAGE_NOT_APPLICABLE", "Stage " + role + " does not apply to this request.");
        }
        if (role != v.currentStage()) {
            throw new ApiException.BusinessRule("STAGE_NOT_CURRENT", "This request is not ready for " + role + ". The current stage is " + v.currentStage() + ".");
        }
        if (s.employeeId().equals(v.employeeId())) {
            throw new ApiException.Forbidden("You cannot approve your own request.");
        }
        requireApprover(s, role, v.employeeId());

        int seq = v.stages().indexOf(role) + 1;
        jdbc.update("insert into training_approval (approval_id, request_id, sequence, role, decision, decision_date, approver_employee_id, comment, provenance) "
                + "values (?, ?, ?, ?::approval_role, ?::approval_decision, ?, ?, ?, 'api')", "AP" + requestId.substring(1) + "-" + seq, requestId, seq, role.name(),
                in.decision().name(), config.referenceDate(), s.employeeId(), in.comment());
        RequestView after = load(requestId);
        jdbc.update("update training_request set state = ?::request_state where request_id = ?", after.state().name(), requestId);
        audit.record("REQUEST_DECISION", "training_request", requestId, Map.of("state", v.state().name()),
                Map.of("state", after.state().name(), "role", role.name(), "decision", in.decision().name()), null);

        String title = after.title();
        if (after.state() == RequestState.REJECTED) {
            notifications.send(after.employeeId(), AppRole.EMPLOYEE, NotificationType.APPROVAL_REJECTED, "training_request", requestId,
                    "request-rejected:" + requestId, "Request " + requestId + " rejected (" + role + "): " + title + ".", s.employeeId());
        } else if (after.state() == RequestState.APPROVED) {
            if (after.courseId() != null) {
                String assignmentId = assignments.createFromApprovedRequest(after.employeeId(), after.courseId(), requestId);
                jdbc.update("update training_request set resulting_assignment_id = ? where request_id = ?", assignmentId, requestId);
            }
            notifications.send(after.employeeId(), AppRole.EMPLOYEE, NotificationType.APPROVAL_APPROVED, "training_request", requestId,
                    "request-approved:" + requestId, "Request " + requestId + " approved: " + title + ".", s.employeeId());
        } else {
            notifyStage(after, after.currentStage(), s.employeeId());
        }
        return load(requestId);
    }

    /** Quem pode agir na etapa: o gestor direto do requerente; ou uma pessoa configurada pela Training para Training/Finance. */
    private void requireApprover(Session s, ApprovalRole role, Long requesterId) {
        if (role == ApprovalRole.MANAGER) {
            if (!s.employeeId().equals(hierarchy.managerIdOf(requesterId))) {
                throw new ApiException.Forbidden("Only the requester's direct manager can approve the Manager stage.");
            }
            return;
        }
        Long n = jdbc.queryForObject("select count(*) from approver_config where role = ?::approval_role and employee_id = ? and active", Long.class, role.name(), s.employeeId());
        if (n == null || n == 0) {
            throw new ApiException.Forbidden("You are not configured as an approver for " + role + ".");
        }
    }

    private void notifyStage(RequestView v, ApprovalRole stage, Long by) {
        if (stage == null) {
            return;
        }
        int seq = v.stages().indexOf(stage) + 1;
        String msg = "Request " + v.requestId() + " awaits your approval (" + stage + "): " + v.title() + ".";
        if (stage == ApprovalRole.MANAGER) {
            Long manager = hierarchy.managerIdOf(v.employeeId());
            if (manager != null) {
                notifications.send(manager, AppRole.MANAGER, NotificationType.APPROVAL_PENDING, "training_request", v.requestId(),
                        "approval-step:" + v.requestId() + ":" + seq + ":" + manager, msg, by);
            }
            return;
        }
        for (Long approver : jdbc.queryForList("select employee_id from approver_config where role = ?::approval_role and active order by employee_id", Long.class, stage.name())) {
            notifications.send(approver, AppRole.valueOf(stage.name()), NotificationType.APPROVAL_PENDING, "training_request", v.requestId(),
                    "approval-step:" + v.requestId() + ":" + seq + ":" + approver, msg, by);
        }
    }

    // ---------------------------------------------------------------- consulta

    @Transactional(readOnly = true)
    public RequestView get(Session s, String requestId) {
        RequestView v = load(requestId);
        boolean ok = s.employeeId().equals(v.employeeId()) || s.role() == AppRole.TRAINING
                || (s.role() == AppRole.FINANCE && v.stages().contains(ApprovalRole.FINANCE))
                || (s.role() == AppRole.MANAGER && hierarchy.isDirectReport(s.employeeId(), v.employeeId()));
        if (!ok) {
            throw new ApiException.Forbidden("You cannot access this request.");
        }
        return v;
    }

    @Transactional(readOnly = true)
    public Page search(Session s, RequestState state, Long employeeId, int page, int size) {
        List<RequestView> all = new ArrayList<>();
        for (String id : jdbc.queryForList("select request_id from training_request order by request_date desc, request_id desc", String.class)) {
            RequestView v = load(id);
            if (state != null && v.state() != state) {
                continue;
            }
            if (employeeId != null && !employeeId.equals(v.employeeId())) {
                continue;
            }
            boolean visible = switch (s.role()) {
                case TRAINING -> true;
                case FINANCE -> v.stages().contains(ApprovalRole.FINANCE);
                case MANAGER -> hierarchy.isDirectReport(s.employeeId(), v.employeeId()) || s.employeeId().equals(v.employeeId());
                default -> s.employeeId().equals(v.employeeId());
            };
            if (visible) {
                all.add(v);
            }
        }
        int sz = Math.min(Math.max(size, 1), 200);
        int pg = Math.max(page, 0);
        int from = Math.min(pg * sz, all.size());
        return new Page(all.subList(from, Math.min(from + sz, all.size())), pg, sz, all.size());
    }

    /** Fila do aprovador: pedidos pendentes cuja etapa atual é a do seu role e em que a pessoa pode de facto agir. */
    @Transactional(readOnly = true)
    public List<RequestView> pendingForMe(Session s) {
        ApprovalRole role = switch (s.role()) {
            case MANAGER -> ApprovalRole.MANAGER;
            case TRAINING -> ApprovalRole.TRAINING;
            case FINANCE -> ApprovalRole.FINANCE;
            default -> null;
        };
        if (role == null) {
            return List.of();
        }
        boolean configured = role == ApprovalRole.MANAGER || Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from approver_config where role = ?::approval_role and employee_id = ? and active)", Boolean.class, role.name(), s.employeeId()));
        if (!configured) {
            return List.of();
        }
        List<RequestView> out = new ArrayList<>();
        for (String id : jdbc.queryForList("select request_id from training_request where state = 'PENDING' order by request_date, request_id", String.class)) {
            RequestView v = load(id);
            if (v.currentStage() != role || s.employeeId().equals(v.employeeId())) {
                continue;
            }
            if (role == ApprovalRole.MANAGER && !s.employeeId().equals(hierarchy.managerIdOf(v.employeeId()))) {
                continue;
            }
            out.add(v);
        }
        return out;
    }

    // ---------------------------------------------------------------- aprovadores (só a Training configura)

    @Transactional(readOnly = true)
    public List<Approver> approvers() {
        return jdbc.query("select a.role::text, a.employee_id, e.full_name, a.configured_at from approver_config a join employee e using (employee_id) "
                + "where a.active order by a.role, a.employee_id", (rs, i) -> new Approver(ApprovalRole.valueOf(rs.getString(1)), rs.getLong(2), rs.getString(3),
                rs.getTimestamp(4).toInstant()));
    }

    @Transactional
    public List<Approver> configureApprovers(Session training, ApprovalRole role, List<Long> employeeIds) {
        if (role == ApprovalRole.MANAGER) {
            throw new ApiException.BadRequest("MANAGER_NOT_CONFIGURABLE", "The approver for the Manager stage is the requester's direct manager.");
        }
        if (employeeIds == null || employeeIds.isEmpty()) {
            throw new ApiException.BadRequest("APPROVER_REQUIRED", "Select at least one approver for this stage.");
        }
        for (Long id : employeeIds) {
            Long n = jdbc.queryForObject("select count(*) from employee where employee_id = ?", Long.class, id);
            if (n == null || n == 0) {
                throw new ApiException.BadRequest("UNKNOWN_EMPLOYEE", "Employee " + id + " was not found.");
            }
        }
        List<Long> before = jdbc.queryForList("select employee_id from approver_config where role = ?::approval_role and active order by 1", Long.class, role.name());
        jdbc.update("update approver_config set active = false where role = ?::approval_role and active", role.name());
        for (Long id : employeeIds.stream().distinct().sorted().toList()) {
            jdbc.update("insert into approver_config (role, employee_id, configured_by) values (?::approval_role, ?, ?)", role.name(), id, training.employeeId());
        }
        audit.record("APPROVERS_CONFIGURED", "approver_config", role.name(), Map.of("employeeIds", before), Map.of("employeeIds", employeeIds), null);
        return approvers();
    }

    // ---------------------------------------------------------------- internos

    private void requireOwnCertification(Session s, String certificationId) {
        List<Long> owner = jdbc.queryForList("select employee_id from certification where certification_id = ?", Long.class, certificationId);
        if (owner.isEmpty()) {
            throw new ApiException.NotFound("Certification not found.");
        }
        if (!owner.get(0).equals(s.employeeId())) {
            throw new ApiException.Forbidden("You can request approval only for your own certifications.");
        }
    }

    RequestView load(String requestId) {
        List<Map<String, Object>> rows = jdbc.queryForList("select r.request_id, r.employee_id, r.course_id, r.certification_id, "
                + "coalesce(c.title, ce.name, r.request_id) title, r.request_date, r.cost_eur, r.duration_hours, r.justification, r.cost_centre, "
                + "r.resulting_assignment_id, e.full_name employee_name, e.primary_bu bu_code, c.provider::text provider " + "from training_request r join employee e on e.employee_id = r.employee_id left join course c on c.course_id = r.course_id "
                + "left join certification ce on ce.certification_id = r.certification_id where r.request_id = ?", requestId);
        if (rows.isEmpty()) {
            throw new ApiException.NotFound("Request not found.");
        }
        Map<String, Object> r = rows.get(0);
        BigDecimal cost = (BigDecimal) r.get("cost_eur");
        List<ApprovalRole> stages = stagesFor(cost);
        List<ApprovalLine> approvals = jdbc.query("select approval_id, sequence, role::text, decision::text, decision_date, approver_employee_id, comment "
                + "from training_approval where request_id = ? order by sequence", (rs, i) -> new ApprovalLine(rs.getString(1), rs.getInt(2),
                ApprovalRole.valueOf(rs.getString(3)), ApprovalDecision.valueOf(rs.getString(4)), rs.getObject(5, LocalDate.class),
                rs.getObject(6) == null ? null : rs.getLong(6), rs.getString(7)), requestId);
        RequestState state = derive(stages, approvals);
        Boolean implemented = state == RequestState.APPROVED && Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from learning_activity where request_id = ? and (coalesce(progress_percent, 0) > 0 or is_completed or coalesce(observed_hours, 0) > 0))",
                Boolean.class, requestId));
        return new RequestView(requestId, ((Number) r.get("employee_id")).longValue(), (String) r.get("course_id"), (String) r.get("certification_id"),
                (String) r.get("title"), ((java.sql.Date) r.get("request_date")).toLocalDate(), cost, (BigDecimal) r.get("duration_hours"),
                (String) r.get("justification"), (String) r.get("cost_centre"), state, stages, currentStage(stages, approvals), approvals,
                (String) r.get("resulting_assignment_id"), Boolean.TRUE.equals(implemented),
                (String) r.get("employee_name"), (String) r.get("bu_code"), (String) r.get("provider"));
    }

    private static Map<String, Object> snapshot(RequestView v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("requestId", v.requestId());
        m.put("employeeId", v.employeeId());
        m.put("courseId", v.courseId());
        m.put("certificationId", v.certificationId());
        m.put("costEur", v.costEur());
        m.put("state", v.state().name());
        return m;
    }
}
