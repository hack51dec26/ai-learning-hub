package com.klx.learninghub.activity.service;

import com.klx.learninghub.core.api.PageResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Consulta da atividade normalizada (registos, estado de conclusão, horas observadas) e totais por fornecedor. */
@Service
@RequiredArgsConstructor
public class ActivityQueryService {

    public record ActivityView(Long activityId, String source, Long employeeId, String identityStatus, String courseId,
                               String contentName, String contentType, BigDecimal progressPercent, boolean completed,
                               OffsetDateTime completedAt, LocalDate activityDate, BigDecimal observedHours,
                               BigDecimal estimatedHours, String periodLabel, Long importBatchId, Integer sourceRow,
                               String rawEmail) {
    }

    public record SourceSummary(String source, long records, long resolved, long unresolved, long ambiguous,
                                long completedRecords, long recordsWithObservedHours, long recordsMissingHours,
                                BigDecimal observedHours, long distinctEmployees) {
    }

    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true)
    public PageResponse<ActivityView> list(Long employeeId, String source, String identityStatus, boolean includeEmail, int page, int size) {
        int pageSize = Math.min(Math.max(size, 1), 200);
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" where true");
        if (employeeId != null) {
            where.append(" and employee_id = ?");
            args.add(employeeId);
        }
        if (source != null) {
            where.append(" and source = ?::activity_source");
            args.add(source.toUpperCase());
        }
        if (identityStatus != null) {
            where.append(" and identity_status = ?::identity_status");
            args.add(identityStatus.toUpperCase());
        }
        long total = jdbc.queryForObject("select count(*) from learning_activity" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(pageSize);
        pageArgs.add((long) Math.max(page, 0) * pageSize);
        List<ActivityView> items = jdbc.query("""
                select activity_id, source::text, employee_id, identity_status::text, course_id, content_name, content_type,
                       progress_percent, is_completed, completed_at, activity_date, observed_hours, estimated_hours,
                       period_label, import_batch_id, source_row, raw_email
                from learning_activity""" + where + " order by activity_date desc nulls last, activity_id desc limit ? offset ?",
                (rs, i) -> new ActivityView(rs.getLong(1), rs.getString(2), (Long) rs.getObject(3), rs.getString(4), rs.getString(5),
                        rs.getString(6), rs.getString(7), rs.getBigDecimal(8), rs.getBoolean(9),
                        rs.getObject(10, OffsetDateTime.class), rs.getObject(11, LocalDate.class), rs.getBigDecimal(12), rs.getBigDecimal(13),
                        rs.getString(14), (Long) rs.getObject(15), (Integer) rs.getObject(16), includeEmail ? rs.getString(17) : null),
                pageArgs.toArray());
        return new PageResponse<>(items, Math.max(page, 0), pageSize, total, (int) Math.ceil(total / (double) pageSize));
    }

    /** Totais por fornecedor. As horas somam só horas observadas de pessoas identificadas; as linhas sem horas são contadas à parte. */
    @Transactional(readOnly = true)
    public List<SourceSummary> summary() {
        return jdbc.query("""
                select source::text,
                       count(*),
                       count(*) filter (where identity_status = 'RESOLVED'),
                       count(*) filter (where identity_status = 'UNRESOLVED'),
                       count(*) filter (where identity_status = 'AMBIGUOUS'),
                       count(*) filter (where identity_status = 'RESOLVED' and is_completed),
                       count(*) filter (where identity_status = 'RESOLVED' and observed_hours is not null),
                       count(*) filter (where identity_status = 'RESOLVED' and observed_hours is null),
                       coalesce(sum(observed_hours) filter (where identity_status = 'RESOLVED'), 0),
                       count(distinct employee_id)
                from learning_activity group by source order by source""",
                (rs, i) -> new SourceSummary(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5),
                        rs.getLong(6), rs.getLong(7), rs.getLong(8), rs.getBigDecimal(9).setScale(4, java.math.RoundingMode.HALF_UP), rs.getLong(10)));
    }
}
