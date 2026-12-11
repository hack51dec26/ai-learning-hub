package com.klx.learninghub.training.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Último estado de compliance conhecido por obrigação, para detetar transições sem notificar duas vezes. PK = obligation_id.
 * <p>Tabela: obligation_status_state. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "obligation_status_state")
@Getter
@Setter
@NoArgsConstructor
public class ObligationStatusState {

    @Id
    private Long obligationId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false)
    private ComplianceStatus complianceStatus;

    @Column(nullable = false)
    private LocalDate evaluatedOn;

    @Column(nullable = false)
    private LocalDate statusSince;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    private ComplianceStatus lastNotifiedStatus;

    @UpdateTimestamp
    @Column(updatable = true)
    private Instant updatedAt;
}
