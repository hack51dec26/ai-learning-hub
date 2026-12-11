package com.klx.learninghub.learningpath.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Trilha de aprendizagem.
 * <p>Tabela: learning_path. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "learning_path")
@Getter
@Setter
@NoArgsConstructor
public class LearningPath {

    @Id
    private String pathId;

    @Column(nullable = false)
    private String pathName;
}
