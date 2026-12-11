package com.klx.learninghub.catalog.repository;

import com.klx.learninghub.catalog.domain.Course;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CourseRepository extends JpaRepository<Course, String> {
}
