package com.klx.learninghub.catalog.domain;

import jakarta.persistence.*;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Grupo-alvo PIFOR e respetiva lista de códigos obrigatórios.
 * <p>Tabela: pifor_target_group. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "pifor_target_group")
@Getter
@Setter
@NoArgsConstructor
public class PiforTargetGroup {

    @Id
    private String targetGroup;

    @Column(nullable = false)
    private String intOrExt;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false, columnDefinition = "text[]")
    private List<String> piforCodes;
}
