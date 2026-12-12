package com.klx.learninghub.learningpath.repository;

import com.klx.learninghub.learningpath.domain.LearningPathAssignment;

import org.springframework.data.jpa.repository.JpaRepository;

public interface LearningPathAssignmentRepository extends JpaRepository<LearningPathAssignment, String> {
}
