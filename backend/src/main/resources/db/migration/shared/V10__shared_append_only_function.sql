-- Função partilhada: bloqueia UPDATE/DELETE em tabelas append-only (usada por core e training).
CREATE FUNCTION forbid_modification() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION '% em % não é permitido (tabela append-only)', TG_OP, TG_TABLE_NAME
    USING ERRCODE = 'restrict_violation';
END
$$;
