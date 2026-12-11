package com.klx.learninghub.training.domain;

import jakarta.persistence.*;
import java.time.Instant;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Identidade de aprovador por role, configurada apenas pela Training.
 * <p>Tabela: approver_config. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "approver_config")
@Getter
@Setter
@NoArgsConstructor
public class ApproverConfig {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long approverConfigId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false)
    private ApprovalRole role;

    @Column(nullable = false)
    private Long employeeId;

    @Column(nullable = false)
    private Long configuredBy;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant configuredAt;

    @Column(nullable = false)
    private boolean active = true;
}
