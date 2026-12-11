package com.klx.learninghub.ifcam.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Execução de sincronização do diretório IFCAM.
 * <p>Tabela: ifcam_sync_run. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "ifcam_sync_run")
@Getter
@Setter
@NoArgsConstructor
public class IfcamSyncRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long runId;

    @Column(nullable = false)
    private LocalDate referenceDate;

    private Long runBy;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant startedAt;

    private Instant finishedAt;

    private String outputCsvPath;

    private String changeReportPath;

    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String,Object> summary;
}
