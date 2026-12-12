package com.klx.learninghub.training.repository;

import com.klx.learninghub.training.domain.Certification;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CertificationRepository extends JpaRepository<Certification, String> {
}
