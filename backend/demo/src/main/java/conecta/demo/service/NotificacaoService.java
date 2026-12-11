package conecta.demo.service;

import conecta.demo.exception.AcessoNegadoException;
import conecta.demo.exception.RecursoNaoEncontradoException;
import conecta.demo.model.Notificacao;
import conecta.demo.model.Usuario;
import conecta.demo.repository.NotificacaoRepository;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Regras de notificacao.
 *
 * <p>A audiencia e resolvida exclusivamente a partir do usuario autenticado
 * carregado pelo UID: pessoais somente ao destinatario e coletivas somente
 * com perfil e unidade completos e coincidentes.
 */
@Service
public class NotificacaoService {

    private final NotificacaoRepository notificacoes;
    private final UsuarioAtual usuarioAtual;
    private final AudienciaNotificacao audiencia;

    @Autowired
    public NotificacaoService(NotificacaoRepository notificacoes, UsuarioAtual usuarioAtual,
                              AudienciaNotificacao audiencia) {
        this.notificacoes = notificacoes;
        this.usuarioAtual = usuarioAtual;
        this.audiencia = audiencia;
    }

    public NotificacaoService(NotificacaoRepository notificacoes, UsuarioAtual usuarioAtual) {
        this(notificacoes, usuarioAtual, new AudienciaNotificacao());
    }

    /**
     * Lista somente as notificacoes que o usuario atual pode visualizar.
     *
     * <p>Um {@code paraId} informado pelo cliente nunca amplia o acesso: se
     * corresponder a outro usuario, a solicitacao e negada; se corresponder
     * ao proprio usuario, o resultado continua limitado a sua audiencia.
     *
     * @param paraId destinatario solicitado pelo cliente, quando informado.
     */
    public List<Notificacao> listar(Long paraId) {
        Usuario atual = usuarioAtual.obrigatorio();
        exigirPerfil(atual);
        if (paraId != null && !Objects.equals(paraId, atual.getId())) {
            throw new AcessoNegadoException("Usuario nao pode consultar notificacoes de outro usuario");
        }
        return filtrarParaUsuario(notificacoes.findAll(), atual, true);
    }

    /**
     * Aplica a audiencia aprovada a uma colecao ja carregada, sem persistir
     * nem mutar os registros.
     */
    public List<Notificacao> filtrarParaUsuario(List<Notificacao> todas, Usuario atual) {
        return filtrarParaUsuario(todas, atual, false);
    }

    private List<Notificacao> filtrarParaUsuario(List<Notificacao> todas, Usuario atual,
                                                  boolean ordenarPorCriacao) {
        return audiencia.filtrarParaUsuario(todas, atual, ordenarPorCriacao);
    }

    public boolean visivelPara(Notificacao notificacao, Usuario atual) {
        return audiencia.visivelPara(notificacao, atual);
    }

    private void exigirPerfil(Usuario atual) {
        audiencia.exigirPerfil(atual);
    }

    /**
     * Marca uma notificacao pessoal como lida.
     *
     * <p>Notificacoes coletivas nao sao marcadas por esta rota porque o campo
     * {@code lida} e compartilhado e ainda nao existe controle individual.
     *
     * @throws RecursoNaoEncontradoException se o id nao existir (-> HTTP 404).
     */
    public Notificacao marcarLida(Long id) {
        Usuario atual = usuarioAtual.obrigatorio();
        exigirPerfil(atual);
        Notificacao n = notificacoes.findById(id)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Notificacao", id));
        if (!audiencia.ehPessoalDoUsuario(n, atual)) {
            throw new AcessoNegadoException("Usuario nao pode marcar notificacao de outro destinatario como lida");
        }
        n.setLida(true);
        return notificacoes.save(n);
    }
}