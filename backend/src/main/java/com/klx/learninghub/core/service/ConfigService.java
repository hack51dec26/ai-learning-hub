package com.klx.learninghub.core.service;

import com.klx.learninghub.core.domain.AppConfig;
import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.repository.AppConfigRepository;
import com.klx.learninghub.core.security.CurrentSession;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Parâmetros editáveis persistidos (AT05). Leitura sempre do banco: a tabela é minúscula e assim uma alteração
 * (ou o rollback de um teste) é imediatamente visível, sem cache a invalidar.
 * Toda a data de negócio dos cálculos vem de {@link #referenceDate()}, nunca do relógio do sistema.
 */
@Service
@RequiredArgsConstructor
public class ConfigService {

    private final AppConfigRepository repository;
    private final AuditService audit;
    private final CurrentSession currentSession;
    private final JsonMapper mapper;
    private final ApplicationEventPublisher events;

    @Transactional(readOnly = true)
    public List<AppConfig> findAll() {
        return repository.findAll().stream().sorted((a, b) -> a.getKey().compareTo(b.getKey())).toList();
    }

    @Transactional(readOnly = true)
    public AppConfig find(String key) {
        return repository.findById(key).orElseThrow(() -> new ApiException.NotFound("Parâmetro inexistente: " + key));
    }

    // ── leituras tipadas (uso interno dos outros serviços) ──
    public LocalDate referenceDate() {
        return getDate(ConfigKey.REFERENCE_DATE);
    }

    @Transactional(readOnly = true)
    public LocalDate getDate(ConfigKey key) {
        return LocalDate.parse(value(key).asString());
    }

    @Transactional(readOnly = true)
    public int getInt(ConfigKey key) {
        return value(key).intValue();
    }

    @Transactional(readOnly = true)
    public boolean getBool(ConfigKey key) {
        return value(key).booleanValue();
    }

    @Transactional(readOnly = true)
    public String getString(ConfigKey key) {
        return value(key).asString();
    }

    /** O valor atual difere do valor por defeito (baseline)? */
    @Transactional(readOnly = true)
    public boolean isModified(ConfigKey key) {
        AppConfig c = find(key.key());
        return !c.getValue().equals(c.getDefaultValue());
    }

    private JsonNode value(ConfigKey key) {
        return find(key.key()).getValue();
    }

    // ── alterações (só Training; auditadas) ──
    @Transactional
    public AppConfig update(String key, JsonNode newValue) {
        ConfigKey ck = knownKey(key);
        ck.validate(newValue);
        AppConfig config = find(key);
        return change(ck, config, newValue, "CONFIG_UPDATED");
    }

    /** Restaura o valor por defeito (baseline) sem tocar em auditoria anterior. */
    @Transactional
    public AppConfig reset(String key) {
        ConfigKey ck = knownKey(key);
        AppConfig config = find(key);
        return change(ck, config, config.getDefaultValue(), "CONFIG_RESET");
    }

    private AppConfig change(ConfigKey ck, AppConfig config, JsonNode newValue, String action) {
        if (config.getValue().equals(newValue)) {
            return config;   // sem alteração: nada a gravar nem a auditar
        }
        Object oldPlain = plain(config.getValue());
        Object newPlain = plain(newValue);
        config.setValue(newValue);
        config.setUpdatedBy(currentSession.require().employeeId());
        AppConfig saved = repository.save(config);
        audit.record(action, "app_config", ck.key(), Map.of("value", oldPlain), Map.of("value", newPlain),
                Map.of("description", String.valueOf(config.getDescription())));
        events.publishEvent(new ConfigChangedEvent(ck, oldPlain, newPlain));
        return saved;
    }

    private static ConfigKey knownKey(String key) {
        return ConfigKey.of(key).orElseThrow(() -> new ApiException.NotFound("Parâmetro inexistente: " + key));
    }

    private Object plain(JsonNode node) {
        return mapper.convertValue(node, Object.class);
    }
}
