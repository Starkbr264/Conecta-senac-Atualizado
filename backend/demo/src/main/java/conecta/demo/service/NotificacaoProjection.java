package conecta.demo.service;

import conecta.demo.dto.NotificacaoResponse;
import conecta.demo.model.Notificacao;
import conecta.demo.model.NotificacaoLeitura;
import conecta.demo.model.Usuario;
import conecta.demo.repository.NotificacaoLeituraRepository;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Converte entidades {@link Notificacao} em {@link NotificacaoResponse},
 * calculando {@code lida} para o usuário autenticado e a dica
 * {@code podeMarcarComoLida}.
 *
 * <p>Os repositórios são injetados por campo para preservar a construção
 * manual em testes puros (campos ficam {@code null} e o fallback legado é
 * usado).
 */
@Component
public class NotificacaoProjection {

    @Autowired
    private NotificacaoLeituraRepository leituras;

    @Autowired
    private NotificacaoAccessPolicy policy;

    public List<NotificacaoResponse> projetar(Usuario usuario, List<Notificacao> lista) {
        if (lista == null || lista.isEmpty()) return List.of();
        Set<Long> lidas = idsLidos(usuario, lista);
        return lista.stream()
                .map(n -> new NotificacaoResponse(
                        n.getId(), n.getTipo(), n.getTitulo(), n.getMsg(),
                        n.getParaPerfil(), n.getParaId(), n.getUnidadeId(),
                        lidas.contains(n.getId()),
                        n.getCriadaEm(),
                        policy != null && policy.podeMarcarComoLida(usuario, n)))
                .toList();
    }

    public NotificacaoResponse projetar(Usuario usuario, Notificacao n) {
        if (n == null) return null;
        Set<Long> lidas = idsLidos(usuario, List.of(n));
        return new NotificacaoResponse(
                n.getId(), n.getTipo(), n.getTitulo(), n.getMsg(),
                n.getParaPerfil(), n.getParaId(), n.getUnidadeId(),
                lidas.contains(n.getId()),
                n.getCriadaEm(),
                policy != null && policy.podeMarcarComoLida(usuario, n));
    }

    private Set<Long> idsLidos(Usuario usuario, List<Notificacao> lista) {
        if (usuario == null || usuario.getId() == null || leituras == null) {
            return Collections.emptySet();
        }
        List<Long> ids = lista.stream()
                .map(Notificacao::getId).filter(java.util.Objects::nonNull).toList();
        if (ids.isEmpty()) return Collections.emptySet();
        Set<Long> resultado = new HashSet<>();
        for (NotificacaoLeitura rl : leituras.findByUsuarioIdAndNotificacaoIdIn(usuario.getId(), ids)) {
            resultado.add(rl.getNotificacaoId());
        }
        return resultado;
    }
}
