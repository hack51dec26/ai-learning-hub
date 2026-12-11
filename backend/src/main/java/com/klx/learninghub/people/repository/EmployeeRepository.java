package com.klx.learninghub.people.repository;

import com.klx.learninghub.people.domain.Employee;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EmployeeRepository extends JpaRepository<Employee, Long> {

    /** Identidade por email: trim e sem distinguir maiúsculas (FD 3.3). */
    Optional<Employee> findByPrimaryEmailIgnoreCase(String primaryEmail);
}
