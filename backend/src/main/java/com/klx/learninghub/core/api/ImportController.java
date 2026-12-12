package com.klx.learninghub.core.api;

import com.klx.learninghub.core.domain.DiagnosticSeverity;
import com.klx.learninghub.core.domain.ImportBatch;
import com.klx.learninghub.core.domain.ImportDiagnostic;
import com.klx.learninghub.core.security.RequireRole;
import com.klx.learninghub.core.service.ImportBatchService;
import com.klx.learninghub.shared.domain.AppRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Importações e diagnósticos (AT02)")
@RestController
@RequestMapping("/api/imports")
@RequireRole(AppRole.TRAINING)
@RequiredArgsConstructor
public class ImportController {

    private final ImportBatchService service;

    public record BatchResponse(Long importBatchId, String fileName, String fileKind, String fileSha256, Integer rowCount,
                                Instant importedAt, Long importedBy, boolean initialLoad, String status,
                                Map<String, Long> diagnosticsByCode, Map<String, Long> diagnosticsBySeverity) {
    }

    public record DiagnosticResponse(Long diagnosticId, DiagnosticSeverity severity, String code, String message,
                                     Long importBatchId, String fileName, Integer sourceRow, String externalId,
                                     Long employeeId, boolean resolved, Map<String, Object> rawRecord) {
        static DiagnosticResponse from(ImportDiagnostic d) {
            ImportBatch b = d.getImportBatch();
            return new DiagnosticResponse(d.getDiagnosticId(), d.getSeverity(), d.getCode(), d.getMessage(),
                    b == null ? null : b.getImportBatchId(), b == null ? null : b.getFileName(), d.getSourceRow(),
                    d.getExternalId(), d.getEmployeeId(), d.isResolved(), d.getRawRecord());
        }
    }

    private BatchResponse toResponse(ImportBatch b) {
        return new BatchResponse(b.getImportBatchId(), b.getFileName(), b.getFileKind(), b.getFileSha256(), b.getRowCount(),
                b.getImportedAt(), b.getImportedBy(), b.isInitialLoad(), b.getStatus(), service.summarize(b.getImportBatchId()), service.countsBySeverity(b.getImportBatchId()));
    }

    @Operation(summary = "Lotes de importação (mais recentes primeiro)")
    @GetMapping
    public PageResponse<BatchResponse> list(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return PageResponse.from(service.list(org.springframework.data.domain.PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100)))
                .map(this::toResponse));
    }

    @Operation(summary = "Detalhe de um lote, com a contagem de diagnósticos por código")
    @GetMapping("/{batchId}")
    public BatchResponse get(@PathVariable Long batchId) {
        return toResponse(service.get(batchId));
    }

    @Operation(summary = "Diagnósticos (linhas rejeitadas ou por resolver), com ficheiro e linha")
    @GetMapping("/diagnostics")
    public PageResponse<DiagnosticResponse> diagnostics(@RequestParam(required = false) Long batchId,
                                                        @RequestParam(required = false) DiagnosticSeverity severity,
                                                        @RequestParam(required = false) String code,
                                                        @RequestParam(required = false) Boolean resolved,
                                                        @RequestParam(defaultValue = "0") int page,
                                                        @RequestParam(defaultValue = "50") int size) {
        return PageResponse.from(service.searchDiagnostics(batchId, severity, code, resolved, page, size).map(DiagnosticResponse::from));
    }
}
