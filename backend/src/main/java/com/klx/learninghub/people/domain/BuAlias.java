package com.klx.learninghub.people.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Alias de nome de BU para a BU canónica.
 * <p>Tabela: bu_alias. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "bu_alias")
@Getter
@Setter
@NoArgsConstructor
public class BuAlias {

    @Id
    private String sourceName;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "bu_code", nullable = false)
    private BusinessUnit businessUnit;
}
