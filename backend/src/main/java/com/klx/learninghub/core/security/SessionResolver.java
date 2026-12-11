package com.klx.learninghub.core.security;

import com.klx.learninghub.shared.domain.AppRole;

/**
 * Porta implementada pelo módulo people: valida que a pessoa existe e detém o role pedido.
 * O core não conhece o módulo people (a dependência aponta de people para core).
 *
 * @throws com.klx.learninghub.core.error.ApiException.Unauthorized se a pessoa não existir
 * @throws com.klx.learninghub.core.error.ApiException.Forbidden    se a pessoa não detiver o role
 */
public interface SessionResolver {
    Session resolve(String email, AppRole role);
}
