package com.klx.learninghub.ifcam.domain;

import jakarta.persistence.*;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Uma das 28 colunas fixas do diretório IFCAM.
 * <p>Tabela: ifcam_output_column. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "ifcam_output_column")
@Getter
@Setter
@NoArgsConstructor
public class IfcamOutputColumn {

    @Id
    private Short position;

    // Nome explícito: IfcamHeaderRename referencia esta coluna (não a PK) via referencedColumnName.
    @Column(name = "column_name", nullable = false, unique = true)
    private String columnName;

    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String,Object> spec;
}
