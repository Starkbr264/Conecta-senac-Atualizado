package conecta.demo.repository;

import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Insere leituras com a primitive atomica do banco alvo.
 *
 * <p>PostgreSQL usa ON CONFLICT, enquanto H2 confia na restricao unica e
 * converte duplicata em 0 somente para os testes locais. Ambos retornam 1 na
 * primeira insercao e 0 quando a chave ja existe.
 */
@Repository
class NotificacaoLeituraRepositoryImpl implements NotificacaoLeituraRepositoryCustom {

    private final JdbcTemplate jdbc;

    NotificacaoLeituraRepositoryImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public int inserirSeAusente(Long notificacaoId, Long usuarioId) {
        String banco = jdbc.execute((ConnectionCallback<String>) connection ->
                connection.getMetaData().getDatabaseProductName());
        if (banco != null && banco.toLowerCase(java.util.Locale.ROOT).contains("h2")) {
            // Evita depender da excecao de violacao de chave (que pode marcar a
            // transacao Spring como rollback-only). A verificacao previa cobre o
            // caso comum; o catch e apenas fallback para corrida real.
            Integer existente = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM notificacao_leituras WHERE notificacao_id = ? AND usuario_id = ?",
                    Integer.class, notificacaoId, usuarioId);
            if (existente != null && existente > 0) return 0;
            try {
                return jdbc.update("""
                        INSERT INTO notificacao_leituras (notificacao_id, usuario_id, lida_em)
                        VALUES (?, ?, CURRENT_TIMESTAMP)
                        """, notificacaoId, usuarioId);
            } catch (org.springframework.dao.DuplicateKeyException duplicada) {
                return 0;
            }
        }
        return jdbc.update("""
                INSERT INTO notificacao_leituras (notificacao_id, usuario_id, lida_em)
                VALUES (?, ?, CURRENT_TIMESTAMP)
                ON CONFLICT (notificacao_id, usuario_id) DO NOTHING
                """, notificacaoId, usuarioId);
    }
}
