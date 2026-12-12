package com.klx.learninghub.learningpath.service;

import com.klx.learninghub.activity.service.CourseActivityFacts;
import com.klx.learninghub.activity.service.CourseActivityFacts.Evidence;
import com.klx.learninghub.activity.service.CourseActivityFacts.Key;
import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.core.service.AuditService;
import com.klx.learninghub.core.service.ConfigKey;
import com.klx.learninghub.core.service.ConfigService;
import com.klx.learninghub.people.service.ActivePopulationService;
import com.klx.learninghub.people.service.EmployeeAccess;
import com.klx.learninghub.people.service.HierarchyService;
import com.klx.learninghub.shared.domain.AppRole;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Learning paths (AT17). Progresso = módulos OBRIGATÓRIOS concluídos ÷ módulos obrigatórios × 100. Um módulo conta uma vez, por muitas
 * que sejam as atividades ou tentativas; os opcionais aparecem mas nunca entram no denominador. Um percurso concluído tem todos os
 * obrigatórios concluídos. Sem módulos obrigatórios não há percentagem (N/A) e é um erro de validação, nunca 100%.
 * Cada conclusão liga-se à linha de atividade que a prova.
 */
@Service
@RequiredArgsConstructor
public class LearningPathService {

    public enum ModuleStatus { COMPLETED, IN_PROGRESS, NOT_STARTED }

    public enum PathStatus { NOT_STARTED, IN_PROGRESS, COMPLETED, INVALID }

    public record EvidenceLine(Long activityId, String source, LocalDate completedOn, BigDecimal progressPercent) {
    }

    public record ModuleView(String moduleId, int sequence, String courseId, String courseTitle, boolean mandatory, ModuleStatus status,
                             List<EvidenceLine> evidence) {
    }

    public record PathDefinition(String pathId, String pathName, int mandatoryModules, int optionalModules, List<String> validationErrors) {
    }

    public record Progress(String pathAssignmentId, Long employeeId, String employeeName, String pathId, String pathName, LocalDate assignedDate,
                           LocalDate targetDate, int mandatoryTotal, int mandatoryCompleted, Double percent, String display, PathStatus status,
                           List<String> validationErrors, List<ModuleView> modules) {
    }

    public record AssignRequest(List<Long> employeeIds, LocalDate targetDate) {
    }

    private final JdbcTemplate jdbc;
    private final ConfigService config;
    private final CourseActivityFacts activity;
    private final EmployeeAccess access;
    private final HierarchyService hierarchy;
    private final ActivePopulationService population;
    private final AuditService audit;

    private record Module(String moduleId, int sequence, String courseId, String title, boolean mandatory) {
    }

    private record Assignment(String id, Long employeeId, String employeeName, String pathId, LocalDate assigned, LocalDate target) {
    }

    @Transactional(readOnly = true)
    public List<PathDefinition> definitions() {
        List<PathDefinition> out = new ArrayList<>();
        jdbc.query("select path_id, path_name from learning_path order by path_id", rs -> {
            List<Module> m = modules(rs.getString(1));
            out.add(definition(rs.getString(1), rs.getString(2), m));
        });
        return out;
    }

    @Transactional(readOnly = true)
    public PathDefinition definition(String pathId) {
        List<String> name = jdbc.queryForList("select path_name from learning_path where path_id = ?", String.class, pathId);
        if (name.isEmpty()) {
            throw new ApiException.NotFound("Learning path não encontrado.");
        }
        return definition(pathId, name.get(0), modules(pathId));
    }

    private PathDefinition definition(String id, String name, List<Module> m) {
        int mandatory = (int) m.stream().filter(Module::mandatory).count();
        return new PathDefinition(id, name, mandatory, m.size() - mandatory,
                mandatory == 0 ? List.of("PATH_HAS_NO_MANDATORY_MODULES") : List.of());
    }

    // ---------------------------------------------------------------- atribuir

    @Transactional
    public List<Progress> assign(Session training, String pathId, AssignRequest in) {
        PathDefinition def = definition(pathId);
        if (!def.validationErrors().isEmpty()) {
            throw new ApiException.BusinessRule("PATH_HAS_NO_MANDATORY_MODULES", "O percurso não tem módulos obrigatórios: não se pode atribuir (o progresso seria indefinido).");
        }
        if (in.employeeIds() == null || in.employeeIds().isEmpty()) {
            throw new ApiException.BadRequest("NO_SELECTION", "Indique os colaboradores.");
        }
        if (in.targetDate() == null) {
            throw new ApiException.BusinessRule("TARGET_DATE_REQUIRED", "Indique a data-alvo.");
        }
        Set<Long> active = population.activeEmployeeIds();
        List<Progress> out = new ArrayList<>();
        for (Long id : in.employeeIds().stream().distinct().toList()) {
            if (!active.contains(id)) {
                throw new ApiException.BusinessRule("EMPLOYEE_NOT_ACTIVE", "O colaborador " + id + " não está ativo.");
            }
            List<String> existing = jdbc.queryForList("select path_assignment_id from learning_path_assignment where employee_id = ? and path_id = ?", String.class, id, pathId);
            String assignmentId;
            if (existing.isEmpty()) {
                jdbc.execute("select pg_advisory_xact_lock(7005)");
                assignmentId = jdbc.queryForObject("select 'LA' || lpad((coalesce(max(substr(path_assignment_id, 3)::int), 0) + 1)::text, 3, '0') from learning_path_assignment "
                        + "where path_assignment_id ~ '^LA[0-9]+$'", String.class);
                jdbc.update("insert into learning_path_assignment (path_assignment_id, employee_id, path_id, assigned_date, target_date, provenance) values (?, ?, ?, ?, ?, 'api')",
                        assignmentId, id, pathId, config.referenceDate(), in.targetDate());
                audit.record("LEARNING_PATH_ASSIGNED", "learning_path_assignment", assignmentId, null,
                        Map.of("employeeId", id, "pathId", pathId, "targetDate", in.targetDate().toString()), null);
            } else {
                assignmentId = existing.get(0);
            }
            out.add(progressOf(assignment(assignmentId)));
        }
        return out;
    }

    // ---------------------------------------------------------------- progresso

    @Transactional(readOnly = true)
    public List<Progress> forEmployee(Session s, Long employeeId) {
        access.requireView(s, employeeId);
        return progress(jdbc.query(ASSIGNMENTS + " where a.employee_id = ? order by a.path_id", ASSIGNMENT_MAPPER, employeeId));
    }

    /** Todas as pessoas com o percurso: TRAINING vê todas, MANAGER só os subordinados diretos. */
    @Transactional(readOnly = true)
    public List<Progress> forPath(Session s, String pathId) {
        definition(pathId);
        List<Assignment> all = jdbc.query(ASSIGNMENTS + " where a.path_id = ? order by a.employee_id", ASSIGNMENT_MAPPER, pathId);
        if (s.role() == AppRole.MANAGER) {
            Set<Long> reports = hierarchy.directReportIds(s.employeeId());
            all = all.stream().filter(a -> reports.contains(a.employeeId())).toList();
        } else if (s.role() != AppRole.TRAINING) {
            throw new ApiException.Forbidden("Sem acesso às atribuições deste percurso.");
        }
        return progress(all);
    }

    private List<Progress> progress(List<Assignment> assignments) {
        if (assignments.isEmpty()) {
            return List.of();
        }
        Map<String, List<Module>> modulesByPath = new LinkedHashMap<>();
        for (Assignment a : assignments) {
            modulesByPath.computeIfAbsent(a.pathId(), this::modules);
        }
        Set<Long> employees = new HashSet<>();
        Set<String> courses = new HashSet<>();
        assignments.forEach(a -> employees.add(a.employeeId()));
        modulesByPath.values().forEach(l -> l.forEach(m -> courses.add(m.courseId())));
        Map<Key, List<Evidence>> evidence = activity.evidence(employees, courses, config.referenceDate());
        return assignments.stream().map(a -> build(a, modulesByPath.get(a.pathId()), evidence)).toList();
    }

    private Progress progressOf(Assignment a) {
        return progress(List.of(a)).get(0);
    }

    private Progress build(Assignment a, List<Module> modules, Map<Key, List<Evidence>> evidence) {
        List<ModuleView> views = new ArrayList<>();
        int mandatory = 0;
        int done = 0;
        boolean anyActivity = false;
        for (Module m : modules) {
            List<Evidence> ev = evidence.getOrDefault(new Key(a.employeeId(), m.courseId()), List.of());
            boolean completed = ev.stream().anyMatch(e -> e.completedOn() != null);   // um módulo conta uma vez, seja qual for o nº de atividades
            boolean started = ev.stream().anyMatch(e -> e.progressPercent() != null && e.progressPercent().signum() > 0);
            ModuleStatus st = completed ? ModuleStatus.COMPLETED : started ? ModuleStatus.IN_PROGRESS : ModuleStatus.NOT_STARTED;
            anyActivity |= completed || started;
            if (m.mandatory()) {
                mandatory++;
                done += completed ? 1 : 0;
            }
            views.add(new ModuleView(m.moduleId(), m.sequence(), m.courseId(), m.title(), m.mandatory(), st,
                    ev.stream().filter(e -> e.completedOn() != null || m.mandatory()).map(e -> new EvidenceLine(e.activityId(), e.source(), e.completedOn(), e.progressPercent())).toList()));
        }
        if (mandatory == 0) {
            return new Progress(a.id(), a.employeeId(), a.employeeName(), a.pathId(), pathName(a.pathId()), a.assigned(), a.target(), 0, 0, null,
                    config.getString(ConfigKey.ZERO_DENOMINATOR_DISPLAY), PathStatus.INVALID, List.of("PATH_HAS_NO_MANDATORY_MODULES"), views);
        }
        double pct = 100.0 * done / mandatory;
        int decimals = config.getInt(ConfigKey.RATE_DECIMALS);
        double shown = BigDecimal.valueOf(pct).setScale(decimals, RoundingMode.HALF_UP).doubleValue();
        PathStatus status = done == mandatory ? PathStatus.COMPLETED : (done > 0 || anyActivity) ? PathStatus.IN_PROGRESS : PathStatus.NOT_STARTED;
        return new Progress(a.id(), a.employeeId(), a.employeeName(), a.pathId(), pathName(a.pathId()), a.assigned(), a.target(), mandatory, done, shown,
                BigDecimal.valueOf(shown).setScale(decimals, RoundingMode.HALF_UP).toPlainString() + "%", status, List.of(), views);
    }

    private static final String ASSIGNMENTS = "select a.path_assignment_id, a.employee_id, e.full_name, a.path_id, a.assigned_date, a.target_date "
            + "from learning_path_assignment a join employee e using (employee_id)";

    private static final org.springframework.jdbc.core.RowMapper<Assignment> ASSIGNMENT_MAPPER = (rs, i) -> new Assignment(rs.getString(1), rs.getLong(2),
            rs.getString(3), rs.getString(4), rs.getObject(5, LocalDate.class), rs.getObject(6, LocalDate.class));

    private Assignment assignment(String id) {
        return jdbc.query(ASSIGNMENTS + " where a.path_assignment_id = ?", ASSIGNMENT_MAPPER, id).get(0);
    }

    private List<Module> modules(String pathId) {
        return jdbc.query("select m.module_id, m.sequence, m.course_id, coalesce(c.title, m.course_id), m.mandatory from learning_path_module m "
                + "left join course c using (course_id) where m.path_id = ? order by m.sequence", (rs, i) -> new Module(rs.getString(1), rs.getInt(2),
                rs.getString(3), rs.getString(4), rs.getBoolean(5)), pathId);
    }

    private String pathName(String pathId) {
        return jdbc.queryForObject("select path_name from learning_path where path_id = ?", String.class, pathId);
    }
}
