package com.klx.learninghub.core.ws;

import com.klx.learninghub.core.service.NotificationService;
import com.klx.learninghub.core.service.NotificationService.NotificationCreated;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.ObjectMapper;

/**
 * Empurra a notificação para o destinatário DEPOIS do commit: se a transação de negócio falhar não se avisa ninguém de algo que não
 * aconteceu. Uma falha do socket nunca afeta o negócio (o evento corre já fora da transação).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationPushListener {

    private final NotificationSocketRegistry registry;
    private final NotificationService notifications;
    private final ObjectMapper json;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onCreated(NotificationCreated event) {
        var n = event.notification();
        try {
            if (registry.connections(n.recipientEmployeeId(), n.recipientRole()) == 0) {
                return;   // ninguém ligado: fica na tabela para a próxima consulta
            }
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("event", "notification");
            payload.put("notification", n);
            payload.put("unread", notifications.unread(n.recipientEmployeeId(), n.recipientRole()));
            registry.send(n.recipientEmployeeId(), n.recipientRole(), json.writeValueAsString(payload));
        } catch (RuntimeException e) {
            log.warn("Push da notificação {} falhou (fica disponível por consulta): {}", n.notificationId(), e.toString());
        }
    }
}
