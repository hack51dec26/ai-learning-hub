package com.klx.learninghub.activity.repository;

import com.klx.learninghub.activity.domain.LearningActivity;

import org.springframework.data.jpa.repository.JpaRepository;

public interface LearningActivityRepository extends JpaRepository<LearningActivity, Long> {
}
