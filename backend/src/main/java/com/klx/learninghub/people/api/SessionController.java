package com.klx.learninghub.people.api;

import com.klx.learninghub.core.security.CurrentSession;
import com.klx.learninghub.people.service.SessionQueryService;
import com.klx.learninghub.shared.domain.AppRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Sessão e perfil (AT15)")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class SessionController {

    private final SessionQueryService service;
    private final CurrentSession currentSession;

    public record DemoSessionResponse(String email, String fullName, AppRole role) {
    }

    public record MeResponse(Long employeeId, String email, String fullName, AppRole role, String businessUnit,
                             String jobTitle, String managerEmail, java.time.LocalDate referenceDate, int shortCourseMaxHours) {
    }

    @Operation(summary = "Sessões demo disponíveis (público; alimenta o seletor de sessão do frontend)")
    @GetMapping("/session/demo-users")
    public List<DemoSessionResponse> demoUsers() {
        return service.demoSessions();
    }

    @Operation(summary = "Perfil da sessão atual (qualquer role)")
    @GetMapping("/me")
    public MeResponse me() {
        return service.me(currentSession.require());
    }
}
