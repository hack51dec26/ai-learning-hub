package com.klx.learninghub.ifcam.service;

import com.klx.learninghub.catalog.service.PiforRuleEngine;
import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.core.service.AuditService;
import com.klx.learninghub.core.service.ConfigKey;
import com.klx.learninghub.core.service.ConfigService;
import com.klx.learninghub.ifcam.service.IfcamSyncEngine.Change;
import com.klx.learninghub.ifcam.service.IfcamSyncEngine.ExportRow;
import com.klx.learninghub.ifcam.service.IfcamSyncEngine.PrevRow;
import com.klx.learninghub.ifcam.service.IfcamSyncEngine.Result;
import com.klx.learninghub.people.service.HrDirectoryFacts;
import com.klx.learninghub.people.service.IdentityResolver;
import com.klx.learninghub.people.service.MovementService;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Orquestra a sincronização do diretório IFCAM (AT03): aplica os movimentos de RH elegíveis (uma vez cada), corre o motor puro contra o
 * diretório anterior fornecido e guarda a execução (diretório, relatório de alterações, quarentena e exceções). O diretório anterior e o RH
 * (para além dos movimentos) nunca são alterados, por isso repetir a execução reproduz exatamente a mesma comparação.
 */
@Service
@RequiredArgsConstructor
public class IfcamSyncService {

    public record RunSummary(Long runId, java.time.LocalDate referenceDate, Instant startedAt, Map<String, Object> summary) {
    }

    private final JdbcTemplate jdbc;
    private final ConfigService config;
    private final MovementService movements;
    private final HrDirectoryFacts hr;
    private final PiforRuleEngine pifor;
    private final IdentityResolver identity;
    private final AuditService audit;
    private final ObjectMapper json;
    private final PlatformTransactionManager txManager;

    public RunSummary sync(Session training, boolean applyMovements) {
        List<MovementService.Result> applied = applyMovements ? movements.applyAll() : List.of();
        return new TransactionTemplate(txManager).execute(tx -> doSync(training, applied));
    }

    private RunSummary doSync(Session training, List<MovementService.Result> applied) {
        var ref = config.referenceDate();
        List<String> columns = jdbc.queryForList("select column_name from ifcam_output_column order by position", String.class);
        List<PrevRow> previous = new ArrayList<>();
        jdbc.query("select external_id, row_order, fields::text from ifcam_directory_previous order by row_order", rs -> {
            Map<String, String> fields = new LinkedHashMap<>();
            json.readTree(rs.getString(3)).properties().forEach(e -> fields.put(e.getKey(), e.getValue().isNull() ? "" : e.getValue().asString()));
            previous.add(new PrevRow(rs.getString(1), rs.getInt(2), fields));
        });
        var evaluator = pifor.load();
        var input = new IfcamSyncEngine.Input(columns, previous, hr.all(), hr.businessUnits(),
                new IfcamSyncEngine.Params(ref, config.getString(ConfigKey.IFCAM_DOMAIN_EXTERNAL_ID), config.getString(ConfigKey.IFCAM_NEW_EXTERNAL_ID_PREFIX),
                        String.valueOf(config.getInt(ConfigKey.IFCAM_DEFAULT_LANGUAGE))),
                (internal, bu, role) -> evaluator.evaluate(internal, bu, role).codes(),
                email -> {
                    var r = identity.resolve(email);
                    return r.found() ? Optional.of(r.employeeId()) : Optional.empty();
                }, hr.appliedMovementByEmployee());
        Result result = IfcamSyncEngine.run(input);

        byte[] dirCsv = IfcamCsv.directory(columns, result.rows().stream().map(r -> columns.stream().map(c -> r.fields().get(c)).toList()).toList());
        byte[] reportCsv = IfcamCsv.changeReport(reportRows(result.changes()));
        String hash = sha256(dirCsv) + ":" + sha256(reportCsv);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("counts", result.counts());
        summary.put("contentHash", hash);
        Map<String, Integer> byCode = new TreeMap<>();
        result.exceptions().forEach(e -> byCode.merge(e.code(), 1, Integer::sum));
        summary.put("exceptionsByCode", byCode);
        summary.put("exceptions", result.exceptions().stream().map(e -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", e.code());
            m.put("externalId", e.externalId());
            m.put("employeeId", e.employeeId());
            m.put("detail", e.detail());
            return m;
        }).toList());
        summary.put("movements", applied.stream().map(m -> Map.of("movementId", m.movementId(), "scenario", m.scenario(), "status", m.status().name())).toList());
        summary.put("schemaNormalization", schemaNormalization());

        Long runId = jdbc.queryForObject("insert into ifcam_sync_run (reference_date, run_by, finished_at, summary) values (?, ?, now(), ?::jsonb) returning run_id",
                Long.class, ref, training.employeeId(), toJson(summary));
        for (ExportRow r : result.rows()) {
            jdbc.update("insert into ifcam_directory_export (run_id, row_order, external_id, employee_id, fields) values (?, ?, ?, ?, ?::jsonb)",
                    runId, r.order(), r.externalId(), r.employeeId(), toJson(r.fields()));
        }
        for (Change c : result.changes()) {
            jdbc.update("insert into ifcam_change_report (run_id, external_id, action, field, before_value, after_value, movement_id) values (?, ?, ?::change_action, ?, ?, ?, ?)",
                    runId, c.externalId(), c.action().name(), c.field(), emptyToNull(c.before()), emptyToNull(c.after()), c.movementId());
        }
        for (var q : result.quarantine()) {
            jdbc.update("insert into ifcam_quarantine (run_id, external_id, employee_id, reason, fields) values (?, ?, ?, ?, ?::jsonb)",
                    runId, q.externalId(), q.employeeId(), q.reason(), q.fields() == null ? null : toJson(q.fields()));
        }
        audit.record("IFCAM_SYNC_RUN", "ifcam_sync_run", String.valueOf(runId), null, Map.of("counts", result.counts()), Map.of("referenceDate", ref.toString()));
        return new RunSummary(runId, ref, Instant.now(), summary);
    }

    // ---------------------------------------------------------------- consulta

    @Transactional(readOnly = true)
    public List<RunSummary> runs() {
        return jdbc.query("select run_id, reference_date, started_at, summary::text from ifcam_sync_run order by run_id desc", (rs, i) -> new RunSummary(rs.getLong(1),
                rs.getObject(2, java.time.LocalDate.class), rs.getTimestamp(3).toInstant(), brief(parse(rs.getString(4)))));
    }

    @Transactional(readOnly = true)
    public RunSummary run(Long runId) {
        List<RunSummary> l = jdbc.query("select run_id, reference_date, started_at, summary::text from ifcam_sync_run where run_id = ?", (rs, i) -> new RunSummary(rs.getLong(1),
                rs.getObject(2, java.time.LocalDate.class), rs.getTimestamp(3).toInstant(), parse(rs.getString(4))), runId);
        if (l.isEmpty()) {
            throw new ApiException.NotFound("Execução inexistente.");
        }
        return l.get(0);
    }

    @Transactional(readOnly = true)
    public byte[] directoryCsv(Long runId) {
        run(runId);
        List<String> columns = jdbc.queryForList("select column_name from ifcam_output_column order by position", String.class);
        List<List<String>> rows = new ArrayList<>();
        jdbc.query("select fields::text from ifcam_directory_export where run_id = ? order by row_order", rs -> {
            var node = json.readTree(rs.getString(1));
            rows.add(columns.stream().map(c -> node.has(c) && !node.get(c).isNull() ? node.get(c).asString() : "").toList());
        }, runId);
        return IfcamCsv.directory(columns, rows);
    }

    @Transactional(readOnly = true)
    public byte[] changeReportCsv(Long runId) {
        run(runId);
        return IfcamCsv.changeReport(reportRows(changes(runId)));
    }

    public record ChangeLine(String externalId, String action, String field, String before, String after, String movementId) {
    }

    @Transactional(readOnly = true)
    public Map<String, Object> changesPage(Long runId, String action, String externalId, String field, int page, int size) {
        run(runId);
        List<Object> args = new ArrayList<>(List.of(runId));
        StringBuilder where = new StringBuilder("run_id = ?");
        if (action != null) {
            where.append(" and action = ?::change_action");
            args.add(action.toUpperCase());
        }
        if (externalId != null) {
            where.append(" and external_id = ?");
            args.add(externalId);
        }
        if (field != null) {
            where.append(" and field = ?");
            args.add(field);
        }
        Long total = jdbc.queryForObject("select count(*) from ifcam_change_report where " + where, Long.class, args.toArray());
        int sz = Math.min(Math.max(size, 1), 500);
        int pg = Math.max(page, 0);
        args.add(sz);
        args.add(pg * sz);
        List<ChangeLine> items = jdbc.query("select external_id, action::text, field, before_value, after_value, movement_id from ifcam_change_report where " + where
                + " order by change_id limit ? offset ?", (rs, i) -> new ChangeLine(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6)), args.toArray());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        out.put("page", pg);
        out.put("size", sz);
        out.put("totalElements", total);
        return out;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> quarantine(Long runId) {
        run(runId);
        return jdbc.queryForList("select external_id as \"externalId\", employee_id as \"employeeId\", reason from ifcam_quarantine where run_id = ? order by quarantine_id", runId);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> columns() {
        return jdbc.queryForList("select position, column_name as \"name\" from ifcam_output_column order by position");
    }

    // ---------------------------------------------------------------- internos

    private List<Change> changes(Long runId) {
        return jdbc.query("select external_id, action::text, field, before_value, after_value, movement_id from ifcam_change_report where run_id = ? order by change_id",
                (rs, i) -> new Change(rs.getString(1), IfcamSyncEngine.Action.valueOf(rs.getString(2)), rs.getString(3), nz(rs.getString(4)), nz(rs.getString(5)), rs.getString(6)), runId);
    }

    private static List<List<String>> reportRows(List<Change> changes) {
        return changes.stream().map(c -> List.of(c.externalId(), capitalize(c.action().name()), c.field(), c.before(), c.after())).toList();
    }

    private static String capitalize(String s) {
        return s.charAt(0) + s.substring(1).toLowerCase();
    }

    /** O que se normalizou no esquema do diretório anterior (cabeçalhos renomeados, colunas por defeito); fica nos diagnósticos, fora do relatório de negócio. */
    private Map<String, Object> schemaNormalization() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("renamedHeaders", jdbc.query("select previous_header, canonical_header from ifcam_header_rename order by previous_header", (rs, i) -> rs.getString(1) + " → " + rs.getString(2)));
        List<String> rawKeys = new ArrayList<>();
        jdbc.query("select raw_record::text from ifcam_directory_previous order by row_order limit 1", rs -> {
            json.readTree(rs.getString(1)).propertyNames().forEach(rawKeys::add);
        });
        Map<String, String> renames = new LinkedHashMap<>();
        jdbc.query("select previous_header, canonical_header from ifcam_header_rename", rs -> { renames.put(rs.getString(1), rs.getString(2)); });
        List<String> present = rawKeys.stream().map(k -> renames.getOrDefault(k, k)).toList();
        m.put("defaultedColumns", jdbc.queryForList("select column_name from ifcam_output_column order by position", String.class).stream().filter(c -> !present.contains(c)).toList());
        return m;
    }

    private static Map<String, Object> brief(Map<String, Object> summary) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("counts", summary.get("counts"));
        m.put("contentHash", summary.get("contentHash"));
        return m;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parse(String text) {
        return json.readValue(text, Map.class);
    }

    private String toJson(Object o) {
        return json.writeValueAsString(o);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String emptyToNull(String s) {
        return s == null || s.isEmpty() ? null : s;
    }

    private static String sha256(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
