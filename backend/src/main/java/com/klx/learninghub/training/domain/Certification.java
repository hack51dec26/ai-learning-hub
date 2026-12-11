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
 * Certificação registada e validada pela Training; renovação aponta para a que substitui.
 * <p>Tabela: certification. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "certification")
@Getter
@Setter
@NoArgsConstructor
public class Certification {

    @Id
    private String certificationId;

    @Column(nullable = false)
    private Long employeeId;

    @Column(nullable = false)
    private String name;

    private String issuer;

    private LocalDate obtainedDate;

    private LocalDate expirationDate;

    @Column(nullable = false)
    private boolean roleRelevant = false;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false)
    private ValidationState validationState = ValidationState.PENDING;

    @Column(nullable = false)
    private String evidenceReference;

    @Column(nullable = false)
    private BigDecimal costEur = BigDecimal.ZERO;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "replaces_certification_id")
    private Certification replacesCertification;

    private Long validatedBy;

    private LocalDate validatedAt;

    private String provenance;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;
}
