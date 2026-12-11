package conecta.demo;

import conecta.demo.exception.AcessoNegadoException;
import conecta.demo.model.Chave;
import conecta.demo.model.Notificacao;
import conecta.demo.model.Perfil;
import conecta.demo.model.Reserva;
import conecta.demo.model.Sala;
import conecta.demo.model.Solicitacao;
import conecta.demo.model.Turma;
import conecta.demo.model.Unidade;
import conecta.demo.model.Usuario;
import conecta.demo.repository.ChaveRepository;
import conecta.demo.repository.NotificacaoRepository;
import conecta.demo.repository.ReservaRepository;
import conecta.demo.repository.SalaRepository;
import conecta.demo.repository.SolicitacaoRepository;
import conecta.demo.repository.TurmaRepository;
import conecta.demo.repository.UnidadeRepository;
import conecta.demo.repository.UsuarioRepository;
import conecta.demo.service.DadosService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DadosServiceScopeTest {
    @Mock UsuarioRepository usuarios;
    @Mock UnidadeRepository unidades;
    @Mock SalaRepository salas;
    @Mock TurmaRepository turmas;
    @Mock ReservaRepository reservas;
    @Mock ChaveRepository chaves;
    @Mock NotificacaoRepository notificacoes;
    @Mock SolicitacaoRepository solicitacoes;

    private DadosService service;

    @BeforeEach
    void setUp() {
        service = new DadosService(usuarios, unidades, salas, turmas,
                reservas, chaves, notificacoes, solicitacoes);
    }

    @Test
    void bancoFiltraColecoesPelaUnidadeDoUsuario() {
        Usuario usuario = usuario(7L, Perfil.COORDENADOR, 2L);
        when(usuarios.findAll()).thenReturn(List.of());
        when(unidades.findAll()).thenReturn(List.of());
        Sala local = new Sala();
        local.setUnidadeId(2L);
        Sala foreign = new Sala();
        foreign.setUnidadeId(1L);
        when(salas.findAll()).thenReturn(List.of(local, foreign));
        when(turmas.findAll()).thenReturn(List.of());
        when(reservas.findAll()).thenReturn(List.of());
        when(chaves.findAll()).thenReturn(List.of());
        when(notificacoes.findAll()).thenReturn(List.of());
        when(solicitacoes.findAll()).thenReturn(List.of());

        assertEquals(1, ((List<?>) service.banco(usuario).get("salas")).size());
    }

    @Test
    void bancoComIdentidadeNulaENegadoSemConsultarRepositorios() {
        assertThrows(AcessoNegadoException.class, () -> service.banco(null));
        verifyNoInteractions(usuarios, unidades, salas, turmas, reservas, chaves,
                notificacoes, solicitacoes);
    }

    @Test
    void bancoAdminValidoRecebeSnapshotGlobal() {
        Usuario admin = usuario(1L, Perfil.ADMIN, 1L);
        stubColecoesLocaisEExternas(admin);

        Map<String, Object> banco = service.banco(admin);

        assertEquals(2, ((List<?>) banco.get("usuarios")).size());
        assertEquals(2, ((List<?>) banco.get("unidades")).size());
        assertEquals(2, ((List<?>) banco.get("salas")).size());
        assertEquals(2, ((List<?>) banco.get("turmas")).size());
        assertEquals(2, ((List<?>) banco.get("reservas")).size());
        assertEquals(2, ((List<?>) banco.get("chaves")).size());
        assertEquals(List.of(503L), idsDeNotificacao(banco));
        assertEquals(2, ((List<?>) banco.get("solicitacoes")).size());
    }

    @Test
    void bancoComPerfilNuloENegadoSemConsultarRepositorios() {
        Usuario semPerfil = usuario(7L, null, 2L);

        assertThrows(AcessoNegadoException.class, () -> service.banco(semPerfil));
        verifyNoInteractions(usuarios, unidades, salas, turmas, reservas, chaves,
                notificacoes, solicitacoes);
    }

    @Test
    void bancoNaoAdminValidoRecebeSomenteColecoesDaPropriaUnidade() {
        for (Perfil perfil : List.of(Perfil.COORDENADOR, Perfil.INSTRUTOR, Perfil.RECEPCAO)) {
            Usuario atual = usuario(7L, perfil, 2L);
            stubColecoesLocaisEExternas(atual);

            Map<String, Object> banco = service.banco(atual);

            assertEquals(1, ((List<?>) banco.get("usuarios")).size(), perfil.name());
            assertEquals(2, ((List<?>) banco.get("unidades")).size(), perfil.name());
            assertEquals(1, ((List<?>) banco.get("salas")).size(), perfil.name());
            assertEquals(1, ((List<?>) banco.get("turmas")).size(), perfil.name());
            assertEquals(1, ((List<?>) banco.get("reservas")).size(), perfil.name());
            assertEquals(1, ((List<?>) banco.get("chaves")).size(), perfil.name());
            List<Long> esperados = perfil == Perfil.INSTRUTOR
                    ? List.of(503L, 504L, 505L)
                    : List.of(503L, 504L);
            assertEquals(esperados, idsDeNotificacao(banco), perfil.name());
            assertTrue(idsDeNotificacao(banco).contains(503L), perfil.name());
            assertEquals(1, ((List<?>) banco.get("solicitacoes")).size(), perfil.name());
        }
    }

    @Test
    void bancoNaoAdminSemUnidadeENegadoSemConsultarRepositorios() {
        Usuario semUnidade = usuario(7L, Perfil.COORDENADOR, null);

        assertThrows(AcessoNegadoException.class, () -> service.banco(semUnidade));
        verifyNoInteractions(usuarios, unidades, salas, turmas, reservas, chaves,
                notificacoes, solicitacoes);
    }

    private void stubColecoesLocaisEExternas(Usuario atual) {
        Usuario local = atual.getPerfil() == Perfil.ADMIN
                ? usuario(8L, Perfil.COORDENADOR, 2L)
                : atual;
        Usuario externo = usuario(9L, Perfil.COORDENADOR, 1L);
        when(usuarios.findAll()).thenReturn(List.of(local, externo));

        Unidade unidade1 = unidade(1L);
        Unidade unidade2 = unidade(2L);
        when(unidades.findAll()).thenReturn(List.of(unidade1, unidade2));

        Sala sala1 = sala(101L, 1L);
        Sala sala2 = sala(102L, 2L);
        when(salas.findAll()).thenReturn(List.of(sala1, sala2));

        Turma turma1 = turma(201L, 1L);
        Turma turma2 = turma(202L, 2L);
        when(turmas.findAll()).thenReturn(List.of(turma1, turma2));

        Reserva reserva1 = reserva(301L, 1L);
        Reserva reserva2 = reserva(302L, 2L);
        when(reservas.findAll()).thenReturn(List.of(reserva1, reserva2));

        Chave chave1 = chave(401L, 1L);
        Chave chave2 = chave(402L, 2L);
        when(chaves.findAll()).thenReturn(List.of(chave1, chave2));

        Notificacao pessoalDeTerceiroNaUnidade = notificacao(501L, perfilPara(atual), 999L, 2L);
        Notificacao pessoalDeTerceiroOutraUnidade = notificacao(502L, perfilPara(atual), 998L, 1L);
        Notificacao pessoalPropriaOutraUnidade = notificacao(503L, "instrutor", atual.getId(), 1L);
        Notificacao coletivaValida = notificacao(504L, perfilPara(atual), null, 2L);
        Notificacao coletivaOutroPerfil = notificacao(505L, "instrutor", null, 2L);
        Notificacao coletivaSemUnidade = notificacao(506L, perfilPara(atual), null, null);
        Notificacao semAudiencia = notificacao(507L, null, null, 2L);
        when(notificacoes.findAll()).thenReturn(List.of(
                pessoalDeTerceiroNaUnidade,
                pessoalDeTerceiroOutraUnidade,
                pessoalPropriaOutraUnidade,
                coletivaValida,
                coletivaOutroPerfil,
                coletivaSemUnidade,
                semAudiencia));

        Solicitacao solicitacao1 = solicitacao(601L, 1L);
        Solicitacao solicitacao2 = solicitacao(602L, 2L);
        when(solicitacoes.findAll()).thenReturn(List.of(solicitacao1, solicitacao2));
    }

    @SuppressWarnings("unchecked")
    private List<Long> idsDeNotificacao(Map<String, Object> banco) {
        return ((List<Notificacao>) banco.get("notificacoes")).stream()
                .map(Notificacao::getId)
                .toList();
    }

    private String perfilPara(Usuario atual) {
        return atual.getPerfil() == null ? "instrutor" : atual.getPerfil().json();
    }

    private Usuario usuario(Long id, Perfil perfil, Long unidadeId) {
        Usuario usuario = new Usuario();
        usuario.setId(id);
        usuario.setNome("Usuario " + id);
        usuario.setEmail("usuario." + id + "@senac.test");
        usuario.setSenha("$2a$10$hash");
        usuario.setPerfil(perfil);
        usuario.setUnidadeId(unidadeId);
        return usuario;
    }

    private Unidade unidade(Long id) {
        Unidade unidade = new Unidade();
        unidade.setId(id);
        unidade.setNome("Unidade " + id);
        return unidade;
    }

    private Sala sala(Long id, Long unidadeId) {
        Sala sala = new Sala();
        sala.setId(id);
        sala.setNome("Sala " + id);
        sala.setUnidadeId(unidadeId);
        return sala;
    }

    private Turma turma(Long id, Long unidadeId) {
        Turma turma = new Turma();
        turma.setId(id);
        turma.setUnidadeId(unidadeId);
        return turma;
    }

    private Reserva reserva(Long id, Long unidadeId) {
        Reserva reserva = new Reserva();
        reserva.setId(id);
        reserva.setUnidadeId(unidadeId);
        return reserva;
    }

    private Chave chave(Long id, Long unidadeId) {
        Chave chave = new Chave();
        chave.setId(id);
        chave.setUnidadeId(unidadeId);
        return chave;
    }

    private Notificacao notificacao(Long id, String paraPerfil, Long paraId, Long unidadeId) {
        Notificacao notificacao = new Notificacao();
        notificacao.setId(id);
        notificacao.setTipo("info");
        notificacao.setTitulo("Titulo " + id);
        notificacao.setMsg("Mensagem " + id);
        notificacao.setParaPerfil(paraPerfil);
        notificacao.setUnidadeId(unidadeId);
        notificacao.setParaId(paraId);
        return notificacao;
    }

    private Solicitacao solicitacao(Long id, Long unidadeId) {
        Solicitacao solicitacao = new Solicitacao();
        solicitacao.setId(id);
        solicitacao.setUnidadeId(unidadeId);
        return solicitacao;
    }
}
