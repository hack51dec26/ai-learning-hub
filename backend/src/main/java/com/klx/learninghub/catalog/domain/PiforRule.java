package com.klx.learninghub.catalog.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Regra de aplicabilidade PIFOR, avaliada por prioridade ascendente (primeira que casar ganha).
 * <p>Tabela: pifor_rule. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "pifor_rule")
@Getter
@Setter
@NoArgsConstructor
public class PiforRule {

    @Id
    private Integer priority;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false)
    private IfcamCategory category;

    @Column(nullable = false)
    private String primaryBu;

    @Column(nullable = false)
    private String roleRegex;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "target_group", nullable = false)
    private PiforTargetGroup targetGroup;
}
