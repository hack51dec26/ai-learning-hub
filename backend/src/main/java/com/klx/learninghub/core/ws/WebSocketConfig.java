package com.klx.learninghub.core.ws;

import com.klx.learninghub.core.security.Session;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Endpoint {@code /api/ws/notifications?ticket=...} (sob /api para o nginx o encaminhar). O handshake só passa com um bilhete válido de
 * uso único (ver {@link NotificationTicketService}); sem ele responde 401. Origens: o bilhete já exige uma chamada autenticada que um
 * site de terceiros não consegue fazer, por isso a origem não é a defesa; configure {@code klx.ws.allowed-origins} para restringir.
 */
@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketConfigurer {

    public static final String PATH = "/api/ws/notifications";

    private final NotificationWebSocketHandler handler;
    private final NotificationTicketService tickets;

    @Value("${klx.ws.allowed-origins:*}")
    private String[] allowedOrigins;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, PATH).addInterceptors(new TicketInterceptor()).setAllowedOriginPatterns(allowedOrigins);
    }

    private final class TicketInterceptor implements HandshakeInterceptor {

        @Override
        public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler wsHandler, Map<String, Object> attributes) {
            String ticket = UriComponentsBuilder.fromUri(request.getURI()).build().getQueryParams().getFirst("ticket");
            Session session = tickets.consume(ticket);
            if (session == null) {
                response.setStatusCode(HttpStatus.UNAUTHORIZED);
                return false;
            }
            attributes.put(NotificationWebSocketHandler.SESSION_ATTR, session);
            return true;
        }

        @Override
        public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler wsHandler, Exception exception) {
            // nada a fazer
        }
    }
}
