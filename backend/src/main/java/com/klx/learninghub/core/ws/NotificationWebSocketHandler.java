package com.klx.learninghub.core.ws;

import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.core.service.NotificationService;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.ObjectMapper;

/**
 * Canal só de descida (servidor → cliente): empurra as notificações novas da PRÓPRIA sessão. A tabela {@code notification} continua a
 * ser a fonte da verdade; o socket só avisa. Quem perdeu mensagens (ligação em baixo) recupera com {@code GET /api/notifications}.
 * Do cliente só se aceita "ping" (responde "pong"); qualquer outro texto é ignorado.
 */
@Component
@RequiredArgsConstructor
public class NotificationWebSocketHandler extends TextWebSocketHandler {

    static final String SESSION_ATTR = "klx.session";

    private final NotificationSocketRegistry registry;
    private final NotificationService notifications;
    private final ObjectMapper json;

    @Override
    public void afterConnectionEstablished(WebSocketSession ws) throws Exception {
        Session s = (Session) ws.getAttributes().get(SESSION_ATTR);
        var safe = registry.register(s.employeeId(), s.role(), ws);
        if (safe == null) {
            ws.close(CloseStatus.POLICY_VIOLATION.withReason("Demasiadas ligações abertas"));
            return;
        }
        ws.getAttributes().put("klx.safe", safe);
        safe.sendMessage(new TextMessage(json.writeValueAsString(Map.of(
                "event", "connected", "employeeId", s.employeeId(), "role", s.role().name(), "unread", notifications.unread(s)))));
    }

    @Override
    protected void handleTextMessage(WebSocketSession ws, TextMessage message) throws Exception {
        if ("ping".equals(message.getPayload().trim())) {
            Object safe = ws.getAttributes().get("klx.safe");
            ((org.springframework.web.socket.WebSocketSession) (safe == null ? ws : safe)).sendMessage(new TextMessage("pong"));
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession ws, CloseStatus status) {
        Session s = (Session) ws.getAttributes().get(SESSION_ATTR);
        if (s != null) {
            registry.unregister(s.employeeId(), s.role(), ws.getId());
        }
    }
}
