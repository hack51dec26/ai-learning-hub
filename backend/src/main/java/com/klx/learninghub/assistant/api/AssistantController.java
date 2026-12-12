package com.klx.learninghub.assistant.api;

import com.klx.learninghub.assistant.service.AssistantService;
import com.klx.learninghub.core.security.CurrentSession;
import com.klx.learninghub.core.security.RequireRole;
import com.klx.learninghub.shared.domain.AppRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Assistente de IA (AT12, AT13)")
@RestController
@RequestMapping("/api/assistant")
@RequiredArgsConstructor
public class AssistantController {

    public record AskRequest(String question) {
    }

    private final AssistantService assistant;
    private final CurrentSession currentSession;

    @Operation(summary = "Pergunta ao assistente. Só responde com dados do escopo do role; fora dele recusa. A resposta oficial é determinística; a explicação do modelo é opcional")
    @RequireRole({AppRole.EMPLOYEE, AppRole.MANAGER, AppRole.TRAINING})
    @PostMapping("/ask")
    public AssistantService.Answer ask(@RequestBody AskRequest body) {
        return assistant.ask(currentSession.require(), body == null ? null : body.question());
    }

    @Operation(summary = "Perceções executivas fundamentadas nos mesmos KPIs e painéis (TRAINING: empresa; MANAGER: equipa)")
    @RequireRole({AppRole.TRAINING, AppRole.MANAGER})
    @GetMapping("/insights")
    public AssistantService.Insights insights() {
        return assistant.insights(currentSession.require());
    }
}
