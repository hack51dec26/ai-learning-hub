package com.klx.learninghub.core.security;

import com.klx.learninghub.core.error.ApiException;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Acesso à sessão do pedido em curso (ThreadLocal, limpa no fim de cada pedido). */
@Component
public class CurrentSession {

    private final ThreadLocal<Session> holder = new ThreadLocal<>();

    void set(Session session) {
        holder.set(session);
    }

    void clear() {
        holder.remove();
    }

    public Optional<Session> get() {
        return Optional.ofNullable(holder.get());
    }

    public Session require() {
        return get().orElseThrow(() -> new ApiException.Unauthorized("An access session is required."));
    }
}
