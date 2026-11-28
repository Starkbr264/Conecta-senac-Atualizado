package conecta.demo.dto;

import java.time.Instant;

/**
 * Projeção de {@link conecta.demo.model.Notificacao} para respostas HTTP.
 *
 * <p>O campo {@code lida} é calculado para o usuário autenticado a partir da
 * tabela {@code notificacao_leituras}; o campo legado {@code notificacoes.lida}
 * deixa de ser a fonte de verdade. {@code podeMarcarComoLida} é apenas uma
 * dica para a UI: o backend continua sendo a autoridade.
 */
public record NotificacaoResponse(
        Long id,
        String tipo,
        String titulo,
        String msg,
        String paraPerfil,
        Long paraId,
        Long unidadeId,
        boolean lida,
        Instant criadaEm,
        boolean podeMarcarComoLida
) {}
