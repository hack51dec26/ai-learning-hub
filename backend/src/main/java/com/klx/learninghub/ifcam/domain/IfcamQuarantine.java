package com.klx.learninghub.ifcam.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Map;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Registo novo retido (ex.: BU desconhecida); não entra no export.
 * <p>Tabela: ifcam_quarantine. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "ifcam_quarantine")
@Getter
@Setter
@NoArgsConstructor
public class IfcamQuarantine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long quarantineId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "run_id", nullable = false)
    private IfcamSyncRun run;

    private String externalId;

    private Long employeeId;

    @Column(nullable = false)
    private String reason;

    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String,Object> fields;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;
}
