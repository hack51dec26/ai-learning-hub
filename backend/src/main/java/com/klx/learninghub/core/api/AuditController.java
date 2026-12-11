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

    @Operation(summary = "Consulta o trilho de auditoria (mais recentes primeiro)")
    @GetMapping
    public PageResponse<AuditEntryResponse> search(@RequestParam(required = false) String entityType,
                                                   @RequestParam(required = false) String entityId,
                                                   @RequestParam(required = false) String action,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "50") int size) {
        var pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE));
        return PageResponse.from(service.search(entityType, entityId, action, pageable).map(AuditEntryResponse::from));
    }
}
