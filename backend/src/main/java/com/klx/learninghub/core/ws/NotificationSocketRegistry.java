package com.klx.learninghub.core.ws;

import com.klx.learninghub.shared.domain.AppRole;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

/**
 * Ligações abertas por (pessoa, role): a mesma pessoa com sessões de roles diferentes (ex.: Training e Finance) recebe só o que é de cada
 * role. Estado em memória desta instância. Limita as ligações por sessão e envia pings periódicos para o nginx e os firewalls não
 * derrubarem ligações ociosas.
 */
@Slf4j
@Component
public class NotificationSocketRegistry {

    public static final int MAX_PER_USER = 5;

    private final Map<String, Set<ConcurrentWebSocketSessionDecorator>> byUser = new ConcurrentHashMap<>();
    private final ScheduledExecutorService pinger = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "ws-notification-ping");
        t.setDaemon(true);
        return t;
    });

    public NotificationSocketRegistry() {
        pinger.scheduleAtFixedRate(this::pingAll, 25, 25, TimeUnit.SECONDS);
    }

    static String key(Long employeeId, AppRole role) {
        return employeeId + ":" + role.name();
    }

    /** Regista a ligação; falso se a pessoa já tem o máximo de ligações abertas. */
    public ConcurrentWebSocketSessionDecorator register(Long employeeId, AppRole role, WebSocketSession session) {
        Set<ConcurrentWebSocketSessionDecorator> set = byUser.computeIfAbsent(key(employeeId, role), k -> new CopyOnWriteArraySet<>());
        synchronized (set) {
            if (set.size() >= MAX_PER_USER) {
                return null;
            }
            ConcurrentWebSocketSessionDecorator safe = new ConcurrentWebSocketSessionDecorator(session, 5_000, 64 * 1024);
            set.add(safe);
            return safe;
        }
    }

    public void unregister(Long employeeId, AppRole role, String sessionId) {
        Set<ConcurrentWebSocketSessionDecorator> set = byUser.get(key(employeeId, role));
        if (set != null) {
            set.removeIf(s -> s.getId().equals(sessionId));
            if (set.isEmpty()) {
                byUser.remove(key(employeeId, role), set);
            }
        }
    }

    /** Envia a todas as ligações da pessoa/role; as que falham são fechadas e removidas. Devolve quantas receberam. */
    public int send(Long employeeId, AppRole role, String json) {
        Set<ConcurrentWebSocketSessionDecorator> set = byUser.get(key(employeeId, role));
        if (set == null) {
            return 0;
        }
        int sent = 0;
        for (ConcurrentWebSocketSessionDecorator s : List.copyOf(set)) {
            try {
                if (s.isOpen()) {
                    s.sendMessage(new TextMessage(json));
                    sent++;
                } else {
                    set.remove(s);
                }
            } catch (IOException | RuntimeException e) {
                log.debug("Falha a enviar para a ligação {}: {}", s.getId(), e.toString());
                set.remove(s);
                try {
                    s.close(CloseStatus.SESSION_NOT_RELIABLE);
                } catch (IOException ignored) {
                    // já está fechada
                }
            }
        }
        return sent;
    }

    public int connections(Long employeeId, AppRole role) {
        Set<ConcurrentWebSocketSessionDecorator> set = byUser.get(key(employeeId, role));
        return set == null ? 0 : set.size();
    }

    private void pingAll() {
        byUser.values().forEach(set -> set.forEach(s -> {
            try {
                if (s.isOpen()) {
                    s.sendMessage(new PingMessage());
                }
            } catch (IOException | RuntimeException e) {
                set.remove(s);
            }
        }));
    }

    @PreDestroy
    void shutdown() {
        pinger.shutdownNow();
    }
}
