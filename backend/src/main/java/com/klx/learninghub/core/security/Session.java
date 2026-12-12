package com.klx.learninghub.core.security;

import com.klx.learninghub.shared.domain.AppRole;

/** Sessão demo: uma pessoa com exatamente UM role (os roles nunca se combinam, FD 2.15). */
public record Session(Long employeeId, String email, String fullName, AppRole role) {
}
