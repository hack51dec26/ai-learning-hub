package com.klx.learninghub.ifcam.service;

import com.klx.learninghub.core.error.ApiException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Rastreio de um campo do diretório IFCAM (AT14): valor no diretório anterior → valor no RH atual → movimento que o originou → valor exportado.
 * Só lê; não recalcula nada, por isso o que mostra é exatamente o que a execução gravou.
 */
@Service
@RequiredArgsConstructor
public class IfcamTraceService {

    /** Colunas do RH que alimentam cada campo do diretório (regras de FD 3.5). */
    private static final Map<String, List<String>> HR_COLUMNS = Map.ofEntries(
            Map.entry("Login", List.of("primary_email")), Map.entry("Mail", List.of("primary_email")),
            Map.entry("FirstName", List.of("full_name")), Map.entry("LastName", List.of("full_name")),
            Map.entry("Code", List.of("internal_klx_code", "external_klx_code")), Map.entry("PositionTitle", List.of("job_title")),
            Map.entry("Category", List.of("employee_type")), Map.entry("Structures.Structure.ExternalId", List.of("primary_bu")),
            Map.entry("ManagerExternalId#", List.of("manager_id")), Map.entry("JobStartedOn#", List.of("internalization_date", "entry_date")),
            Map.entry("OptionalField4#", List.of("primary_bu", "hr_role", "employee_type")), Map.entry("Gender", List.of("gender")),
            Map.entry("BornOn", List.of("date_of_birth")));

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    @Transactional(readOnly = true)
    public Map<String, Object> trace(String externalId, String field, Long runId) {
        Long run = runId != null ? runId : jdbc.query("select max(run_id) from ifcam_sync_run", rs -> rs.next() ? (Long) rs.getObject(1) : null);
        if (run == null) {
            throw new ApiException.NotFound("Ainda não há execuções do diretório IFCAM.");
        }
        if (jdbc.queryForObject("select count(*) from ifcam_sync_run where run_id = ?", Long.class, run) == 0) {
            throw new ApiException.NotFound("Execução inexistente.");
        }
        if (jdbc.queryForObject("select count(*) from ifcam_output_column where column_name = ?", Long.class, field) == 0) {
            throw new ApiException.BadRequest("UNKNOWN_FIELD", "Campo fora das 28 colunas do contrato: " + field);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("externalId", externalId);
        out.put("field", field);
        out.put("runId", run);
        String previous = jdbc.query("select fields->>? from ifcam_directory_previous where external_id = ?", rs -> rs.next() ? rs.getString(1) : null, field, externalId);
        boolean inPrevious = jdbc.queryForObject("select count(*) from ifcam_directory_previous where external_id = ?", Long.class, externalId) > 0;
        var exported = jdbc.queryForList("select employee_id, fields->>? as value from ifcam_directory_export where run_id = ? and external_id = ?", field, run, externalId);
        if (!inPrevious && exported.isEmpty()
                && jdbc.queryForObject("select count(*) from ifcam_change_report where run_id = ? and external_id = ?", Long.class, run, externalId) == 0) {
            throw new ApiException.NotFound("ExternalId desconhecido nesta execução: " + externalId);
        }
        out.put("previousValue", previous);
        out.put("previousDirectory", Map.of("present", inPrevious));
        Long employeeId = exported.isEmpty() ? null : (Long) exported.get(0).get("employee_id");
        out.put("exportedValue", exported.isEmpty() ? null : exported.get(0).get("value"));
        out.put("inExport", !exported.isEmpty());
        out.put("changes", jdbc.queryForList("select action::text as action, field, before_value as \"before\", after_value as \"after\", movement_id as \"movementId\" "
                + "from ifcam_change_report where run_id = ? and external_id = ? and (field = ? or field = '*') order by change_id", run, externalId, field));
        if (employeeId == null) {
            employeeId = jdbc.query("select employee_id from ifcam_change_report c join employee e on e.ifcam_external_id = c.external_id where c.run_id = ? and c.external_id = ? limit 1",
                    rs -> rs.next() ? rs.getLong(1) : null, run, externalId);
        }
        if (employeeId == null) {
            employeeId = jdbc.query("select employee_id from employee where ifcam_external_id = ?", rs -> rs.next() ? rs.getLong(1) : null, externalId);
        }
        out.put("employeeId", employeeId);
        if (employeeId != null) {
            Map<String, Object> hr = new LinkedHashMap<>();
            for (String col : HR_COLUMNS.getOrDefault(field, List.of())) {
                hr.put(col, jdbc.query("select " + col + "::text from employee where employee_id = ?", rs -> rs.next() ? rs.getString(1) : null, employeeId));
            }
            out.put("hrSource", hr);
            out.put("movements", jdbc.query("select movement_id, scenario::text, effective_date, applied_at, before_json::text, after_json::text from employee_movement where employee_id = ? order by movement_id",
                    (rs, i) -> {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("movementId", rs.getString(1));
                        m.put("scenario", rs.getString(2));
                        m.put("effectiveDate", rs.getString(3));
                        m.put("applied", rs.getObject(4) != null);
                        m.put("before", rs.getString(5) == null ? null : json.readValue(rs.getString(5), Object.class));
                        m.put("after", rs.getString(6) == null ? null : json.readValue(rs.getString(6), Object.class));
                        return m;
                    }, employeeId));
        } else {
            out.put("hrSource", Map.of());
            out.put("movements", List.of());
        }
        return out;
    }
}
