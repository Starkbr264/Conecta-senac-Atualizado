package conecta.demo.service;

import conecta.demo.repository.ChaveRepository;
import conecta.demo.repository.NotificacaoLeituraRepository;
import conecta.demo.repository.NotificacaoRepository;
import conecta.demo.repository.ReservaRepository;
import conecta.demo.repository.SalaRepository;
import conecta.demo.repository.SolicitacaoRepository;
import conecta.demo.repository.TurmaRepository;
import conecta.demo.repository.UnidadeRepository;
import conecta.demo.repository.UsuarioRepository;
import conecta.demo.dto.NotificacaoResponse;
import conecta.demo.model.Notificacao;
import conecta.demo.model.Perfil;
import conecta.demo.model.Usuario;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Leitura do banco completo.
 *
 * <p>Existia duplicado: {@code DadosController} montava o mapa com
 * {@code Map.of(...)} e {@code SincController.banco()} montava o mesmo mapa
 * com {@code LinkedHashMap}. As duas versoes devolvem exatamente as mesmas
 * oito colecoes; unificadas aqui, usando {@link LinkedHashMap} para que a
 * ordem das chaves no JSON seja deterministica.
 *
 * <p>Nenhum endpoint, verbo ou nome de chave foi alterado.
 */
@Service
public class DadosService {

    private final UsuarioRepository usuarios;
    private final UnidadeRepository unidades;
    private final SalaRepository salas;
    private final TurmaRepository turmas;
    private final ReservaRepository reservas;
    private final ChaveRepository chaves;
    private final NotificacaoRepository notificacoes;
    private final SolicitacaoRepository solicitacoes;

    @Autowired
    private NotificacaoLeituraRepository leituras;

    @Autowired
    private NotificacaoAccessPolicy policy;

    @Autowired
    private NotificacaoProjection projection;

    public DadosService(UsuarioRepository usuarios, UnidadeRepository unidades, SalaRepository salas,
                        TurmaRepository turmas, ReservaRepository reservas, ChaveRepository chaves,
                        NotificacaoRepository notificacoes, SolicitacaoRepository solicitacoes) {
        this.usuarios = usuarios;
        this.unidades = unidades;
        this.salas = salas;
        this.turmas = turmas;
        this.reservas = reservas;
        this.chaves = chaves;
        this.notificacoes = notificacoes;
        this.solicitacoes = solicitacoes;
    }

    public Map<String, Object> banco() {
        return bancoInterno(null);
    }

    /** Snapshot com escopo: ADMIN ve tudo; os demais perfis veem sua unidade. */
    public Map<String, Object> banco(Usuario atual) {
        if (atual == null) return bancoInterno(null);
        return bancoInterno(atual);
    }

    private Map<String, Object> bancoInterno(Usuario atual) {
        boolean admin = (atual != null && atual.getPerfil() == Perfil.ADMIN);
        Map<String, Object> b = new LinkedHashMap<>();
        if (atual == null || admin) {
            b.put("usuarios", usuarios.findAll());
            b.put("unidades", unidades.findAll());
            b.put("salas", salas.findAll());
            b.put("turmas", turmas.findAll());
            b.put("reservas", reservas.findAll());
            b.put("chaves", chaves.findAll());
            b.put("notificacoes", projetarNotificacoes(atual, notificacoes.findAll()));
            b.put("solicitacoes", solicitacoes.findAll());
        } else {
            Long unidadeId = atual.getUnidadeId();
            b.put("usuarios", usuarios.findByUnidadeId(unidadeId));
            b.put("unidades", unidades.findAll());
            b.put("salas", salas.findByUnidadeId(unidadeId));
            b.put("turmas", turmas.findByUnidadeId(unidadeId));
            b.put("reservas", reservas.findByUnidadeId(unidadeId));
            b.put("chaves", chaves.findByUnidadeId(unidadeId));
            List<Notificacao> candidatas = notificacoes.findByUnidadeIdOrParaId(unidadeId, atual.getId());
            List<Notificacao> visiveis = candidatas;
            if (policy != null) {
                visiveis = candidatas.stream()
                        .filter(n -> policy.podeVisualizar(atual, n)).toList();
            }
            b.put("notificacoes", projetarNotificacoes(atual, visiveis));
            b.put("solicitacoes", solicitacoes.findByUnidadeId(unidadeId));
        }
        return b;
    }

    @SuppressWarnings("unchecked")
    private Object projetarNotificacoes(Usuario atual, List<Notificacao> lista) {
        if (projection != null) {
            return projection.projetar(atual, lista);
        }
        return lista;
    }
}
