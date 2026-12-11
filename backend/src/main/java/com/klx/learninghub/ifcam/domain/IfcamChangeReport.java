package com.klx.learninghub.ifcam.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Linha do Change Report (Added/Removed/Modified por campo).
 * <p>Tabela: ifcam_change_report. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "ifcam_change_report")
@Getter
@Setter
@NoArgsConstructor
public class IfcamChangeReport {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long changeId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "run_id", nullable = false)
    private IfcamSyncRun run;

    @Column(nullable = false)
    private String externalId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false)
    private ChangeAction action;

    @Column(nullable = false)
    private String field;

    private String beforeValue;

    private String afterValue;

    private String movementId;
}
