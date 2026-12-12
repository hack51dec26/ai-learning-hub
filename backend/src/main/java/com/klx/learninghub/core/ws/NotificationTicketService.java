package com.klx.learninghub.core.ws;

import com.klx.learninghub.core.security.Session;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

/**
 * Bilhetes de uso único para abrir o WebSocket. O navegador não consegue enviar os cabeçalhos X-Session-* num WebSocket, por isso
 * a sessão (já autenticada por HTTP normal) troca-os por um bilhete aleatório de vida curta, que o handshake consome UMA vez.
 * O bilhete fica só em memória (uma instância da API) e nunca contém dados da pessoa: aponta para a sessão guardada no servidor.
 */
@Service
public class NotificationTicketService {

    public static final Duration TTL = Duration.ofSeconds(30);

    private record Entry(Session session, Instant expiresAt) {
    }

    private final SecureRandom random = new SecureRandom();
    private final Map<String, Entry> tickets = new ConcurrentHashMap<>();

    public String issue(Session session) {
        Instant now = Instant.now();
        tickets.values().removeIf(e -> e.expiresAt().isBefore(now));   // limpeza oportunista
        byte[] raw = new byte[32];
        random.nextBytes(raw);
        String ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        tickets.put(ticket, new Entry(session, now.plus(TTL)));
        return ticket;
    }

    /** Devolve a sessão do bilhete e invalida-o; nulo se não existe, já foi usado ou expirou. */
    public Session consume(String ticket) {
        if (ticket == null || ticket.isBlank()) {
            return null;
        }
        Entry e = tickets.remove(ticket);
        return e == null || e.expiresAt().isBefore(Instant.now()) ? null : e.session();
    }
}
