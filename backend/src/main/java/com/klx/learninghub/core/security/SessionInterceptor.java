package com.klx.learninghub.core.security;

import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.shared.domain.AppRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Autenticação "demo" (FD 3.9: sessões, não credenciais) e autorização por role no servidor.
 * Cabeçalhos: X-Session-Email e X-Session-Role (um único valor).
 */
@Component
@RequiredArgsConstructor
public class SessionInterceptor implements HandlerInterceptor {

    public static final String EMAIL_HEADER = "X-Session-Email";
    public static final String ROLE_HEADER = "X-Session-Role";

    private final SessionResolver resolver;
    private final CurrentSession currentSession;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        String email = request.getHeader(EMAIL_HEADER);
        if (email == null || email.isBlank()) {
            throw new ApiException.Unauthorized("Falta o cabeçalho " + EMAIL_HEADER + ".");
        }
        List<String> roles = Collections.list(request.getHeaders(ROLE_HEADER));
        if (roles.isEmpty() || roles.get(0).isBlank()) {
            throw new ApiException.Unauthorized("Falta o cabeçalho " + ROLE_HEADER + ".");
        }
        if (roles.size() > 1 || roles.get(0).contains(",") || roles.get(0).trim().contains(" ")) {
            throw new ApiException.BadRequest("ROLE_COMBINATION",
                    "Cada sessão usa exatamente um role; combinar roles não é permitido.");
        }
        AppRole role = parse(roles.get(0).trim());

        Session session = resolver.resolve(email.trim(), role);
        currentSession.set(session);

        RequireRole required = AnnotatedElementUtils.findMergedAnnotation(method.getMethod(), RequireRole.class);
        if (required == null) {
            required = AnnotatedElementUtils.findMergedAnnotation(method.getBeanType(), RequireRole.class);
        }
        if (required != null && Arrays.stream(required.value()).noneMatch(r -> r == session.role())) {
            throw new ApiException.Forbidden("O role " + session.role() + " não pode aceder a este recurso.");
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        currentSession.clear();
    }

    private static AppRole parse(String value) {
        try {
            return AppRole.valueOf(value.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new ApiException.BadRequest("Role inválido: " + value + ". Valores: " + Arrays.toString(AppRole.values()));
        }
    }
}
