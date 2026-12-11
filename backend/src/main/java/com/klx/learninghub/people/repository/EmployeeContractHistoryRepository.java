package com.klx.learninghub.people.repository;

import com.klx.learninghub.people.domain.EmployeeContractHistory;

import org.springframework.data.jpa.repository.JpaRepository;

public interface EmployeeContractHistoryRepository extends JpaRepository<EmployeeContractHistory, Long> {
}
