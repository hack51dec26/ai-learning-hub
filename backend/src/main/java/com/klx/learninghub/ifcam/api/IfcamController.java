package com.klx.learninghub.ifcam.api;

import com.klx.learninghub.core.security.CurrentSession;
import com.klx.learninghub.core.security.RequireRole;
import com.klx.learninghub.ifcam.service.IfcamSyncService;
import com.klx.learninghub.shared.domain.AppRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Diretório IFCAM (AT03)")
@RestController
@RequestMapping("/api/ifcam")
@RequireRole(AppRole.TRAINING)
@RequiredArgsConstructor
public class IfcamController {

    private static final MediaType CSV = MediaType.parseMediaType("text/csv; charset=UTF-8");

    private final IfcamSyncService sync;
    private final com.klx.learninghub.ifcam.service.IfcamTraceService trace;
    private final CurrentSession currentSession;

    @Operation(summary = "Sincronização completa: aplica os movimentos elegíveis (uma vez cada), reconcilia com o diretório anterior e guarda a execução")
    @PostMapping("/sync")
    public IfcamSyncService.RunSummary run(@RequestParam(defaultValue = "true") boolean applyMovements) {
        return sync.sync(currentSession.require(), applyMovements);
    }

    @Operation(summary = "Execuções anteriores, com contagens e hash do conteúdo (duas execuções iguais têm o mesmo hash)")
    @GetMapping("/runs")
    public List<IfcamSyncService.RunSummary> runs() {
        return sync.runs();
    }

    @Operation(summary = "Detalhe de uma execução: contagens, exceções, movimentos aplicados e normalização de esquema")
    @GetMapping("/runs/{runId}")
    public IfcamSyncService.RunSummary run(@PathVariable Long runId) {
        return sync.run(runId);
    }

    @Operation(summary = "Diretório IFCAM de 28 colunas: UTF-8 com BOM, ';', CRLF, dd/MM/yyyy")
    @GetMapping("/runs/{runId}/export.csv")
    public ResponseEntity<byte[]> export(@PathVariable Long runId) {
        return csv(sync.directoryCsv(runId), "ifcam-directory-run-" + runId + ".csv");
    }

    @Operation(summary = "Change Report: ExternalId, Action, Field, Before, After (UTF-8 com BOM, ',', CRLF)")
    @GetMapping("/runs/{runId}/change-report.csv")
    public ResponseEntity<byte[]> report(@PathVariable Long runId) {
        return csv(sync.changeReportCsv(runId), "ifcam-change-report-run-" + runId + ".csv");
    }

    @Operation(summary = "Change Report paginado e filtrável (ação, ExternalId, campo)")
    @GetMapping("/runs/{runId}/changes")
    public Map<String, Object> changes(@PathVariable Long runId, @RequestParam(required = false) String action, @RequestParam(required = false) String externalId,
                                       @RequestParam(required = false) String field, @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "100") int size) {
        return sync.changesPage(runId, action, externalId, field, page, size);
    }

    @Operation(summary = "Registos em quarentena (novos sem BU conhecida, sem código ou com ExternalId em conflito)")
    @GetMapping("/runs/{runId}/quarantine")
    public List<Map<String, Object>> quarantine(@PathVariable Long runId) {
        return sync.quarantine(runId);
    }

    @Operation(summary = "Rastreio de um campo (AT14): valor anterior, RH atual, movimento de origem e valor exportado")
    @GetMapping("/trace")
    public Map<String, Object> trace(@RequestParam String externalId, @RequestParam String field, @RequestParam(required = false) Long runId) {
        return trace.trace(externalId, field, runId);
    }

    @Operation(summary = "As 28 colunas do contrato, por ordem")
    @GetMapping("/columns")
    public List<Map<String, Object>> columns() {
        return sync.columns();
    }

    private static ResponseEntity<byte[]> csv(byte[] body, String name) {
        return ResponseEntity.ok().contentType(CSV).header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"").body(body);
    }
}
