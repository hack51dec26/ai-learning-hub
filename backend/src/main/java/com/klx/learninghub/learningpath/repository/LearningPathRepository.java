package com.klx.learninghub.learningpath.repository;

import com.klx.learninghub.learningpath.domain.LearningPath;

import org.springframework.data.jpa.repository.JpaRepository;

public interface LearningPathRepository extends JpaRepository<LearningPath, String> {
}
