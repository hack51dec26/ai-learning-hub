package com.klx.learninghub.activity.repository;

import com.klx.learninghub.activity.service.imports.ParsedRow;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Escrita em lote de {@code learning_activity}. Um fingerprint por linha identifica-a: reimportar o mesmo ficheiro
 * não duplica nada (UNIQUE (source, row_fingerprint) como rede de segurança).
 */
@Repository
@RequiredArgsConstructor
public class ActivityStore {

    public record Existing(long activityId, String identityStatus, Long importBatchId, Integer sourceRow) {
    }

    /** Linha pronta a gravar. */
    public record NewRow(String source, String provider, String fingerprint, Long importBatchId, int sourceRow, String rawEmail,
                         Long employeeId, String identityStatus, String courseId, ParsedRow parsed, String rawJson) {
    }

    private final JdbcTemplate jdbc;

    public Map<String, Existing> existing(String source) {
        Map<String, Existing> map = new HashMap<>();
        jdbc.query("select row_fingerprint, activity_id, identity_status::text, import_batch_id, source_row from learning_activity where source = ?::activity_source",
                rs -> {
                    map.put(rs.getString(1), new Existing(rs.getLong(2), rs.getString(3),
                            rs.getObject(4) == null ? null : rs.getLong(4), rs.getObject(5) == null ? null : rs.getInt(5)));
                }, source);
        return map;
    }

    public void insertAll(List<NewRow> rows) {
        if (rows.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("""
                insert into learning_activity (source, provider, source_record_id, row_fingerprint, import_batch_id, source_row,
                  raw_email, employee_id, identity_status, provider_content_id, grouping_code, course_id, content_name, content_type,
                  registration_start, registration_end, started_at, last_access_at, completed_at, activity_date, progress_percent,
                  observed_hours, estimated_hours, is_completed, period_label, raw_record)
                values (?::activity_source, ?::provider, ?, ?, ?, ?, ?, ?, ?::identity_status, ?, ?, ?, ?, ?,
                        ?::date, ?::date, ?::timestamptz, ?::timestamptz, ?::timestamptz, ?::date, ?::numeric,
                        ?::numeric, ?::numeric, ?, ?, ?::jsonb)""",
                rows.stream().map(r -> {
                    ParsedRow p = r.parsed();
                    return new Object[] {r.source(), r.provider(), p.sourceRecordId, r.fingerprint(), r.importBatchId(), r.sourceRow(),
                            r.rawEmail(), r.employeeId(), r.identityStatus(), p.providerContentId, p.groupingCode, r.courseId(),
                            p.contentName, p.contentType, str(p.registrationStart), str(p.registrationEnd), str(p.startedAt),
                            str(p.lastAccessAt), str(p.completedAt), str(p.activityDate), str(p.progressPercent),
                            str(p.observedHours), str(p.estimatedHours), p.completed, p.periodLabel, r.rawJson()};
                }).toList());
    }

    /** Uma identidade antes por resolver passou a resolver (ou a conflituar): atualiza a linha existente. */
    public void updateIdentity(long activityId, Long employeeId, String identityStatus) {
        jdbc.update("update learning_activity set employee_id = ?, identity_status = ?::identity_status where activity_id = ?",
                employeeId, identityStatus, activityId);
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }
}
