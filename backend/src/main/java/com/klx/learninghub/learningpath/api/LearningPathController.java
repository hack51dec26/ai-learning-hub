package com.klx.learninghub.learningpath.api;

import com.klx.learninghub.core.security.CurrentSession;
import com.klx.learninghub.core.security.RequireRole;
import com.klx.learninghub.learningpath.service.LearningPathService;
import com.klx.learninghub.shared.domain.AppRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Learning paths (AT17)")
@RestController
@RequestMapping("/api/learning-paths")
@RequiredArgsConstructor
public class LearningPathController {

    private final LearningPathService paths;
    private final CurrentSession currentSession;

    @Operation(summary = "Definições dos percursos (com erros de validação, p. ex. sem módulos obrigatórios)")
    @GetMapping
    public List<LearningPathService.PathDefinition> list() {
        return paths.definitions();
    }

    @Operation(summary = "Os meus percursos e o progresso, com a evidência de cada módulo")
    @GetMapping("/me")
    public List<LearningPathService.Progress> mine() {
        var s = currentSession.require();
        return paths.forEmployee(s, s.employeeId());
    }

    @Operation(summary = "Percursos de um colaborador (TRAINING: qualquer; MANAGER: subordinados diretos)")
    @GetMapping("/employees/{employeeId}")
    public List<LearningPathService.Progress> forEmployee(@PathVariable Long employeeId) {
        return paths.forEmployee(currentSession.require(), employeeId);
    }

    @Operation(summary = "Pessoas atribuídas a um percurso e o seu progresso (TRAINING: todas; MANAGER: a equipa)")
    @RequireRole({AppRole.TRAINING, AppRole.MANAGER})
    @GetMapping("/{pathId}/assignments")
    public List<LearningPathService.Progress> assignments(@PathVariable String pathId) {
        return paths.forPath(currentSession.require(), pathId);
    }

    @Operation(summary = "Atribuir o percurso a colaboradores ativos (TRAINING)")
    @RequireRole(AppRole.TRAINING)
    @PostMapping("/{pathId}/assignments")
    @ResponseStatus(HttpStatus.CREATED)
    public List<LearningPathService.Progress> assign(@PathVariable String pathId, @RequestBody LearningPathService.AssignRequest request) {
        return paths.assign(currentSession.require(), pathId, request);
    }

    @Operation(summary = "Definição de um percurso")
    @GetMapping("/{pathId}")
    public LearningPathService.PathDefinition get(@PathVariable String pathId) {
        return paths.definition(pathId);
    }
}
