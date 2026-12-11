package com.klx.learninghub.ifcam.domain;

import jakarta.persistence.*;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Linha do diretório IFCAM gerado numa execução (ordem preservada em rowOrder).
 * <p>Tabela: ifcam_directory_export. Chave composta em {@link IfcamDirectoryExportId}.
 */
@Entity
@Table(name = "ifcam_directory_export")
@Getter
@Setter
@NoArgsConstructor
public class IfcamDirectoryExport {

    @EmbeddedId
    private IfcamDirectoryExportId id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @MapsId("runId")
    @JoinColumn(name = "run_id")
    private IfcamSyncRun run;

    @Column(nullable = false)
    private Integer rowOrder;

    private Long employeeId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Object> fields;
}
