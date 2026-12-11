package com.klx.learninghub.people.repository;

import com.klx.learninghub.people.domain.EmployeeEmailAlias;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmployeeEmailAliasRepository extends JpaRepository<EmployeeEmailAlias, String> {

    @Query("select a.employee.employeeId from EmployeeEmailAlias a where lower(a.email) = :email")
    List<Long> findEmployeeIdsByEmail(@Param("email") String lowerEmail);
}
