package com.klx.learninghub.people.api;

import com.klx.learninghub.core.security.RequireRole;
import com.klx.learninghub.people.service.MovementService;
import com.klx.learninghub.shared.domain.AppRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Movimentos de RH (Fase 2)")
@RestController
@RequestMapping("/api/people/movements")
@RequireRole(AppRole.TRAINING)
@RequiredArgsConstructor
public class MovementController {

    private final MovementService service;

    @Operation(summary = "Movimentos e o seu estado: APPLIED, PENDING ou NOT_YET_EFFECTIVE (posterior à data de referência)")
    @GetMapping
    public List<MovementService.MovementView> list() {
        return service.list();
    }

    @Operation(summary = "Aplica todos os movimentos elegíveis, uma só vez por MovementID (idempotente)")
    @PostMapping("/apply")
    public List<MovementService.Result> applyAll() {
        return service.applyAll();
    }

    @Operation(summary = "Aplica um movimento (idempotente)")
    @PostMapping("/{movementId}/apply")
    public MovementService.Result apply(@PathVariable String movementId) {
        return service.apply(movementId);
    }
}
