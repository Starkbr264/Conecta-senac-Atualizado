-- ============================================================================
-- Tabela de auditoria/historico de movimentacao de chaves (public.historico_chaves)
-- ============================================================================
-- Contexto:
--   - Registra retiradas, devolucoes e alteracoes de status das chaves.
--   - Compativel com Supabase (PostgreSQL gerenciado) e PostgreSQL local
--     (Docker Compose `conectasenac`).
--   - O campo `id` e BIGINT PRIMARY KEY (sem IDENTITY/SEQUENCE), alinhado ao
--     padrao JPA do Conecta-Senac (`@Id private Long id` atribuido manualmente
--     pelo backend via max(id) + 1), evitando conflito com Hibernate ddl-auto=update.
--
-- Seguranca (padrao `backend/demo/sql/rls-public.sql`):
--   - Habilita RLS sem politicas (default deny para roles nao-owner).
--   - Revoga todos os privilegios dos roles `anon` e `authenticated` quando
--     existirem (ambiente Supabase), mantendo o acesso integral da role owner
--     `postgres` usada pelo backend Spring Boot via JDBC.
--
-- Como executar:
--   - SQL Editor do Supabase: cole o arquivo inteiro e execute.
--   - Postgres local (Docker):
--       docker exec -i conectasenac-db psql -U postgres -d conectasenac -v ON_ERROR_STOP=1 < backend/demo/sql/historico-chaves.sql
--
-- Script 100% idempotente: pode ser executado multiplas vezes com seguranca.
-- ============================================================================

CREATE TABLE IF NOT EXISTS public.historico_chaves (
    id                 BIGINT PRIMARY KEY,
    chave_id           BIGINT       NOT NULL REFERENCES public.chaves(id)   ON DELETE CASCADE,
    sala_id            BIGINT       NULL     REFERENCES public.salas(id)    ON DELETE SET NULL,
    unidade_id         BIGINT       NULL     REFERENCES public.unidades(id) ON DELETE SET NULL,
    acao               VARCHAR(30)  NOT NULL,
    status_anterior    VARCHAR(30)  NOT NULL,
    status_novo        VARCHAR(30)  NOT NULL,
    instrutor_id       BIGINT       NULL     REFERENCES public.usuarios(id) ON DELETE SET NULL,
    instrutor_nome     VARCHAR(150) NULL,
    operador_recepcao  VARCHAR(150) NULL,
    observacao         TEXT         NULL,
    data_hora          TIMESTAMPTZ  NOT NULL DEFAULT timezone('utc', now())
);

-- Indices obrigatorios para consultas cronologicas, por unidade e por chave
CREATE INDEX IF NOT EXISTS idx_historico_chaves_data_hora
    ON public.historico_chaves (data_hora DESC);

CREATE INDEX IF NOT EXISTS idx_historico_chaves_unidade_id
    ON public.historico_chaves (unidade_id);

CREATE INDEX IF NOT EXISTS idx_historico_chaves_chave_id
    ON public.historico_chaves (chave_id);

-- RLS (default deny) + revogacao defensiva de anon e authenticated (Supabase)
ALTER TABLE public.historico_chaves ENABLE ROW LEVEL SECURITY;

DO $do$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'anon') THEN
        REVOKE ALL ON public.historico_chaves FROM anon;
    END IF;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'authenticated') THEN
        REVOKE ALL ON public.historico_chaves FROM authenticated;
    END IF;
END
$do$;

-- Conferencia rapida da estrutura, RLS e indices
SELECT c.relname AS tabela,
       c.relrowsecurity AS rls_habilitado,
       (SELECT count(*) FROM pg_policies p
         WHERE p.schemaname = 'public' AND p.tablename = c.relname) AS politicas
FROM pg_class c
JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE n.nspname = 'public' AND c.relname = 'historico_chaves';

SELECT indexname, indexdef
FROM pg_indexes
WHERE schemaname = 'public' AND tablename = 'historico_chaves'
ORDER BY indexname;
