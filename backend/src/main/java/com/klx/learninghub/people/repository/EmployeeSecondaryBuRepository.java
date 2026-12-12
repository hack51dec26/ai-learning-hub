package com.klx.learninghub.people.repository;

import com.klx.learninghub.people.domain.EmployeeSecondaryBu;
import com.klx.learninghub.people.domain.EmployeeSecondaryBuId;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EmployeeSecondaryBuRepository extends JpaRepository<EmployeeSecondaryBu, EmployeeSecondaryBuId> {
}
