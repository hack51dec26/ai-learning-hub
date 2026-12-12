package com.klx.learninghub.training.api;

import com.klx.learninghub.core.security.CurrentSession;
import com.klx.learninghub.core.security.RequireRole;
import com.klx.learninghub.shared.domain.AppRole;
import com.klx.learninghub.training.domain.AssignmentType;
import com.klx.learninghub.training.service.AssignmentService;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Atribuições (AT01)")
@RestController
@RequestMapping("/api/assignments")
@RequiredArgsConstructor
public class AssignmentController {

    private final AssignmentService assignments;
    private final CurrentSession currentSession;
    private final com.klx.learninghub.training.service.ReminderService reminders;

    @Operation(summary = "Atribuir (obrigatória com data-alvo, ou recomendação) a pessoas/BU/cargo (TRAINING) ou a subordinados diretos (MANAGER)")
    @RequireRole({AppRole.TRAINING, AppRole.MANAGER})
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AssignmentService.AssignResult assign(@RequestBody AssignmentService.AssignRequest request) {
        return assignments.assign(currentSession.require(), request);
    }

    @Operation(summary = "Aceitar uma recomendação minha")
    @PostMapping("/{assignmentId}/accept")
    public AssignmentService.Line accept(@PathVariable String assignmentId) {
        return assignments.accept(currentSession.require(), assignmentId);
    }

    @Operation(summary = "Aceitar todas as minhas recomendações pendentes")
    @PostMapping("/accept-all")
    public AssignmentService.AcceptResult acceptAll() {
        return assignments.acceptAll(currentSession.require());
    }

    @Operation(summary = "Inscrição voluntária num curso ativo e gratuito (sem aprovação)")
    @PostMapping("/voluntary")
    @ResponseStatus(HttpStatus.CREATED)
    public AssignmentService.Line voluntary(@RequestBody VoluntaryRequest request) {
        return assignments.enrolVoluntarily(currentSession.require(), request.courseId());
    }

    public record VoluntaryRequest(String courseId) {
    }

    @Operation(summary = "As minhas atribuições, recomendações e inscrições (histórico completo)")
    @GetMapping("/me")
    public List<AssignmentService.Line> mine(@RequestParam(required = false) AssignmentType type) {
        var s = currentSession.require();
        return assignments.forEmployee(s, s.employeeId(), type);
    }

    @Operation(summary = "Atribuições de um colaborador (TRAINING: qualquer; MANAGER: subordinados diretos)")
    @GetMapping("/employees/{employeeId}")
    public List<AssignmentService.Line> forEmployee(@PathVariable Long employeeId, @RequestParam(required = false) AssignmentType type) {
        return assignments.forEmployee(currentSession.require(), employeeId, type);
    }

    @Operation(summary = "Pesquisa de atribuições (TRAINING)")
    @RequireRole(AppRole.TRAINING)
    @GetMapping
    public AssignmentService.Page search(@RequestParam(required = false) Long employeeId, @RequestParam(required = false) String courseId,
                                         @RequestParam(required = false) AssignmentType type, @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "50") int size) {
        return assignments.search(employeeId, courseId, type, page, size);
    }

    @Operation(summary = "Uma atribuição (a própria, ou de um subordinado direto / TRAINING)")
    @GetMapping("/{assignmentId}")
    public AssignmentService.Line get(@PathVariable String assignmentId) {
        return assignments.get(currentSession.require(), assignmentId);
    }

    @Operation(summary = "Lembrete do manager a um subordinado direto (visível ao destinatário e auditado)")
    @RequireRole(AppRole.MANAGER)
    @PostMapping("/reminders")
    public com.klx.learninghub.training.service.ReminderService.Result remind(@RequestBody com.klx.learninghub.training.service.ReminderService.Request request) {
        return reminders.remind(currentSession.require(), request);
    }
}
