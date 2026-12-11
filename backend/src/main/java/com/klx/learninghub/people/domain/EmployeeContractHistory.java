package com.klx.learninghub.people.domain;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Estado contratual anterior (nunca conta para o headcount atual).
 * <p>Tabela: employee_contract_history. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "employee_contract_history")
@Getter
@Setter
@NoArgsConstructor
public class EmployeeContractHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long contractHistoryId;

    @Column(nullable = false)
    private String personReference;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id")
    private Employee employee;

    private Integer hrSourceRow;

    private String fullName;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    private EmployeeType employeeType;

    private String internalKlxCode;

    private String externalKlxCode;

    private String businessUnit;

    private String email;

    private String emailKlx;

    private LocalDate entryDate;

    private LocalDate internalizationDate;

    private LocalDate leaveDate;

    private String hrRole;

    private String managerEmail;

    private Boolean isActive;

    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String,Object> rawRecord;
}
