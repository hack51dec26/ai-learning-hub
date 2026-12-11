package com.klx.learninghub.people.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Email histórico/alternativo que resolve para o mesmo colaborador.
 * <p>Tabela: employee_email_alias. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "employee_email_alias")
@Getter
@Setter
@NoArgsConstructor
public class EmployeeEmailAlias {

    @Id
    private String email;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    private String origin;
}
