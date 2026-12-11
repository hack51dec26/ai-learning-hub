package com.klx.learninghub.people.repository;

import com.klx.learninghub.people.domain.EmployeeEmailAlias;

import org.springframework.data.jpa.repository.JpaRepository;

public interface EmployeeEmailAliasRepository extends JpaRepository<EmployeeEmailAlias, String> {
}
