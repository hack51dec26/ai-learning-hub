package com.klx.learninghub.people.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Movimento de RH aplicado uma única vez por movementId (idempotência).
 * <p>Tabela: employee_movement. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "employee_movement")
@Getter
@Setter
@NoArgsConstructor
public class EmployeeMovement {

    @Id
    private String movementId;

    @Column(nullable = false)
    private String scenario;

    @Column(nullable = false)
    private LocalDate effectiveDate;

    private String employeeEmailBefore;

    private String employeeExternalIdBefore;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String,Object> beforeJson = new HashMap<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String,Object> afterJson = new HashMap<>();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id")
    private Employee employee;

    private Instant appliedAt;

    private String provenance;
}
