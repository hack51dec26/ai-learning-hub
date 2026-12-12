package com.klx.learninghub.training.service;

import com.klx.learninghub.core.domain.NotificationType;
import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.core.service.AuditService;
import com.klx.learninghub.core.service.ConfigService;
import com.klx.learninghub.core.service.NotificationService;
import com.klx.learninghub.people.service.HierarchyService;
import com.klx.learninghub.shared.domain.AppRole;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Lembrete do manager a um subordinado direto (AT06/AT07): fica visível ao destinatário e auditado. Repetir no mesmo dia não duplica. */
@Service
@RequiredArgsConstructor
public class ReminderService {

    public record Request(Long employeeId, String courseId, String message) {
    }

    public record Result(boolean created, Long employeeId, String message) {
    }

    private final HierarchyService hierarchy;
    private final NotificationService notifications;
    private final AuditService audit;
    private final ConfigService config;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Transactional(readOnly = true)
    public java.util.List<Long> remindedEmployees(Session manager, java.time.LocalDate referenceDate) {
        return jdbc.queryForList("""
                select distinct split_part(entity_id, ':', 3)::bigint from audit_log
                where actor_employee_id = ? and action = 'REMINDER_SENT'
                  and entity_id like ?
                """, Long.class, manager.employeeId(), "reminder:" + manager.employeeId() + ":%:-:" + referenceDate);
    }

    @Transactional
    public Result remind(Session manager, Request in) {
        if (in.employeeId() == null) {
            throw new ApiException.BadRequest("EMPLOYEE_REQUIRED", "Select an employee.");
        }
        if (!hierarchy.isDirectReport(manager.employeeId(), in.employeeId())) {
            throw new ApiException.Forbidden("You can send reminders only to your direct reports.");
        }
        String subject = in.courseId() == null ? "your pending training" : "course " + in.courseId();
        String text = in.message() == null || in.message().isBlank() ? "Reminder from your manager: please review " + subject + "." : in.message().trim();
        String key = "reminder:" + manager.employeeId() + ":" + in.employeeId() + ":" + (in.courseId() == null ? "-" : in.courseId()) + ":" + config.referenceDate();
        boolean created = notifications.send(in.employeeId(), AppRole.EMPLOYEE, NotificationType.MANAGER_REMINDER, "employee", String.valueOf(in.employeeId()),
                key, text, manager.employeeId());
        if (created) {
            Map<String, Object> after = new LinkedHashMap<>();
            after.put("employeeId", in.employeeId());
            after.put("courseId", in.courseId());
            after.put("message", text);
            audit.record("REMINDER_SENT", "notification", key, null, after, null);
        }
        return new Result(created, in.employeeId(), text);
    }
}
