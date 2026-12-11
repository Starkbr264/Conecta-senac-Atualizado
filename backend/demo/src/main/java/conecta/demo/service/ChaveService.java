package conecta.demo.service;

import conecta.demo.exception.AcessoNegadoException;
import conecta.demo.exception.RegraDeNegocioException;
import conecta.demo.exception.RecursoNaoEncontradoException;
import conecta.demo.model.Chave;
import conecta.demo.model.Notificacao;
import conecta.demo.model.Perfil;
import conecta.demo.model.Sala;
import conecta.demo.model.StatusChave;
import conecta.demo.model.Usuario;
import conecta.demo.repository.ChaveRepository;
import conecta.demo.repository.NotificacaoRepository;
import conecta.demo.repository.SalaRepository;
import conecta.demo.repository.UsuarioRepository;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ChaveService {
    private final ChaveRepository chaves;
    private final SalaRepository salas;
    private final UsuarioRepository usuarios;
    private final NotificacaoRepository notificacoes;
    private final IdAllocatorService ids;
    private final UsuarioAtual usuarioAtual;

    public ChaveService(ChaveRepository chaves, SalaRepository salas, UsuarioRepository usuarios) {
        this(chaves, salas, usuarios, null, null, new UsuarioAtual(usuarios));
    }

    public ChaveService(ChaveRepository chaves, SalaRepository salas, UsuarioRepository usuarios,
                        IdAllocatorService ids) {
        this(chaves, salas, usuarios, null, ids, new UsuarioAtual(usuarios));
    }

    public ChaveService(ChaveRepository chaves, SalaRepository salas, UsuarioRepository usuarios,
                        IdAllocatorService ids, UsuarioAtual usuarioAtual) {
        this(chaves, salas, usuarios, null, ids, usuarioAtual);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ChaveService(ChaveRepository chaves, SalaRepository salas, UsuarioRepository usuarios,
                        NotificacaoRepository notificacoes, IdAllocatorService ids, UsuarioAtual usuarioAtual) {
        this.chaves = chaves;
        this.salas = salas;
        this.usuarios = usuarios;
        this.notificacoes = notificacoes;
        this.ids = ids;
        this.usuarioAtual = usuarioAtual != null ? usuarioAtual : new UsuarioAtual(usuarios);
    }

    @Transactional(readOnly = true)
    public List<Chave> listar(Long unidadeId) {
        return usuarioAtual.escopoLeitura(unidadeId)
                .map(chaves::findByUnidadeId)
                .orElseGet(chaves::findAll);
    }

    @Transactional(readOnly = true)
    public Chave buscar(Long id) {
        Chave chave = carregar(id);
        usuarioAtual.exigirLeituraNaUnidade(chave.getUnidadeId());
        return chave;
    }

    private Chave carregar(Long id) {
        return chaves.findById(id).orElseThrow(() -> new RecursoNaoEncontradoException("Chave", id));
    }

    public Chave criar(Chave chave) {
        validarParaRest(chave, null);
        chave.setId(proximoId());
        return chaves.save(chave);
    }

    /** Valida uma chave sincronizada sem persisti-la. */
    void validarParaSincronizacao(Chave chave, Long ignorarId) {
        validar(chave, ignorarId);
    }

    private Long proximoId() {
        if (ids != null) return ids.next("chaves", () -> chaves.findAll().stream().mapToLong(Chave::getId).max().orElse(0L));
        return chaves.findAll().stream().mapToLong(Chave::getId).max().orElse(0L) + 1;
    }

    public Chave atualizar(Long id, Chave entrada) {
        Chave atual = carregar(id);
        validar(entrada, id);
        atual.setCodigo(entrada.getCodigo());
        atual.setSalaId(entrada.getSalaId());
        atual.setAndar(entrada.getAndar());
        atual.setUnidadeId(entrada.getUnidadeId());
        return chaves.save(atual);
    }

    public Chave retirar(Long id, Long instrutorId) {
        Chave chave = carregar(id);
        if (chave.getStatus() == StatusChave.RETIRADA)
            throw new RegraDeNegocioException("A chave ja esta retirada");
        Usuario ator = usuarioAtual.obrigatorio();
        Sala sala = salaDaChave(chave);
        exigirUnidadeDoAtor(ator, sala.getUnidadeId());
        var instrutor = usuarios.findById(instrutorId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Instrutor", instrutorId));
        if (instrutor.getPerfil() != conecta.demo.model.Perfil.INSTRUTOR
                && instrutor.getPerfil() != conecta.demo.model.Perfil.ADMIN)
            throw new RegraDeNegocioException("Usuario nao possui perfil de instrutor");
        if (!instrutor.getUnidadeId().equals(sala.getUnidadeId()))
            throw new RegraDeNegocioException("Instrutor pertence a outra unidade");
        if (ator.getPerfil() == Perfil.INSTRUTOR && !ator.getId().equals(instrutorId))
            throw new AcessoNegadoException("Instrutor nao pode operar em nome de outro instrutor");
        chave.setStatus(StatusChave.RETIRADA);
        chave.setInstrutorId(instrutorId);
        chave.setPegaEm(Instant.now());
        Chave salva = chaves.save(chave);
        notificarTransicao(StatusChave.DISPONIVEL, null, salva);
        return salva;
    }

    public Chave devolver(Long id) {
        Chave chave = carregar(id);
        Usuario ator = usuarioAtual.obrigatorio();
        Sala sala = salaDaChave(chave);
        exigirUnidadeDoAtor(ator, sala.getUnidadeId());
        if (ator.getPerfil() == Perfil.INSTRUTOR
                && !ator.getId().equals(chave.getInstrutorId()))
            throw new AcessoNegadoException("Instrutor nao pode devolver chave de outro instrutor");
        Long responsavelAnterior = chave.getInstrutorId();
        StatusChave statusAnterior = chave.getStatus();
        chave.setStatus(StatusChave.DISPONIVEL);
        chave.setInstrutorId(null);
        chave.setPegaEm(null);
        Chave salva = chaves.save(chave);
        if (statusAnterior == StatusChave.RETIRADA) {
            notificarTransicao(StatusChave.RETIRADA, responsavelAnterior, salva);
        }
        return salva;
    }

    private void notificarTransicao(StatusChave statusAnterior, Long responsavelAnterior, Chave salva) {
        if (notificacoes == null || salva == null) return;
        boolean atribuicao = statusAnterior == StatusChave.DISPONIVEL
                && salva.getStatus() == StatusChave.RETIRADA
                && salva.getInstrutorId() != null
                && !java.util.Objects.equals(salva.getInstrutorId(), responsavelAnterior);
        boolean devolucao = statusAnterior == StatusChave.RETIRADA
                && salva.getStatus() == StatusChave.DISPONIVEL
                && responsavelAnterior != null;
        if (!atribuicao && !devolucao) return;

        Long destinatarioId = atribuicao ? salva.getInstrutorId() : responsavelAnterior;
        Usuario destinatario = usuarios.findById(destinatarioId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Instrutor", destinatarioId));
        if (destinatario.getPerfil() == null) {
            throw new RegraDeNegocioException("Usuario destinatario da notificacao nao possui perfil");
        }

        Sala sala = salas == null ? null : salas.findById(salva.getSalaId()).orElse(null);
        String nomeSala = sala == null || sala.getNome() == null || sala.getNome().isBlank()
                ? "sala" : sala.getNome();
        String codigo = salva.getCodigo() == null || salva.getCodigo().isBlank() ? "chave" : salva.getCodigo();

        Notificacao n = new Notificacao();
        n.setId(proximoIdNotificacao());
        n.setTipo("chave");
        if (atribuicao) {
            n.setTitulo("Chave atribuída a você — " + nomeSala);
            n.setMsg("A chave \"" + codigo + "\" foi registrada em seu nome pela recepção. "
                    + "Lembre-se de devolvê-la ao sair.");
        } else {
            n.setTitulo("Chave devolvida — " + nomeSala);
            n.setMsg("A chave \"" + codigo + "\" foi registrada como devolvida na recepção.");
        }
        n.setParaPerfil(destinatario.getPerfil().json());
        n.setParaId(destinatario.getId());
        n.setUnidadeId(salva.getUnidadeId());
        n.setLida(false);
        n.setCriadaEm(Instant.now());
        notificacoes.save(n);
    }

    private long proximoIdNotificacao() {
        if (ids != null) {
            return ids.next("notificacoes", () -> notificacoes.findAll().stream()
                    .mapToLong(Notificacao::getId).max().orElse(0L));
        }
        throw new IllegalStateException("IdAllocatorService nao configurado para notificacoes");
    }

    public void excluir(Long id) {
        chaves.delete(carregar(id));
    }

    private void validar(Chave chave, Long ignorarId) {
        if (chave.getCodigo() == null || chave.getCodigo().isBlank()
                || chave.getSalaId() == null || chave.getUnidadeId() == null)
            throw new RegraDeNegocioException("Codigo, sala e unidade da chave sao obrigatorios");
        chaves.findByCodigo(chave.getCodigo().trim()).ifPresent(existente -> {
            if (ignorarId == null || !existente.getId().equals(ignorarId))
                throw new RegraDeNegocioException("Ja existe uma chave com este codigo");
        });
        var sala = salas.findById(chave.getSalaId()).orElseThrow(() -> new RecursoNaoEncontradoException("Sala", chave.getSalaId()));
        if (!sala.getUnidadeId().equals(chave.getUnidadeId()))
            throw new RegraDeNegocioException("A sala nao pertence a unidade informada");
    }

    private void validarParaRest(Chave chave, Long ignorarId) {
        validar(chave, ignorarId);
        Usuario ator = usuarioAtual.obrigatorio();
        Sala sala = salas.findById(chave.getSalaId())
                .orElseThrow(() -> new RecursoNaoEncontradoException("Sala", chave.getSalaId()));
        exigirUnidadeDoAtor(ator, sala.getUnidadeId());
    }

    private Sala salaDaChave(Chave chave) {
        Sala sala = salas.findById(chave.getSalaId())
                .orElseThrow(() -> new RecursoNaoEncontradoException("Sala", chave.getSalaId()));
        if (!java.util.Objects.equals(sala.getUnidadeId(), chave.getUnidadeId()))
            throw new RegraDeNegocioException("A chave nao pertence a unidade da sala");
        return sala;
    }

    private void exigirUnidadeDoAtor(Usuario ator, Long unidadeRecurso) {
        if (ator.getPerfil() == Perfil.ADMIN) return;
        if (ator.getPerfil() == null || ator.getUnidadeId() == null
                || !ator.getUnidadeId().equals(unidadeRecurso))
            throw new AcessoNegadoException("Nao e possivel operar chaves de outra unidade");
    }
}
