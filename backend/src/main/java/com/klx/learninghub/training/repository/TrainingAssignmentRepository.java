package com.klx.learninghub.training.repository;

import com.klx.learninghub.training.domain.TrainingAssignment;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TrainingAssignmentRepository extends JpaRepository<TrainingAssignment, String> {

    /** Atribuições obrigatórias já feitas na data de referência (recomendações e inscrições voluntárias nunca criam obrigação). */
    @Query(value = "select * from training_assignment where type = 'MANDATORY'::assignment_type and assigned_date <= :ref "
            + "order by employee_id, assignment_id", nativeQuery = true)
    List<TrainingAssignment> findMandatoryUpTo(@Param("ref") LocalDate ref);
}
