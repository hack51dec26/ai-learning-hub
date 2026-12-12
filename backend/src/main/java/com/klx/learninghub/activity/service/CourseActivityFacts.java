package com.klx.learninghub.activity.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Evidência de atividade agregada por pessoa e curso, para o motor de conformidade (FD 3.6). Só linhas identificadas
 * (RESOLVED) e com curso do catálogo. A data de conclusão é a do dia na hora local da fonte (LinkedIn: Pacífico; as restantes: UTC),
 * com a data de atividade como alternativa; uma conclusão sem qualquer data não prova estar "até à data de referência" e não conta.
 */
@Service
@RequiredArgsConstructor
public class CourseActivityFacts {

    public record Key(Long employeeId, String courseId) {
    }

    /**
     * @param completedOn         primeira data de conclusão até à data de referência (nulo se nenhuma)
     * @param maxProgress         maior progresso observado (0-100)
     * @param earliestRegistrationEnd menor "End of registration" IFCAM entre as inscrições (nulo se não há)
     */
    public record Fact(LocalDate completedOn, BigDecimal maxProgress, LocalDate earliestRegistrationEnd) {
    }

    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true)
    public Map<Key, Fact> factsUpTo(LocalDate referenceDate) {
        Map<Key, Fact> out = new HashMap<>();
        jdbc.query("""
                select employee_id, course_id,
                       min(coalesce((completed_at at time zone case when source = 'LINKEDIN' then 'America/Los_Angeles' else 'UTC' end)::date, activity_date))
                           filter (where is_completed and coalesce((completed_at at time zone case when source = 'LINKEDIN' then 'America/Los_Angeles' else 'UTC' end)::date, activity_date) <= ?::date),
                       max(progress_percent),
                       min(registration_end) filter (where source = 'IFCAM')
                from learning_activity
                where identity_status = 'RESOLVED' and employee_id is not null and course_id is not null
                group by employee_id, course_id""",
                rs -> {
                    out.put(new Key(rs.getLong(1), rs.getString(2)),
                            new Fact(rs.getObject(3, LocalDate.class), rs.getBigDecimal(4), rs.getObject(5, LocalDate.class)));
                }, referenceDate.toString());
        return out;
    }

    /** Uma linha de atividade que serve de evidência (para ligar uma conclusão à sua origem). */
    public record Evidence(Long activityId, String source, String courseId, LocalDate completedOn, java.math.BigDecimal progressPercent) {
    }

    /** Evidência por pessoa e curso até à data de referência (conclusões depois dela ficam sem data de conclusão). */
    @Transactional(readOnly = true)
    public Map<Key, java.util.List<Evidence>> evidence(java.util.Collection<Long> employeeIds, java.util.Collection<String> courseIds, LocalDate referenceDate) {
        Map<Key, java.util.List<Evidence>> out = new HashMap<>();
        if (employeeIds.isEmpty() || courseIds.isEmpty()) {
            return out;
        }
        String emp = employeeIds.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(","));
        String crs = courseIds.stream().map(c -> "'" + c.replace("'", "''") + "'").collect(java.util.stream.Collectors.joining(","));
        jdbc.query("select activity_id, source::text, employee_id, course_id, "
                + "case when is_completed then coalesce((completed_at at time zone case when source = 'LINKEDIN' then 'America/Los_Angeles' else 'UTC' end)::date, activity_date) end, "
                + "progress_percent from learning_activity where identity_status = 'RESOLVED' and employee_id in (" + emp + ") and course_id in (" + crs + ") "
                + "order by activity_id", rs -> {
            LocalDate done = rs.getObject(5, LocalDate.class);
            if (done != null && done.isAfter(referenceDate)) {
                done = null;
            }
            out.computeIfAbsent(new Key(rs.getLong(3), rs.getString(4)), k -> new java.util.ArrayList<>())
                    .add(new Evidence(rs.getLong(1), rs.getString(2), rs.getString(4), done, rs.getBigDecimal(6)));
        });
        return out;
    }
}
