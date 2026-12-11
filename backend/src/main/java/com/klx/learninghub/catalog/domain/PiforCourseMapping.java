package com.klx.learninghub.catalog.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Correspondência sintética código PIFOR -> curso do catálogo.
 * <p>Tabela: pifor_course_mapping. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "pifor_course_mapping")
@Getter
@Setter
@NoArgsConstructor
public class PiforCourseMapping {

    @Id
    private String piforCode;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "course_id", nullable = false)
    private Course course;

    private String providerContentId;

    @Column(nullable = false)
    private Integer initialDeadlineDays = 30;

    private String provenance;
}
