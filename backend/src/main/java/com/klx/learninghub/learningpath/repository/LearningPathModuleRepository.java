package com.klx.learninghub.learningpath.repository;

import com.klx.learninghub.learningpath.domain.LearningPathModule;

import org.springframework.data.jpa.repository.JpaRepository;

public interface LearningPathModuleRepository extends JpaRepository<LearningPathModule, String> {
}
