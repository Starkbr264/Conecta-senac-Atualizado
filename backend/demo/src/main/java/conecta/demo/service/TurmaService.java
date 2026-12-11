package conecta.demo.service;

import conecta.demo.exception.AcessoNegadoException;
import conecta.demo.exception.RegraDeNegocioException;
import conecta.demo.exception.RecursoNaoEncontradoException;
import conecta.demo.model.Turma;
import conecta.demo.model.Perfil;
import conecta.demo.model.Usuario;
import conecta.demo.repository.ReservaRepository;
import conecta.demo.repository.TurmaRepository;
import conecta.demo.repository.UnidadeRepository;
import conecta.demo.repository.UsuarioRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class TurmaService {
    private final TurmaRepository turmas;
    private final UnidadeRepository unidades;
    private final UsuarioRepository usuarios;
    private final ReservaRepository reservas;
    private final IdAllocatorService ids;
    private final UsuarioAtual usuarioAtual;

    @org.springframework.beans.factory.annotation.Autowired
    public TurmaService(TurmaRepository turmas, UnidadeRepository unidades, UsuarioRepository usuarios,
                        ReservaRepository reservas, UsuarioAtual usuarioAtual) {
        this(turmas, unidades, usuarios, reservas, null, usuarioAtual);
    }

    public TurmaService(TurmaRepository turmas, UnidadeRepository unidades, UsuarioRepository usuarios,
                        ReservaRepository reservas) {
        this(turmas, unidades, usuarios, reservas, null, new UsuarioAtual(usuarios));
    }

    public TurmaService(TurmaRepository turmas, UnidadeRepository unidades, UsuarioRepository usuarios,
                        ReservaRepository reservas, IdAllocatorService ids) {
        this(turmas, unidades, usuarios, reservas, ids, new UsuarioAtual(usuarios));
    }

    public TurmaService(TurmaRepository turmas, UnidadeRepository unidades, UsuarioRepository usuarios,
                        ReservaRepository reservas, IdAllocatorService ids, UsuarioAtual usuarioAtual) {
        this.turmas = turmas;
        this.unidades = unidades;
        this.usuarios = usuarios;
        this.reservas = reservas;
        this.ids = ids;
        this.usuarioAtual = usuarioAtual != null ? usuarioAtual : new UsuarioAtual(usuarios);
    }

    @Transactional(readOnly = true)
    public List<Turma> listar(Long unidadeId) {
        return usuarioAtual.escopoLeitura(unidadeId)
                .map(turmas::findByUnidadeId)
                .orElseGet(turmas::findAll);
    }

    @Transactional(readOnly = true)
    public Turma buscar(Long id) {
        Turma turma = carregar(id);
        usuarioAtual.exigirLeituraNaUnidade(turma.getUnidadeId());
        return turma;
    }

    private Turma carregar(Long id) {
        return turmas.findById(id).orElseThrow(() -> new RecursoNaoEncontradoException("Turma", id));
    }

    public Turma criar(Turma turma) {
        exigirUnidadeDeDestino(turma.getUnidadeId());
        validar(turma, null);
        turma.setId(proximoId());
        return turmas.save(turma);
    }

    /** Valida uma turma sincronizada sem persisti-la. */
    void validarParaSincronizacao(Turma turma, Long ignorarId) {
        validar(turma, ignorarId);
    }

    private Long proximoId() {
        if (ids != null) return ids.next("turmas", () -> turmas.findAll().stream().mapToLong(Turma::getId).max().orElse(0L));
        return turmas.findAll().stream().mapToLong(Turma::getId).max().orElse(0L) + 1;
    }

    public Turma atualizar(Long id, Turma entrada) {
        Turma atual = carregar(id);
        Usuario usuario = usuarioAtualObrigatorio();
        exigirUnidadeDoRegistro(usuario, atual.getUnidadeId());
        exigirUnidadeDeDestino(usuario, entrada.getUnidadeId());
        validar(entrada, id);
        atual.setNome(entrada.getNome());
        atual.setCodigo(entrada.getCodigo());
        atual.setCurso(entrada.getCurso());
        atual.setTurno(entrada.getTurno());
        atual.setDataInicio(entrada.getDataInicio());
        atual.setDataFim(entrada.getDataFim());
        atual.setInstrutorId(entrada.getInstrutorId());
        atual.setUnidadeId(entrada.getUnidadeId());
        return turmas.save(atual);
    }

    public void excluir(Long id) {
        Turma turma = carregar(id);
        exigirUnidadeDoRegistro(usuarioAtualObrigatorio(), turma.getUnidadeId());
        reservas.deleteAll(reservas.findByTurmaId(id));
        turmas.delete(turma);
    }

    private Usuario usuarioAtualObrigatorio() {
        return usuarioAtual.obrigatorio();
    }

    private void exigirUnidadeDeDestino(Long unidadeDestino) {
        exigirUnidadeDeDestino(usuarioAtualObrigatorio(), unidadeDestino);
    }

    private void exigirUnidadeDeDestino(Usuario usuario, Long unidadeDestino) {
        if (usuario.getPerfil() == Perfil.ADMIN) return;
        if (unidadeDestino == null
                || usuario.getUnidadeId() == null
                || !usuario.getUnidadeId().equals(unidadeDestino)) {
            throw new AcessoNegadoException("Nao e possivel escrever turmas de outras unidades");
        }
    }

    private void exigirUnidadeDoRegistro(Usuario usuario, Long unidadeRegistro) {
        if (usuario.getPerfil() == Perfil.ADMIN) return;
        if (usuario.getUnidadeId() == null
                || !usuario.getUnidadeId().equals(unidadeRegistro)) {
            throw new AcessoNegadoException("Nao e possivel operar turmas de outras unidades");
        }
    }

    private void validar(Turma turma, Long ignorarId) {
        if (turma.getDataInicio() != null && turma.getDataFim() != null && turma.getDataFim().isBefore(turma.getDataInicio()))
            throw new RegraDeNegocioException("A data final deve ser posterior a data inicial");
        if (turma.getUnidadeId() == null || !unidades.existsById(turma.getUnidadeId()))
            throw new RegraDeNegocioException("Unidade informada nao existe");
        if (turma.getCodigo() == null || turma.getCodigo().isBlank())
            throw new RegraDeNegocioException("Codigo da turma e obrigatorio");
        if (turmas.findByCodigo(turma.getCodigo()).stream()
                .anyMatch(t -> ignorarId == null || !t.getId().equals(ignorarId)))
            throw new RegraDeNegocioException("Ja existe turma com este codigo");
        if (turma.getInstrutorId() != null) {
            Usuario instrutor = usuarios.findById(turma.getInstrutorId())
                    .orElseThrow(() -> new RegraDeNegocioException("Instrutor informado nao existe"));
            if (instrutor.getPerfil() != Perfil.INSTRUTOR)
                throw new RegraDeNegocioException("Usuario vinculado nao possui perfil INSTRUTOR");
            if (!instrutor.getUnidadeId().equals(turma.getUnidadeId()))
                throw new RegraDeNegocioException("Instrutor deve pertencer a mesma unidade da turma");
        }
    }
}
