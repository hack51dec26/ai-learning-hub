package com.klx.learninghub.people.repository;

import com.klx.learninghub.people.domain.EmployeeContractHistory;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmployeeContractHistoryRepository extends JpaRepository<EmployeeContractHistory, Long> {

    /** Aliases históricos aceites apenas via PersonReference do histórico contratual (FD 3.3). */
    @Query("""
            select distinct h.employee.employeeId from EmployeeContractHistory h
            where h.employee is not null
              and (lower(h.personReference) = :email or lower(h.email) = :email or lower(h.emailKlx) = :email)""")
    List<Long> findEmployeeIdsByEmail(@Param("email") String lowerEmail);
}
