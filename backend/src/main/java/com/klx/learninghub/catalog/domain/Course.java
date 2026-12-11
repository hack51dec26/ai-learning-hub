package com.klx.learninghub.catalog.domain;

import com.klx.learninghub.shared.domain.Provider;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Curso do catálogo. Desativa-se, nunca se apaga.
 * <p>Tabela: course. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "course")
@Getter
@Setter
@NoArgsConstructor
public class Course {

    @Id
    private String courseId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false)
    private Provider provider;

    @Column(nullable = false)
    private String providerContentId;

    @Column(nullable = false)
    private String title;

    private String description;

    private String category;

    private BigDecimal durationHours;

    @Column(nullable = false)
    private BigDecimal costEur = BigDecimal.ZERO;

    @Column(nullable = false)
    private boolean active = true;

    private String externalUrl;

    private String urlProvenance;

    private Instant deactivatedAt;

    private Long deactivatedBy;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(updatable = true)
    private Instant updatedAt;
}
