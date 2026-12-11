package com.klx.learninghub.core.repository;

import com.klx.learninghub.core.domain.Notification;

import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
}
