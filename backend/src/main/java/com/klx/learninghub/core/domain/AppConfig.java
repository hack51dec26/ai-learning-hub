package com.klx.learninghub.core.domain;

import jakarta.persistence.*;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;
import tools.jackson.databind.JsonNode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Parâmetro editável (data de referência, janelas de risco, ...) com valor por defeito restaurável.
 * <p>Tabela: app_config. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "app_config")
@Getter
@Setter
@NoArgsConstructor
public class AppConfig {

    @Id
    private String key;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private JsonNode value;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private JsonNode defaultValue;

    private String description;

    private Long updatedBy;

    @UpdateTimestamp
    @Column(updatable = true)
    private Instant updatedAt;
}
