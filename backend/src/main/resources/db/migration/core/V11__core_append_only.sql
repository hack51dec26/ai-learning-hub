-- FD 2.5 / 2.14: a recalculação e a configuração nunca apagam nem reescrevem eventos de auditoria nem notificações.
-- audit_log: só INSERT. notification: não se apaga (read_at continua atualizável).
CREATE TRIGGER audit_log_append_only
  BEFORE UPDATE OR DELETE ON audit_log
  FOR EACH ROW EXECUTE FUNCTION forbid_modification();

CREATE TRIGGER notification_no_delete
  BEFORE DELETE ON notification
  FOR EACH ROW EXECUTE FUNCTION forbid_modification();
