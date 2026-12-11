package com.klx.learninghub.people.repository;

import com.klx.learninghub.people.domain.BusinessUnit;

import org.springframework.data.jpa.repository.JpaRepository;

public interface BusinessUnitRepository extends JpaRepository<BusinessUnit, String> {
}
