package com.klx.learninghub.training.repository;

import com.klx.learninghub.training.domain.TrainingAssignment;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TrainingAssignmentRepository extends JpaRepository<TrainingAssignment, String> {
}
