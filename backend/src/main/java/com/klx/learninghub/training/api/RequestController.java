package com.klx.learninghub.training.api;

import com.klx.learninghub.core.security.CurrentSession;
import com.klx.learninghub.core.security.RequireRole;
import com.klx.learninghub.shared.domain.AppRole;
import com.klx.learninghub.training.domain.ApprovalRole;
import com.klx.learninghub.training.domain.RequestState;
import com.klx.learninghub.training.service.RequestService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Pedidos e aprovações (AT09)")
@RestController
@RequiredArgsConstructor
public class RequestController {

    private final RequestService requests;
    private final CurrentSession currentSession;

    @Operation(summary = "Submeter um pedido de curso ou certificação (o custo de um curso vem do catálogo)")
    @PostMapping("/api/requests")
    @ResponseStatus(HttpStatus.CREATED)
    public RequestService.RequestView submit(@RequestBody RequestService.SubmitRequest request) {
        return requests.submit(currentSession.require(), request);
    }

    @Operation(summary = "Pedidos visíveis à sessão (próprios; MANAGER: da equipa; TRAINING: todos; FINANCE: os pagos)")
    @GetMapping("/api/requests")
    public RequestService.Page search(@RequestParam(required = false) RequestState state, @RequestParam(required = false) Long employeeId,
                                      @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return requests.search(currentSession.require(), state, employeeId, page, size);
    }

    @Operation(summary = "Fila de aprovação: pedidos em que é a minha vez de decidir")
    @GetMapping("/api/requests/pending-for-me")
    public List<RequestService.RequestView> pending() {
        return requests.pendingForMe(currentSession.require());
    }

    @Operation(summary = "Um pedido, com etapas, decisões e estado derivado")
    @GetMapping("/api/requests/{requestId}")
    public RequestService.RequestView get(@PathVariable String requestId) {
        return requests.get(currentSession.require(), requestId);
    }

    @Operation(summary = "Aprovar ou rejeitar na etapa atual (Manager → Training → Finance se pago)")
    @RequireRole({AppRole.MANAGER, AppRole.TRAINING, AppRole.FINANCE})
    @PostMapping("/api/requests/{requestId}/decisions")
    public RequestService.RequestView decide(@PathVariable String requestId, @RequestBody RequestService.DecisionRequest request) {
        return requests.decide(currentSession.require(), requestId, request);
    }

    @Operation(summary = "Aprovadores configurados de Training e Finance")
    @RequireRole(AppRole.TRAINING)
    @GetMapping("/api/approvers")
    public List<RequestService.Approver> approvers() {
        return requests.approvers();
    }

    public record ApproversRequest(List<Long> employeeIds) {
    }

    @Operation(summary = "Definir os aprovadores de uma etapa (só TRAINING; Manager é sempre o gestor direto)")
    @RequireRole(AppRole.TRAINING)
    @PutMapping("/api/approvers/{role}")
    public List<RequestService.Approver> configure(@PathVariable ApprovalRole role, @RequestBody ApproversRequest request) {
        return requests.configureApprovers(currentSession.require(), role, request.employeeIds());
    }
}
