package com.klx.learninghub.core.service;

import com.klx.learninghub.core.domain.AuditLog;
import com.klx.learninghub.core.repository.AuditLogRepository;
import com.klx.learninghub.core.repository.ImportBatchRepository;
import com.klx.learninghub.core.security.CurrentSession;
import com.klx.learninghub.core.security.Session;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Trilho de auditoria append-only (FD 2.14). Grava na MESMA transação da operação auditada: se a operação
 * falhar, o evento também não existe. O ator vem da sessão; em tarefas de sistema (importações) fica nulo.
 * A imutabilidade é garantida também no banco (V11: trigger forbid_modification).
 */
@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogRepository repository;
    private final ImportBatchRepository importBatches;
    private final CurrentSession currentSession;

    @Transactional
    public AuditLog record(String action, String entityType, String entityId,
                           Map<String, Object> before, Map<String, Object> after, Map<String, Object> details) {
        return recordImport(action, entityType, entityId, before, after, details, null, null);
    }

    /** Variante com proveniência de ficheiro e linha (AT02/AT14). */
    @Transactional
    public AuditLog recordImport(String action, String entityType, String entityId,
                                 Map<String, Object> before, Map<String, Object> after, Map<String, Object> details,
                                 Long importBatchId, Integer sourceRow) {
        AuditLog log = new AuditLog();
        currentSession.get().map(Session::employeeId).ifPresent(log::setActorEmployeeId);
        currentSession.get().map(Session::role).ifPresent(log::setActorRole);
        log.setAction(action);
        log.setEntityType(entityType);
        log.setEntityId(entityId);
        log.setBeforeValue(before);
        log.setAfterValue(after);
        log.setDetails(details);
        log.setSourceRow(sourceRow);
        if (importBatchId != null) {
            log.setImportBatch(importBatches.getReferenceById(importBatchId));
        }
        return repository.save(log);
    }

    @Transactional(readOnly = true)
    public Page<AuditLog> search(String entityType, String entityId, String action, Pageable pageable) {
        return repository.search(entityType, entityId, action, pageable);
    }
}
