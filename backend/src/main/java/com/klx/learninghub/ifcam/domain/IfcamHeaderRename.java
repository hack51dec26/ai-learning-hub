package com.klx.learninghub.ifcam.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Renomeação de cabeçalho do diretório anterior para o canónico.
 * <p>Tabela: ifcam_header_rename. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "ifcam_header_rename")
@Getter
@Setter
@NoArgsConstructor
public class IfcamHeaderRename {

    @Id
    private String previousHeader;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "canonical_header", referencedColumnName = "column_name", nullable = false)
    private IfcamOutputColumn canonicalColumn;
}
