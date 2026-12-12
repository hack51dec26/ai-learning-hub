package com.klx.learninghub.core.api;

import com.klx.learninghub.core.domain.AppConfig;
import com.klx.learninghub.core.security.RequireRole;
import com.klx.learninghub.core.service.ConfigService;
import com.klx.learninghub.shared.domain.AppRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@Tag(name = "Parâmetros (AT05)")
@RestController
@RequestMapping("/api/config")
@RequireRole(AppRole.TRAINING)
@RequiredArgsConstructor
public class ConfigController {

    private final ConfigService service;

    public record ConfigResponse(String key, JsonNode value, JsonNode defaultValue, boolean modified,
                                 String description, Long updatedBy, Instant updatedAt) {
        static ConfigResponse from(AppConfig c) {
            return new ConfigResponse(c.getKey(), c.getValue(), c.getDefaultValue(),
                    !c.getValue().equals(c.getDefaultValue()), c.getDescription(), c.getUpdatedBy(), c.getUpdatedAt());
        }
    }

    public record ConfigUpdateRequest(@NotNull JsonNode value) {
    }

    @Operation(summary = "Lista todos os parâmetros com valor atual e por defeito")
    @GetMapping
    public List<ConfigResponse> list() {
        return service.findAll().stream().map(ConfigResponse::from).toList();
    }

    @GetMapping("/{key}")
    public ConfigResponse get(@PathVariable String key) {
        return ConfigResponse.from(service.find(key));
    }

    @Operation(summary = "Altera um parâmetro (validado pelo tipo e auditado)")
    @PutMapping("/{key}")
    public ConfigResponse update(@PathVariable String key, @Valid @RequestBody ConfigUpdateRequest request) {
        return ConfigResponse.from(service.update(key, request.value()));
    }

    @Operation(summary = "Restaura o valor por defeito (baseline)")
    @PostMapping("/{key}/reset")
    public ConfigResponse reset(@PathVariable String key) {
        return ConfigResponse.from(service.reset(key));
    }
}
