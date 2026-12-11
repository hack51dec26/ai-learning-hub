package com.klx.learninghub.people.domain;

import jakarta.persistence.*;
import java.io.Serializable;

import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;


/** Chave composta de employee_secondary_bu. */
@Embeddable
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class EmployeeSecondaryBuId implements Serializable {

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "bu_name", nullable = false)
    private String buName;
}
