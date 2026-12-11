package com.klx.learninghub.people.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Pessoa do registo de RH (um registo por pessoa). Identidade de negócio = primaryEmail (Email K Lx).
 * <p>Tabela: employee. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "employee")
@Getter
@Setter
@NoArgsConstructor
public class Employee {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long employeeId;

    @Column(nullable = false)
    private String primaryEmail;

    @Column(nullable = false)
    private String fullName;

    private String shortName;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    private EmployeeType employeeType;

    private String internalKlxCode;

    private String externalKlxCode;

    private String organization;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "primary_bu")
    private BusinessUnit primaryBu;

    private String primaryBuRaw;

    private String team;

    private String email;

    private String emailKlx;

    private String clientEmail;

    private String profile;

    private String seniority;

    private LocalDate entryDate;

    private LocalDate internalizationDate;

    private LocalDate leaveDate;

    private String hrRole;

    private String jobTitle;

    private String managerNameRaw;

    private String managerEmailRaw;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "manager_id")
    private Employee manager;

    private String gender;

    private LocalDate dateOfBirth;

    private String nationality;

    @Column(nullable = false)
    private boolean isActiveFlag = true;

    private Boolean isInvited;

    private String ifcamExternalId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String,Object> hrExtra = new HashMap<>();

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(updatable = true)
    private Instant updatedAt;
}
