package com.klx.learninghub.core.service;

import com.klx.learninghub.core.domain.DiagnosticSeverity;
import com.klx.learninghub.core.domain.ImportBatch;
import com.klx.learninghub.core.domain.ImportDiagnostic;
import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.repository.ImportBatchRepository;
import com.klx.learninghub.core.repository.ImportDiagnosticRepository;
import com.klx.learninghub.core.security.CurrentSession;
import com.klx.learninghub.core.security.Session;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Base comum a todos os importadores (AT02/AT03): lote de importação e diagnósticos com ficheiro e linha.
 * Diagnóstico = linha que não pôde ser ligada ou validada; nada se descarta em silêncio.
 */
@Service
@RequiredArgsConstructor
public class ImportBatchService {

    /** Diagnóstico a gravar. {@code sourceRow}: linha do ficheiro (1 = cabeçalho). */
    public record DiagnosticDraft(DiagnosticSeverity severity, String code, String message, Integer sourceRow,
                                  String externalId, Long employeeId, Map<String, Object> rawRecord) {
    }

    private final ImportBatchRepository batches;
    private final ImportDiagnosticRepository diagnostics;
    private final CurrentSession currentSession;

    @Transactional(readOnly = true)
    public boolean alreadyImported(String sha256, String fileKind) {
        return batches.existsByFileSha256AndFileKind(sha256, fileKind);
    }

    @Transactional
    public ImportBatch start(String fileName, String fileKind, String sha256, int rowCount) {
        ImportBatch b = new ImportBatch();
        b.setFileName(fileName);
        b.setFileKind(fileKind);
        b.setFileSha256(sha256);
        b.setRowCount(rowCount);
        b.setImportedBy(currentSession.get().map(Session::employeeId).orElse(null));
        b.setStatus("completed");
        return batches.save(b);
    }

    @Transactional
    public void recordAll(ImportBatch batch, Collection<DiagnosticDraft> drafts) {
        diagnostics.saveAll(drafts.stream().map(d -> {
            ImportDiagnostic e = new ImportDiagnostic();
            e.setImportBatch(batch);
            e.setSeverity(d.severity());
            e.setCode(d.code());
            e.setMessage(d.message());
            e.setSourceRow(d.sourceRow());
            e.setExternalId(d.externalId());
            e.setEmployeeId(d.employeeId());
            e.setRawRecord(d.rawRecord());
            return e;
        }).toList());
    }

    @Transactional
    public int markResolved(Long batchId, Integer sourceRow, Collection<String> codes) {
        return diagnostics.markResolved(batchId, sourceRow, codes);
    }

    @Transactional(readOnly = true)
    public Page<ImportBatch> list(Pageable pageable) {
        return batches.findAllByOrderByImportedAtDescImportBatchIdDesc(pageable);
    }

    @Transactional(readOnly = true)
    public ImportBatch get(Long id) {
        return batches.findById(id).orElseThrow(() -> new ApiException.NotFound("Import batch not found: " + id));
    }

    @Transactional(readOnly = true)
    public Page<ImportDiagnostic> searchDiagnostics(Long batchId, DiagnosticSeverity severity, String code, Boolean resolved, int page, int size) {
        return diagnostics.search(batchId, severity, code, resolved, PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 200)));
    }

    @Transactional(readOnly = true)
    public Map<String, Long> countsBySeverity(Long batchId) {
        Map<String, Long> counts = new LinkedHashMap<>();
        diagnostics.summarize(batchId).forEach(row -> counts.merge(((DiagnosticSeverity) row[1]).name(), (Long) row[2], Long::sum));
        return counts;
    }

    /** Contagem de diagnósticos de um lote por código. */
    @Transactional(readOnly = true)
    public Map<String, Long> summarize(Long batchId) {
        Map<String, Long> out = new LinkedHashMap<>();
        List<Object[]> rows = diagnostics.summarize(batchId);
        rows.stream().sorted((a, b) -> ((String) a[0]).compareTo((String) b[0])).forEach(r -> out.merge((String) r[0], (Long) r[2], Long::sum));
        return out;
    }
}
