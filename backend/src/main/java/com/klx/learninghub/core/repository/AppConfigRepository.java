package com.klx.learninghub.core.repository;

import com.klx.learninghub.core.domain.AppConfig;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AppConfigRepository extends JpaRepository<AppConfig, String> {
}
