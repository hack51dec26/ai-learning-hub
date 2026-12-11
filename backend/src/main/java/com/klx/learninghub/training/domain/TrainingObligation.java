package com.klx.learninghub.training.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Obrigação de CURSO ou de CERTIFICAÇÃO (exatamente uma das duas; ver CHECK obligation_course_xor_cert).
 * <p>Tabela: training_obligation. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "training_obligation")
@Getter
@Setter
@NoArgsConstructor
public class TrainingObligation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long obligationId;

    @Column(nullable = false)
    private Long employeeId;

    private String courseId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "certification_id")
    private Certification certification;

    private LocalDate targetDate;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false, columnDefinition = "text[]")
    private List<ObligationSource> sources;

    private String piforCode;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assignment_id")
    private TrainingAssignment assignment;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;
}
