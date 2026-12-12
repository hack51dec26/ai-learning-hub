package com.klx.learninghub.core.service;

import com.klx.learninghub.core.domain.NotificationType;
import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.shared.domain.AppRole;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Notificações na aplicação (AT06), sem entrega externa. O {@code dedup_key} único torna cada evento idempotente:
 * reprocessar o mesmo evento não duplica. Quem gera um evento escolhe a chave (ex.: {@code transition:<obrigação>:<estado>:<prazo>}).
 * Cada notificação é para um destinatário e um role, e só esse par a vê: nunca se fabrica uma visão alheia.
 */
@Service
@RequiredArgsConstructor
public class NotificationService {

    public record View(Long notificationId, Long recipientEmployeeId, AppRole recipientRole, NotificationType type, String entityType,
                       String entityId, String message, java.time.Instant createdAt, java.time.Instant readAt) {
    }

    public record Page(List<View> items, int page, int size, long totalElements, long unread) {
    }

    /** Publicado quando a notificação é gravada; o push só sai DEPOIS do commit (ver NotificationPushListener). */
    public record NotificationCreated(View notification) {
    }

    private final JdbcTemplate jdbc;
    private final org.springframework.context.ApplicationEventPublisher events;
    private final AuditService audit;

    /** Cria a notificação se a chave ainda não existe. Devolve se foi criada (falso = evento já processado). */
    @Transactional
    public boolean send(Long recipientEmployeeId, AppRole recipientRole, NotificationType type, String entityType, String entityId,
                        String dedupKey, String message, Long createdBy) {
        if (recipientEmployeeId == null) {
            return false;
        }
        List<Long> created = jdbc.queryForList("""
                insert into notification (recipient_employee_id, recipient_role, type, entity_type, entity_id, dedup_key, message, created_by)
                values (?, ?::app_role, ?::notification_type, ?, ?, ?, ?, ?)
                on conflict (dedup_key) do nothing
                returning notification_id""", Long.class, recipientEmployeeId, recipientRole.name(), type.name(), entityType, entityId,
                dedupKey, message, createdBy);
        if (created.isEmpty()) {
            return false;   // evento já processado: nada a publicar
        }
        Map<String, Object> details = new java.util.LinkedHashMap<>();
        details.put("type", type.name());
        details.put("recipientEmployeeId", recipientEmployeeId);
        details.put("recipientRole", recipientRole.name());
        details.put("entityType", entityType);
        details.put("entityId", entityId);
        details.put("dedupKey", dedupKey);
        audit.record("NOTIFICATION_CREATED", "notification", String.valueOf(created.get(0)), null, null, details);   // FD 2.14: notificações ficam no trilho
        events.publishEvent(new NotificationCreated(view(created.get(0))));
        return true;
    }

    @Transactional(readOnly = true)
    public Page mine(Session s, boolean unreadOnly, NotificationType type, int page, int size) {
        int sz = Math.min(Math.max(size, 1), 200);
        int pg = Math.max(page, 0);
        List<Object> args = new ArrayList<>(List.of(s.employeeId(), s.role().name()));
        String where = "recipient_employee_id = ? and recipient_role = ?::app_role";
        if (unreadOnly) {
            where += " and read_at is null";
        }
        if (type != null) {
            where += " and type = ?::notification_type";
            args.add(type.name());
        }
        Long total = jdbc.queryForObject("select count(*) from notification where " + where, Long.class, args.toArray());
        args.add(sz);
        args.add(pg * sz);
        List<View> items = jdbc.query("select notification_id, recipient_employee_id, recipient_role::text, type::text, entity_type, entity_id, message, "
                + "created_at, read_at from notification where " + where + " order by created_at desc, notification_id desc limit ? offset ?",
                (rs, i) -> new View(rs.getLong(1), rs.getLong(2), AppRole.valueOf(rs.getString(3)), NotificationType.valueOf(rs.getString(4)),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getTimestamp(8).toInstant(),
                        rs.getTimestamp(9) == null ? null : rs.getTimestamp(9).toInstant()), args.toArray());
        return new Page(items, pg, sz, total == null ? 0 : total, unread(s));
    }

    @Transactional(readOnly = true)
    public long unread(Session s) {
        return unread(s.employeeId(), s.role());
    }

    @Transactional(readOnly = true)
    public long unread(Long employeeId, AppRole role) {
        Long n = jdbc.queryForObject("select count(*) from notification where recipient_employee_id = ? and recipient_role = ?::app_role and read_at is null",
                Long.class, employeeId, role.name());
        return n == null ? 0 : n;
    }

    private View view(Long id) {
        return jdbc.query("select notification_id, recipient_employee_id, recipient_role::text, type::text, entity_type, entity_id, message, created_at, read_at "
                + "from notification where notification_id = ?", (rs, i) -> new View(rs.getLong(1), rs.getLong(2), AppRole.valueOf(rs.getString(3)),
                NotificationType.valueOf(rs.getString(4)), rs.getString(5), rs.getString(6), rs.getString(7), rs.getTimestamp(8).toInstant(),
                rs.getTimestamp(9) == null ? null : rs.getTimestamp(9).toInstant()), id).get(0);
    }

    @Transactional
    public View markRead(Session s, Long id) {
        int n = jdbc.update("update notification set read_at = coalesce(read_at, ?) where notification_id = ? and recipient_employee_id = ? and recipient_role = ?::app_role",
                new Timestamp(System.currentTimeMillis()), id, s.employeeId(), s.role().name());
        if (n == 0) {
            throw new ApiException.NotFound("Notificação não encontrada.");
        }
        return view(id);
    }
}
