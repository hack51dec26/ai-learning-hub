package com.klx.learninghub.core.api;

import com.klx.learninghub.core.domain.NotificationType;
import com.klx.learninghub.core.security.CurrentSession;
import com.klx.learninghub.core.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Notificações (AT06)")
@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notifications;
    private final CurrentSession currentSession;

    @Operation(summary = "As minhas notificações (só as do meu utilizador e do role da sessão)")
    @GetMapping
    public NotificationService.Page mine(@RequestParam(defaultValue = "false") boolean unreadOnly,
                                         @RequestParam(required = false) NotificationType type,
                                         @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return notifications.mine(currentSession.require(), unreadOnly, type, page, size);
    }

    @Operation(summary = "Quantas notificações por ler")
    @GetMapping("/unread-count")
    public Map<String, Long> unread() {
        return Map.of("unread", notifications.unread(currentSession.require()));
    }

    @Operation(summary = "Marcar como lida (só a própria)")
    @PostMapping("/{id}/read")
    public NotificationService.View read(@PathVariable Long id) {
        return notifications.markRead(currentSession.require(), id);
    }
}
