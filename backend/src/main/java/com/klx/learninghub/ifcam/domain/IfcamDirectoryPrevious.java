package com.klx.learninghub.ifcam.domain;

import jakarta.persistence.*;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Linha do diretório IFCAM anterior (baseline fixa de comparação).
 * <p>Tabela: ifcam_directory_previous. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "ifcam_directory_previous")
@Getter
@Setter
@NoArgsConstructor
public class IfcamDirectoryPrevious {

    @Id
    private String externalId;

    @Column(nullable = false)
    private Integer rowOrder;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String,Object> fields;

    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String,Object> rawRecord;
}
