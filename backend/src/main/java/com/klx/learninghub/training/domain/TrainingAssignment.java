package com.klx.learninghub.training.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Atribuição obrigatória, recomendação ou inscrição voluntária.
 * <p>Tabela: training_assignment. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "training_assignment")
@Getter
@Setter
@NoArgsConstructor
public class TrainingAssignment {

    @Id
    private String assignmentId;

    @Column(nullable = false)
    private Long employeeId;

    @Column(nullable = false)
    private String courseId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false)
    private AssignmentType type;

    @Column(nullable = false)
    private LocalDate assignedDate;

    private LocalDate targetDate;

    private Long assignedBy;

    private Instant acceptedAt;

    private UUID bulkBatchId;

    private String provenance;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;
}
