package com.klx.learninghub.people.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Business Unit suportada e respetiva estrutura IFCAM; guarda o fallback PRM do manager.
 * <p>Tabela: business_unit. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "business_unit")
@Getter
@Setter
@NoArgsConstructor
public class BusinessUnit {

    @Id
    private String buCode;

    @Column(nullable = false)
    private String ifcamStructure;

    private String prmFallbackExternalId;

    private String prmFallbackEmail;
}
