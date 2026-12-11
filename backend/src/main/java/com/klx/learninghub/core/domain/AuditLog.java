package com.klx.learninghub.core.domain;

import com.klx.learninghub.shared.domain.AppRole;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.Map;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Evento de auditoria. Append-only: nunca atualizar nem apagar.
 * <p>Tabela: audit_log. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Immutable   // append-only: o Hibernate nunca emite UPDATE (e o banco bloqueia UPDATE/DELETE por trigger)
@Table(name = "audit_log")
@Getter
@Setter
@NoArgsConstructor
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long auditId;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant occurredAt;

    private Long actorEmployeeId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    private AppRole actorRole;

    @Column(nullable = false)
    private String action;

    private String entityType;

    private String entityId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "import_batch_id")
    private ImportBatch importBatch;

    private Integer sourceRow;

    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String,Object> beforeValue;

    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String,Object> afterValue;

    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String,Object> details;
}
