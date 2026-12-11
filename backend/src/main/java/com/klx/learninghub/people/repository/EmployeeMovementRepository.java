package com.klx.learninghub.people.repository;

import com.klx.learninghub.people.domain.EmployeeMovement;

import org.springframework.data.jpa.repository.JpaRepository;

public interface EmployeeMovementRepository extends JpaRepository<EmployeeMovement, String> {
}
