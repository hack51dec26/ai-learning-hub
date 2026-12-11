package com.klx.learninghub.core.domain;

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
 * Diagnóstico de importação ou de execução IFCAM, com proveniência de linha.
 * <p>Tabela: import_diagnostic. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "import_diagnostic")
@Getter
@Setter
@NoArgsConstructor
public class ImportDiagnostic {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long diagnosticId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false)
    private DiagnosticSeverity severity;

    @Column(nullable = false)
    private String code;

    @Column(nullable = false)
    private String message;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "import_batch_id")
    private ImportBatch importBatch;

    private Integer sourceRow;

    private Long ifcamSyncRunId;

    private String externalId;

    private Long employeeId;

    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String,Object> rawRecord;

    @Column(nullable = false)
    private boolean resolved = false;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;
}
