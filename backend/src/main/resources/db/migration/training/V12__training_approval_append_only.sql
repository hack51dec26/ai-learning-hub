-- FD 2.5: decisões de aprovação já registadas não se reescrevem nem se apagam.
CREATE TRIGGER training_approval_append_only
  BEFORE UPDATE OR DELETE ON training_approval
  FOR EACH ROW EXECUTE FUNCTION forbid_modification();
