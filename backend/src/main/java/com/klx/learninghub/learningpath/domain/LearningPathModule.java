package com.klx.learninghub.learningpath.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Módulo (curso) de uma trilha; os obrigatórios definem o denominador.
 * <p>Tabela: learning_path_module. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "learning_path_module")
@Getter
@Setter
@NoArgsConstructor
public class LearningPathModule {

    @Id
    private String moduleId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "path_id", nullable = false)
    private LearningPath path;

    @Column(nullable = false)
    private String courseId;

    @Column(nullable = false)
    private boolean mandatory = true;

    @Column(nullable = false)
    private Integer sequence;
}
