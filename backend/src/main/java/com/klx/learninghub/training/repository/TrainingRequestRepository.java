package com.klx.learninghub.training.repository;

import com.klx.learninghub.training.domain.TrainingRequest;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TrainingRequestRepository extends JpaRepository<TrainingRequest, String> {
}
