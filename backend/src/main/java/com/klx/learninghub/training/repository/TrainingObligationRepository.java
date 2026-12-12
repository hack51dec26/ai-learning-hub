package com.klx.learninghub.training.repository;

import com.klx.learninghub.training.domain.TrainingObligation;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TrainingObligationRepository extends JpaRepository<TrainingObligation, Long> {
}
