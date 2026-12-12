package com.klx.learninghub.analytics.api;

import com.klx.learninghub.analytics.service.ExportService;
import com.klx.learninghub.analytics.service.KpiService;
import com.klx.learninghub.core.security.CurrentSession;
import com.klx.learninghub.core.security.RequireRole;
import com.klx.learninghub.shared.domain.AppRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "KPIs executivos e exportações (AT13, AT14)")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class KpiController {

    private static final MediaType CSV = MediaType.parseMediaType("text/csv; charset=UTF-8");

    private final KpiService kpis;
    private final ExportService exports;
    private final CurrentSession currentSession;

    @Operation(summary = "Os 10 KPIs obrigatórios (FD 3.7) com filtros de intervalo, BU, interno/externo e pessoa; TRAINING: empresa; MANAGER: equipa")
    @RequireRole({AppRole.TRAINING, AppRole.MANAGER})
    @GetMapping("/kpis")
    public KpiService.Kpis kpis(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                @RequestParam(required = false) String businessUnit, @RequestParam(required = false) java.util.List<String> businessUnits, @RequestParam(required = false) Boolean internal,
                                @RequestParam(required = false) Long employeeId) {
        return kpis.compute(currentSession.require(), new KpiService.Filter(from, to, businessUnit, internal, employeeId, businessUnits));
    }

    @Operation(summary = "Rastreio de um KPI até aos registos do numerador e do denominador (mesmos filtros do KPI)")
    @RequireRole({AppRole.TRAINING, AppRole.MANAGER})
    @GetMapping("/kpis/trace")
    public Map<String, Object> trace(@RequestParam String kpi, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                     @RequestParam(required = false) String businessUnit, @RequestParam(required = false) java.util.List<String> businessUnits, @RequestParam(required = false) Boolean internal,
                                     @RequestParam(required = false) Long employeeId, @RequestParam(defaultValue = "0") int page,
                                     @RequestParam(defaultValue = "100") int size) {
        return kpis.trace(currentSession.require(), new KpiService.Filter(from, to, businessUnit, internal, employeeId, businessUnits), kpi, page, size);
    }

    @Operation(summary = "Exportação de conformidade no escopo da sessão, sem nome nem email (auditada)")
    @GetMapping("/exports/compliance.csv")
    public ResponseEntity<byte[]> compliance(@RequestParam(required = false) String businessUnit, @RequestParam(required = false) java.util.List<String> businessUnits, @RequestParam(required = false) Boolean internal) {
        return csv(exports.complianceCsv(currentSession.require(), businessUnit, internal, businessUnits), "compliance.csv");
    }

    @Operation(summary = "Exportação de atividade de aprendizagem no escopo e intervalo da sessão, sem nome nem email (auditada)")
    @GetMapping("/exports/learning.csv")
    public ResponseEntity<byte[]> learning(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                           @RequestParam(required = false) String businessUnit, @RequestParam(required = false) java.util.List<String> businessUnits, @RequestParam(required = false) Boolean internal) {
        return csv(exports.learningCsv(currentSession.require(), new KpiService.Filter(from, to, businessUnit, internal, null, businessUnits)), "learning.csv");
    }

    private static ResponseEntity<byte[]> csv(byte[] body, String name) {
        return ResponseEntity.ok().contentType(CSV).header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"").body(body);
    }
}
