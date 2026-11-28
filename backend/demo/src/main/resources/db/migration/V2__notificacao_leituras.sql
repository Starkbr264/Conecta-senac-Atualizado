-- Leitura individual por usuario. A coluna legada notificacoes.lida permanece
-- intacta; nao ha backfill porque cada cliente registra suas proprias leituras.
-- ON DELETE CASCADE e a exclusao controlada: apagar notificacao ou usuario
-- remove apenas as leituras correspondentes.
CREATE TABLE IF NOT EXISTS notificacao_leituras (
    notificacao_id BIGINT NOT NULL,
    usuario_id BIGINT NOT NULL,
    lida_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_notificacao_leituras PRIMARY KEY (notificacao_id, usuario_id),
    CONSTRAINT fk_notificacao_leituras_notificacao
        FOREIGN KEY (notificacao_id) REFERENCES notificacoes (id)
        ON DELETE CASCADE,
    CONSTRAINT fk_notificacao_leituras_usuario
        FOREIGN KEY (usuario_id) REFERENCES usuarios (id)
        ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS ix_notificacao_leituras_usuario_id
    ON notificacao_leituras (usuario_id);

-- A restricao unica (chave primaria) e a protecao definitiva contra corrida;
-- o INSERT usa ON CONFLICT DO NOTHING sobre ela.
