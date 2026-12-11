package com.klx.learninghub.training.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Pedido de formação/certificação sujeito a aprovação. Curso OU certificação.
 * <p>Tabela: training_request. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "training_request")
@Getter
@Setter
@NoArgsConstructor
public class TrainingRequest {

    @Id
    private String requestId;

    @Column(nullable = false)
    private Long employeeId;

    private String courseId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "certification_id")
    private Certification certification;

    @Column(nullable = false)
    private LocalDate requestDate;

    @Column(nullable = false)
    private BigDecimal costEur = BigDecimal.ZERO;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 3, columnDefinition = "char(3)")
    private String currency = "EUR";

    private BigDecimal durationHours;

    private String justification;

    private String costCentre;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false)
    private RequestState state = RequestState.PENDING;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "resulting_assignment_id")
    private TrainingAssignment resultingAssignment;

    private String provenance;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;
}
