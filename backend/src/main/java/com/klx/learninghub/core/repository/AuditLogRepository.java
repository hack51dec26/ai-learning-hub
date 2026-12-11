package com.klx.learninghub.core.repository;

import com.klx.learninghub.core.domain.AuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    @Query(value = """
            select a from AuditLog a left join fetch a.importBatch
            where (cast(:entityType as string) is null or a.entityType = :entityType)
              and (cast(:entityId as string) is null or a.entityId = :entityId)
              and (cast(:action as string) is null or a.action = :action)
            order by a.occurredAt desc, a.auditId desc
            """,
            countQuery = """
            select count(a) from AuditLog a
            where (cast(:entityType as string) is null or a.entityType = :entityType)
              and (cast(:entityId as string) is null or a.entityId = :entityId)
              and (cast(:action as string) is null or a.action = :action)
            """)
    Page<AuditLog> search(@Param("entityType") String entityType, @Param("entityId") String entityId,
                          @Param("action") String action, Pageable pageable);
}
