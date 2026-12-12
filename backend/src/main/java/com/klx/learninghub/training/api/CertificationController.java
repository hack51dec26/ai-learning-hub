package com.klx.learninghub.training.api;

import com.klx.learninghub.core.security.CurrentSession;
import com.klx.learninghub.core.security.RequireRole;
import com.klx.learninghub.shared.domain.AppRole;
import com.klx.learninghub.training.domain.ValidationState;
import com.klx.learninghub.training.service.CertificationService;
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

@Tag(name = "Certificações (AT08)")
@RestController
@RequestMapping("/api/certifications")
@RequiredArgsConstructor
public class CertificationController {

    private final CertificationService certifications;
    private final CurrentSession currentSession;

    @Operation(summary = "Registar uma certificação (evidência obrigatória; renovação via replacesCertificationId; paga gera pedido de aprovação)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CertificationService.View register(@RequestBody CertificationService.RegisterRequest request) {
        return certifications.register(currentSession.require(), request);
    }

    @Operation(summary = "As minhas certificações, com o estado de conformidade das que estão em vigor")
    @GetMapping("/me")
    public List<CertificationService.View> mine() {
        var s = currentSession.require();
        return certifications.forEmployee(s, s.employeeId());
    }

    @Operation(summary = "Certificações de um colaborador (TRAINING: qualquer; MANAGER: subordinados diretos)")
    @GetMapping("/employees/{employeeId}")
    public List<CertificationService.View> forEmployee(@PathVariable Long employeeId) {
        return certifications.forEmployee(currentSession.require(), employeeId);
    }

    @Operation(summary = "Pesquisa por estado de validação (TRAINING): fila de validação")
    @RequireRole(AppRole.TRAINING)
    @GetMapping
    public List<CertificationService.View> search(@RequestParam(required = false) ValidationState state, @RequestParam(defaultValue = "100") int limit) {
        return certifications.search(state, limit);
    }

    @Operation(summary = "Uma certificação")
    @GetMapping("/{certificationId}")
    public CertificationService.View get(@PathVariable String certificationId) {
        return certifications.get(currentSession.require(), certificationId);
    }

    @Operation(summary = "Validar ou rejeitar (só TRAINING). Só as validadas e relevantes criam obrigação; uma renovação validada substitui a anterior")
    @RequireRole(AppRole.TRAINING)
    @PostMapping("/{certificationId}/validation")
    public CertificationService.View validate(@PathVariable String certificationId, @RequestBody CertificationService.ValidationRequest request) {
        return certifications.validate(currentSession.require(), certificationId, request);
    }
}
