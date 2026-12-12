package com.klx.learninghub.training.repository;

import com.klx.learninghub.training.domain.TrainingApproval;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TrainingApprovalRepository extends JpaRepository<TrainingApproval, String> {
}
