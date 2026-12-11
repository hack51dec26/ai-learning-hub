package com.klx.learninghub.core.service;

/**
 * Publicado após uma alteração de parâmetro. Os módulos que mantêm resultados derivados (compliance, KPIs) ouvem
 * este evento para recalcular, sem nunca apagar auditoria, aprovações nem notificações (FD 2.5).
 */
public record ConfigChangedEvent(ConfigKey key, Object oldValue, Object newValue) {
}
