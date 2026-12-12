package com.klx.learninghub.training.service.compliance;

import com.klx.learninghub.core.service.ConfigChangedEvent;
import com.klx.learninghub.core.service.ConfigKey;
import com.klx.learninghub.training.domain.ComplianceStatus;
import com.klx.learninghub.training.service.compliance.ComplianceModel.EmployeeResult;
import com.klx.learninghub.training.service.compliance.ComplianceModel.Evaluation;
import com.klx.learninghub.training.service.compliance.ComplianceModel.Obligation;
import com.klx.learninghub.core.domain.NotificationType;
import com.klx.learninghub.core.service.NotificationService;
import com.klx.learninghub.people.service.HierarchyService;
import com.klx.learninghub.shared.domain.AppRole;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Materializa obrigações e o último estado conhecido (tabelas {@code training_obligation} e {@code obligation_status_state}).
 * O estado persistido existe para detetar TRANSIÇÕES (AT06, fase 5): só comparando o estado anterior com o novo se sabe que
 * uma obrigação acabou de passar a At Risk ou Non-Compliant. A leitura da API não depende dele (calcula sempre a partir dos factos).
 *
 * <p>Na primeira carga {@code last_notified_status} fica igual ao estado atual: o arranque nunca gera notificações.
 * A recalculação nunca toca em auditoria, aprovações nem notificações; só nestas duas tabelas derivadas.
 * Só se ressincroniza sozinha quando os parâmetros mudam se já houver estado materializado (isto é, depois do primeiro cálculo).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ObligationSyncService {

    public record Transition(Long employeeId, String courseId, String certificationId, ComplianceStatus from, ComplianceStatus to) {
    }

    public record Report(String trigger, LocalDate referenceDate, int obligations, int created, int updated, int removed,
                         int transitions, int worsened, List<Transition> worsenedSample) {
    }

    private final ComplianceEngine engine;
    private final JdbcTemplate jdbc;
    private final NotificationService notifications;
    private final HierarchyService hierarchy;

    private record Existing(long id, ComplianceStatus status, LocalDate statusSince, ComplianceStatus lastNotified) {
    }

    @Transactional
    public Report recalculate(String trigger) {
        Evaluation ev = engine.evaluate();
        LocalDate ref = ev.referenceDate();
        Map<String, Existing> existing = new HashMap<>();
        jdbc.query("""
                select o.obligation_id, o.employee_id, o.course_id, o.certification_id, s.compliance_status::text, s.status_since, s.last_notified_status::text
                from training_obligation o left join obligation_status_state s using (obligation_id)""", rs -> {
            String st = rs.getString(5);
            existing.put(key(rs.getLong(2), rs.getString(3), rs.getString(4)),
                    new Existing(rs.getLong(1), st == null ? null : ComplianceStatus.valueOf(st), rs.getObject(6, LocalDate.class),
                            rs.getString(7) == null ? null : ComplianceStatus.valueOf(rs.getString(7))));
        });

        Set<String> seen = new HashSet<>();
        List<Transition> worsened = new ArrayList<>();
        int created = 0, updated = 0, transitions = 0, total = 0;
        for (EmployeeResult e : ev.employees()) {
            for (Obligation o : e.obligations()) {
                total++;
                String k = key(o.employeeId(), o.courseId(), o.certificationId());
                seen.add(k);
                String[] sources = o.sources().stream().map(Enum::name).toArray(String[]::new);
                Existing old = existing.get(k);
                if (old == null) {
                    Long id = jdbc.queryForObject("""
                            insert into training_obligation (employee_id, course_id, certification_id, target_date, sources, pifor_code, assignment_id)
                            values (?, ?, ?, ?, ?, ?, ?) returning obligation_id""", Long.class, o.employeeId(), o.courseId(), o.certificationId(),
                            o.targetDate(), sources, o.piforCode(), o.assignmentId());
                    jdbc.update("""
                            insert into obligation_status_state (obligation_id, compliance_status, evaluated_on, status_since, last_notified_status)
                            values (?, ?::compliance_status, ?, ?, ?::compliance_status)""", id, o.compliance().name(), ref, ref, o.compliance().name());
                    created++;
                    continue;
                }
                jdbc.update("update training_obligation set target_date = ?, sources = ?, pifor_code = ?, assignment_id = ? where obligation_id = ?",
                        o.targetDate(), sources, o.piforCode(), o.assignmentId(), old.id());
                boolean changed = old.status() != o.compliance();
                if (changed) {
                    transitions++;
                    if (o.compliance() != ComplianceStatus.COMPLIANT && rank(o.compliance()) > rank(old.status())) {
                        worsened.add(new Transition(o.employeeId(), o.courseId(), o.certificationId(), old.status(), o.compliance()));
                    }
                }
                if (old.status() == null) {
                    jdbc.update("""
                            insert into obligation_status_state (obligation_id, compliance_status, evaluated_on, status_since, last_notified_status)
                            values (?, ?::compliance_status, ?, ?, ?::compliance_status)""", old.id(), o.compliance().name(), ref, ref, o.compliance().name());
                } else {
                    jdbc.update("""
                            update obligation_status_state set compliance_status = ?::compliance_status, evaluated_on = ?,
                                   status_since = ?, updated_at = now() where obligation_id = ?""",
                            o.compliance().name(), ref, changed ? ref : old.statusSince(), old.id());
                    notifyTransition(old, o);
                }
                updated++;
            }
        }
        List<Long> stale = new ArrayList<>();
        existing.forEach((k, v) -> {
            if (!seen.contains(k)) {
                stale.add(v.id());
            }
        });
        stale.forEach(id -> jdbc.update("delete from training_obligation where obligation_id = ?", id));   // o estado apaga-se em cascata

        Report r = new Report(trigger, ref, total, created, updated, stale.size(), transitions, worsened.size(), worsened.stream().limit(20).toList());
        log.info("Conformidade recalculada ({}): {} obrigações, {} novas, {} removidas, {} transições ({} agravamentos)", trigger, total, created, stale.size(), transitions, worsened.size());
        return r;
    }

    /**
     * Notifica a pessoa e o gestor quando uma obrigação ENTRA em At Risk ou Non-Compliant. O que impede repetições é o
     * {@code last_notified_status} (só avisa se difere do estado atual) e a chave única da notificação. Voltar a Compliant
     * rearma o aviso. Nunca corre na primeira carga: aí o último estado notificado nasce igual ao atual.
     */
    private void notifyTransition(Existing old, Obligation o) {
        ComplianceStatus now = o.compliance();
        if (now == old.lastNotified()) {
            return;
        }
        if (now != ComplianceStatus.COMPLIANT) {
            NotificationType type = now == ComplianceStatus.AT_RISK ? NotificationType.AT_RISK : NotificationType.NON_COMPLIANT;
            String what = o.isCertification() ? "certificação" : "formação";
            String msg = (now == ComplianceStatus.AT_RISK ? "Em risco: " : "Em incumprimento: ") + what + " '" + o.title() + "', prazo " + o.targetDate() + ".";
            String key = "transition:" + old.id() + ":" + now.name() + ":" + o.targetDate();
            notifications.send(o.employeeId(), AppRole.EMPLOYEE, type, "training_obligation", String.valueOf(old.id()), key + ":employee", msg, null);
            Long manager = hierarchy.managerIdOf(o.employeeId());
            if (manager != null) {
                notifications.send(manager, AppRole.MANAGER, type, "training_obligation", String.valueOf(old.id()), key + ":manager",
                        "Equipa (colaborador " + o.employeeId() + "): " + msg, null);
            }
        }
        jdbc.update("update obligation_status_state set last_notified_status = ?::compliance_status where obligation_id = ?", now.name(), old.id());
    }

    /** Ressincroniza só se já houve primeira carga (a primeira é sempre explícita e silenciosa). */
    @Transactional
    public void syncIfInitialized(String trigger) {
        Long rows = jdbc.queryForObject("select count(*) from obligation_status_state", Long.class);
        if (rows != null && rows > 0) {
            recalculate(trigger);
        }
    }

    /** Parâmetros que alteram a conformidade (AT05): se já há estado materializado, ressincroniza-o na mesma transação. */
    @EventListener
    public void onConfigChanged(ConfigChangedEvent event) {
        if (!AFFECTS.contains(event.key())) {
            return;
        }
        Long rows = jdbc.queryForObject("select count(*) from obligation_status_state", Long.class);
        if (rows != null && rows > 0) {
            recalculate("config:" + event.key().key());
        }
    }

    private static final Set<ConfigKey> AFFECTS = Set.of(ConfigKey.REFERENCE_DATE, ConfigKey.WARNING_WINDOW_SHORT_DAYS,
            ConfigKey.WARNING_WINDOW_LONG_DAYS, ConfigKey.SHORT_COURSE_MAX_HOURS, ConfigKey.CERTIFICATION_WARNING_DAYS,
            ConfigKey.PIFOR_INITIAL_DEADLINE_DAYS, ConfigKey.AT_RISK_COUNTS_AS_COMPLIANT);

    private static int rank(ComplianceStatus s) {
        return s == null ? 0 : s.ordinal();
    }

    private static String key(Long employeeId, String courseId, String certificationId) {
        return employeeId + "|" + (courseId == null ? "" : courseId) + "|" + (certificationId == null ? "" : certificationId);
    }
}
