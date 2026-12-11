package com.klx.learninghub.learningpath.domain;

import jakarta.persistence.*;
import java.time.LocalDate;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Atribuição de uma trilha a um colaborador.
 * <p>Tabela: learning_path_assignment. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "learning_path_assignment")
@Getter
@Setter
@NoArgsConstructor
public class LearningPathAssignment {

    @Id
    private String pathAssignmentId;

    @Column(nullable = false)
    private Long employeeId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "path_id", nullable = false)
    private LearningPath path;

    private LocalDate assignedDate;

    private LocalDate targetDate;

    private String provenance;
}
