package com.klx.learninghub.core.security;

import com.klx.learninghub.shared.domain.AppRole;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Restringe um controller ou handler aos roles indicados. Sem anotação: qualquer sessão válida. */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
public @interface RequireRole {
    AppRole[] value();
}
