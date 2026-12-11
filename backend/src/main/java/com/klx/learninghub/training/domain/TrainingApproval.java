package com.klx.learninghub.training.domain;

import jakarta.persistence.*;
import java.time.LocalDate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Decisão de um estágio (Manager -> Training -> Finance se pago).
 * <p>Tabela: training_approval. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "training_approval")
@Getter
@Setter
@NoArgsConstructor
public class TrainingApproval {

    @Id
    private String approvalId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "request_id", nullable = false)
    private TrainingRequest request;

    @Column(nullable = false)
    private Short sequence;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false)
    private ApprovalRole role;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false)
    private ApprovalDecision decision;

    private LocalDate decisionDate;

    private Long approverEmployeeId;

    private String comment;

    private String provenance;
}
