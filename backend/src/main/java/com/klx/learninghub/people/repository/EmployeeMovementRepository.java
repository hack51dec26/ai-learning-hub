package com.klx.learninghub.people.repository;

import com.klx.learninghub.people.domain.EmployeeMovement;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmployeeMovementRepository extends JpaRepository<EmployeeMovement, String> {

    List<EmployeeMovement> findAllByOrderByMovementIdAsc();

    /** Bloqueia a linha: dois pedidos simultâneos não aplicam o mesmo movimento duas vezes (idempotência). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from EmployeeMovement m where m.movementId = :id")
    Optional<EmployeeMovement> lockById(@Param("id") String id);
}
