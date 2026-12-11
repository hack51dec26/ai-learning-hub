package com.klx.learninghub.people.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * BU secundária de um colaborador (sem FK: pode ser BU não suportada).
 * <p>Tabela: employee_secondary_bu. Chave composta em {@link EmployeeSecondaryBuId}.
 */
@Entity
@Table(name = "employee_secondary_bu")
@Getter
@Setter
@NoArgsConstructor
public class EmployeeSecondaryBu {

    @EmbeddedId
    private EmployeeSecondaryBuId id;
}
