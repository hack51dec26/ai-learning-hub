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
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final tools.jackson.databind.ObjectMapper json;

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

    public record Filter(Long actorEmployeeId, String entityType, String entityId, String action, Long importBatchId,
                         java.time.LocalDate from, java.time.LocalDate to, com.klx.learninghub.shared.domain.AppRole actorRole) {
        public Filter(Long actorEmployeeId, String entityType, String entityId, String action, Long importBatchId,
                      java.time.LocalDate from, java.time.LocalDate to) {
            this(actorEmployeeId, entityType, entityId, action, importBatchId, from, to, null);
        }
    }

    public record Row(Long auditId, java.time.Instant occurredAt, Long actorEmployeeId, String actorRole, String action, String entityType,
                      String entityId, Long importBatchId, Integer sourceRow, Object before, Object after, Object details) {
    }

    /** Consulta filtrada por ator, entidade, ação, lote de importação e período (UTC). Mais recentes primeiro. */
    @Transactional(readOnly = true)
    public com.klx.learninghub.core.api.PageResponse<Row> query(Filter f, int page, int size) {
        java.util.List<Object> args = new java.util.ArrayList<>();
        StringBuilder where = new StringBuilder(" where true");
        if (f.actorEmployeeId() != null) { where.append(" and actor_employee_id = ?"); args.add(f.actorEmployeeId()); }
        if (f.actorRole() != null) { where.append(" and actor_role = ?::app_role"); args.add(f.actorRole().name()); }
        if (f.entityType() != null) { where.append(" and entity_type = ?"); args.add(f.entityType()); }
        if (f.entityId() != null) { where.append(" and entity_id = ?"); args.add(f.entityId()); }
        if (f.action() != null) { where.append(" and action = ?"); args.add(f.action()); }
        if (f.importBatchId() != null) { where.append(" and import_batch_id = ?"); args.add(f.importBatchId()); }
        if (f.from() != null) { where.append(" and occurred_at >= ?::date"); args.add(f.from().toString()); }
        if (f.to() != null) { where.append(" and occurred_at < (?::date + 1)"); args.add(f.to().toString()); }
        long total = jdbc.queryForObject("select count(*) from audit_log" + where, Long.class, args.toArray());
        int sz = Math.min(Math.max(size, 1), 200);
        int pg = Math.max(page, 0);
        args.add(sz);
        args.add((long) pg * sz);
        var items = jdbc.query("select audit_id, occurred_at, actor_employee_id, actor_role::text, action, entity_type, entity_id, import_batch_id, source_row, "
                + "before_value::text, after_value::text, details::text from audit_log" + where + " order by occurred_at desc, audit_id desc limit ? offset ?",
                (rs, i) -> new Row(rs.getLong(1), rs.getTimestamp(2).toInstant(), (Long) rs.getObject(3), rs.getString(4), rs.getString(5), rs.getString(6),
                        rs.getString(7), (Long) rs.getObject(8), (Integer) rs.getObject(9), parse(rs.getString(10)), parse(rs.getString(11)), parse(rs.getString(12))), args.toArray());
        return new com.klx.learninghub.core.api.PageResponse<>(items, pg, sz, total, (int) Math.ceil(total / (double) sz));
    }

    private Object parse(String text) {
        return text == null ? null : json.readValue(text, Object.class);
    }
}
