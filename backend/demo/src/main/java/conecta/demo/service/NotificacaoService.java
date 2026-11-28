package conecta.demo.service;

import conecta.demo.dto.NotificacaoResponse;
import conecta.demo.exception.AcessoNegadoException;
import conecta.demo.exception.RecursoNaoEncontradoException;
import conecta.demo.model.Notificacao;
import conecta.demo.model.Usuario;
import conecta.demo.repository.NotificacaoLeituraRepository;
import conecta.demo.repository.NotificacaoRepository;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Regras de notificacao.
 *
 * <p>Extraido de {@code NotificacaoController}. Comportamento preservado:
 * sem {@code paraId} a listagem devolve tudo; com {@code paraId}, ordena por
 * data de criacao decrescente; marcar como lida sobre registro inexistente
 * continua lancando {@link RecursoNaoEncontradoException}, que o
 * {@code ApiExceptionHandler} traduz para HTTP 404.
 *
 * <p>Com usuario autenticado aplica a mesma regra de escopo de
 * {@link DadosService#banco}: ADMIN ve tudo; os demais perfis veem apenas
 * notificacoes da propria unidade ou dirigidas a eles mesmos.
 */
@Service
public class NotificacaoService {

    private final NotificacaoRepository notificacoes;

    @Autowired
    private NotificacaoLeituraRepository leituras;

    @Autowired
    private NotificacaoAccessPolicy policy;

    @Autowired
    private NotificacaoProjection projection;

    /**
     * Escopo de unidade do usuario autenticado. Injetado pelo Spring; fica
     * {@code null} nos testes que constroem o service a mao, que preservam o
     * comportamento legado sem escopo.
     */
    @Autowired
    private EscopoUnidade escopo;

    public NotificacaoService(NotificacaoRepository notificacoes) {
        this.notificacoes = notificacoes;
    }

    /**
     * @param paraId destino das notificacoes ou {@code null} para listar todas.
     */
    public List<NotificacaoResponse> listar(Long paraId) {
        List<Notificacao> base = legadoListar(paraId);
        Usuario usuario = null;
        if (escopo != null && !escopo.semContexto()) {
            usuario = escopo.usuario().orElse(null);
        }
        final Usuario usuarioFinal = usuario;
        List<Notificacao> visiveis = base;
        if (usuarioFinal != null && policy != null) {
            visiveis = base.stream()
                    .filter(n -> policy.podeVisualizar(usuarioFinal, n))
                    .toList();
        }
        if (projection == null) return null;
        return projection.projetar(usuario, visiveis);
    }

    private List<Notificacao> legadoListar(Long paraId) {
        return paraId == null
                ? notificacoes.findAll()
                : notificacoes.findByParaIdOrderByCriadaEmDesc(paraId);
    }

    /**
     * Marca uma notificacao como lida.
     *
     * @throws RecursoNaoEncontradoException se o id nao existir (-> HTTP 404).
     * @throws AcessoNegadoException se a notificacao nao pertence ao escopo do
     *         usuario autenticado (-> HTTP 403).
     */
    public NotificacaoResponse marcarLida(Long id) {
        Notificacao n = notificacoes.findById(id)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Notificacao", id));
        Usuario usuario = null;
        if (escopo != null && !escopo.semContexto()) {
            usuario = escopo.usuario().orElse(null);
        }
        if (usuario == null) {
            throw new AcessoNegadoException("Identidade do usuario nao verificavel");
        }
        if (policy != null && !policy.podeMarcarComoLida(usuario, n)) {
            throw new AcessoNegadoException("Acesso negado a notificacao");
        }
        if (leituras != null) {
            leituras.inserirSeAusente(n.getId(), usuario.getId());
        }
        if (projection == null) {
            return null;
        }
        return projection.projetar(usuario, n);
    }

}
