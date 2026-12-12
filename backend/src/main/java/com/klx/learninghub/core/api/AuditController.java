package com.klx.learninghub.core.api;

import com.klx.learninghub.core.domain.AuditLog;
import com.klx.learninghub.core.security.RequireRole;
import com.klx.learninghub.core.service.AuditService;
import com.klx.learninghub.shared.domain.AppRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Auditoria (AT14)")
@RestController
@RequestMapping("/api/audit")
@RequireRole(AppRole.TRAINING)
@RequiredArgsConstructor
public class AuditController {

    private static final int MAX_PAGE_SIZE = 200;

    private final AuditService service;
    private final com.klx.learninghub.core.security.CurrentSession currentSession;

    public record AuditEntryResponse(Long auditId, Instant occurredAt, Long actorEmployeeId, AppRole actorRole,
                                     String action, String entityType, String entityId, Long importBatchId,
                                     Integer sourceRow, Map<String, Object> before, Map<String, Object> after,
                                     Map<String, Object> details) {
        static AuditEntryResponse from(AuditLog a) {
            return new AuditEntryResponse(a.getAuditId(), a.getOccurredAt(), a.getActorEmployeeId(), a.getActorRole(),
                    a.getAction(), a.getEntityType(), a.getEntityId(),
                    a.getImportBatch() == null ? null : a.getImportBatch().getImportBatchId(),
                    a.getSourceRow(), a.getBeforeValue(), a.getAfterValue(), a.getDetails());
        }
    }

    @Operation(summary = "Consulta o trilho de auditoria por entidade, ator, ação, lote de importação e período (mais recentes primeiro)")
    @GetMapping
    public PageResponse<AuditService.Row> search(@RequestParam(required = false) String entityType,
                                                 @RequestParam(required = false) String entityId,
                                                 @RequestParam(required = false) String action,
                                                 @RequestParam(required = false) Long actorEmployeeId,
                                                 @RequestParam(required = false) AppRole actorRole,
                                                 @RequestParam(required = false) Long importBatchId,
                                                 @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate from,
                                                 @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate to,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "50") int size) {
        return service.query(new AuditService.Filter(actorEmployeeId, entityType, entityId, action, importBatchId, from, to, actorRole), page, size);
    }

    @Operation(summary = "O histórico de auditoria das ações da própria sessão (qualquer role)")
    @RequireRole({AppRole.TRAINING, AppRole.MANAGER, AppRole.EMPLOYEE, AppRole.FINANCE})
    @GetMapping("/me")
    public PageResponse<AuditService.Row> mine(@RequestParam(required = false) String action, @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "50") int size) {
        return service.query(new AuditService.Filter(currentSession.require().employeeId(), null, null, action, null, null, null), page, size);
    }
}
