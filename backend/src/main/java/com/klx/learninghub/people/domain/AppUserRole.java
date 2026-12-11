package com.klx.learninghub.people.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Role de aplicação de um colaborador. Cada sessão usa exatamente um role (nunca se combinam).
 * <p>Tabela: app_user_role. Chave composta em {@link AppUserRoleId}.
 */
@Entity
@Table(name = "app_user_role")
@Getter
@Setter
@NoArgsConstructor
public class AppUserRole {

    @EmbeddedId
    private AppUserRoleId id;
}
