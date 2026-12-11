package com.klx.learninghub.activity.domain;

import com.klx.learninghub.shared.domain.Provider;
import jakarta.persistence.*;
import java.time.LocalDate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Estado de acesso explícito. Ausência de registo = Unknown (não é uma linha).
 * <p>Tabela: platform_access. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "platform_access")
@Getter
@Setter
@NoArgsConstructor
public class PlatformAccess {

    @Id
    private String accessId;

    @Column(nullable = false)
    private Long employeeId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false)
    private Provider provider;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false)
    private AccessState state;

    private LocalDate renewalDate;

    private String provenance;
}
