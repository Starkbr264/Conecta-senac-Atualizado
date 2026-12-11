package conecta.demo;

import conecta.demo.dto.RespostaSolicitacaoRequest;
import conecta.demo.dto.SolicitacaoRequest;
import conecta.demo.exception.AcessoNegadoException;
import conecta.demo.exception.RegraDeNegocioException;
import conecta.demo.model.Notificacao;
import conecta.demo.model.Perfil;
import conecta.demo.model.Sala;
import conecta.demo.model.Solicitacao;
import conecta.demo.model.StatusSolicitacao;
import conecta.demo.model.Turma;
import conecta.demo.model.Usuario;
import conecta.demo.repository.NotificacaoRepository;
import conecta.demo.repository.SalaRepository;
import conecta.demo.repository.SolicitacaoRepository;
import conecta.demo.repository.TurmaRepository;
import conecta.demo.repository.UsuarioRepository;
import conecta.demo.service.ReservaService;
import conecta.demo.service.SolicitacaoExpiracaoService;
import conecta.demo.service.SolicitacaoService;
import conecta.demo.service.UsuarioAtual;
import java.util.List;
import java.util.Set;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Integridade de {@link SolicitacaoService}.
 *
 * <p>Caso valido: solicitacao criada com instrutor, sala e unidade compativeis.
 * Caso invalido: unidade divergente → {@link RegraDeNegocioException} (HTTP 409
 * no controlador).</p>
 *
 * <p>Teste puro JUnit 5 + Mockito.</p>
 */
@ExtendWith(MockitoExtension.class)
class SolicitacaoServiceTest {

    private static final Long UNIDADE_OK = 1L;
    private static final Long SALA_ID = 10L;
    private static final Long INSTRUTOR_ID = 20L;
    private static final Long SOLICITACAO_ID = 30L;
    private static final Long AUTENTICADO_ID = 99L;

    @Mock
    private SolicitacaoRepository solicitacoes;
    @Mock
    private SalaRepository salas;
    @Mock
    private UsuarioRepository usuarios;
    @Mock
    private TurmaRepository turmas;
    @Mock
    private ReservaService reservas;
    @Mock
    private NotificacaoRepository notificacoes;

    private SolicitacaoService service;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        Usuario coordenador = usuarioAutenticado(
                AUTENTICADO_ID, Perfil.COORDENADOR, UNIDADE_OK);
        lenient().when(usuarios.findById(AUTENTICADO_ID))
                .thenReturn(Optional.of(coordenador));
        autenticar(AUTENTICADO_ID, "ROLE_COORDENADOR");
        var temporal = temporalAt("2026-08-01T09:00");
        service = new SolicitacaoService(solicitacoes, salas, usuarios, reservas, notificacoes,
                null, turmas, null, temporal);
    }

    @AfterEach
    void limparAutenticacao() {
        SecurityContextHolder.clearContext();
    }

    private conecta.demo.service.SolicitacaoTemporalService temporalAt(String localDateTime) {
        ZoneId zone = ZoneId.of("America/Sao_Paulo");
        return new conecta.demo.service.SolicitacaoTemporalService(
                Clock.fixed(java.time.LocalDateTime.parse(localDateTime).atZone(zone).toInstant(), zone),
                zone,
                Map.of(
                        "matutino", new conecta.demo.service.SolicitacaoTemporalService.IntervaloTurno(LocalTime.of(8, 0), LocalTime.of(12, 0)),
                        "vespertino", new conecta.demo.service.SolicitacaoTemporalService.IntervaloTurno(LocalTime.of(14, 0), LocalTime.of(18, 0)),
                        "noturno", new conecta.demo.service.SolicitacaoTemporalService.IntervaloTurno(LocalTime.of(19, 0), LocalTime.of(22, 0))));
    }

    private Sala salaDaUnidade(Long unidadeId) {
        Sala sala = new Sala();
        sala.setUnidadeId(unidadeId);
        return sala;
    }

    private Usuario instrutorDaUnidade(Long unidadeId) {
        Usuario usuario = new Usuario();
        usuario.setUnidadeId(unidadeId);
        return usuario;
    }

    private SolicitacaoRequest request(Long unidadeId) {
        return new SolicitacaoRequest(
                SALA_ID,
                INSTRUTOR_ID,
                null,
                Set.of("Matutino"),
                java.time.LocalDate.of(2026, 9, 1),
                java.time.LocalDate.of(2026, 9, 1),
                java.time.LocalDate.of(2026, 9, 1),
                Set.of("seg"),
                null,
                null,
                null,
                "periodo",
                "Matutino",
                "Aula pratica",
                unidadeId);
    }

    @Test
    @DisplayName("Criar: unidade compativel salva e devolve a solicitacao")
    void criarComUnidadeCompativelSalva() {
        when(salas.findById(SALA_ID)).thenReturn(Optional.of(salaDaUnidade(UNIDADE_OK)));
        when(usuarios.findById(INSTRUTOR_ID)).thenReturn(Optional.of(instrutorDaUnidade(UNIDADE_OK)));
        when(solicitacoes.findAll()).thenReturn(List.of());
        when(solicitacoes.findByUnidadeId(UNIDADE_OK)).thenReturn(List.of());

        Solicitacao salva = new Solicitacao();
        when(solicitacoes.save(any(Solicitacao.class))).thenAnswer(inv -> {
            Solicitacao s = inv.getArgument(0);
            s.setId(SOLICITACAO_ID);
            return s;
        });

        Solicitacao resultado = service.criar(request(UNIDADE_OK));

        assertEquals(SOLICITACAO_ID, resultado.getId());
        verify(solicitacoes).save(any(Solicitacao.class));
        verify(reservas, never()).criar(any());
        verify(notificacoes, never()).save(any());
    }

    @Test
    @DisplayName("Criar: unidade divergente do instrutor lanca 409")
    void criarComUnidadeDivergenteDoInstrutorFalha() {
        when(salas.findById(SALA_ID)).thenReturn(Optional.of(salaDaUnidade(UNIDADE_OK)));
        when(usuarios.findById(INSTRUTOR_ID)).thenReturn(Optional.of(instrutorDaUnidade(99L)));

        RegraDeNegocioException erro =
                assertThrows(RegraDeNegocioException.class, () -> service.criar(request(UNIDADE_OK)));

        assertTrue(erro.getMessage().contains("compativeis"));
        verify(solicitacoes, never()).save(any());
    }

    @Test
    @DisplayName("Criar: unidade divergente da sala lanca 409")
    void criarComUnidadeDivergenteDaSalaFalha() {
        when(salas.findById(SALA_ID)).thenReturn(Optional.of(salaDaUnidade(99L)));
        when(usuarios.findById(INSTRUTOR_ID)).thenReturn(Optional.of(instrutorDaUnidade(UNIDADE_OK)));

        assertThrows(RegraDeNegocioException.class, () -> service.criar(request(UNIDADE_OK)));
        verify(solicitacoes, never()).save(any());
    }

    @Test
    @DisplayName("Criar: aceita o turno cadastrado na turma")
    void criarComTurnoDaTurmaAceita() {
        Turma turma = turmaDaUnidade("Matutino", UNIDADE_OK);
        SolicitacaoRequest entrada = requestComTurma(turma.getId(), Set.of("Matutino"));
        when(salas.findById(SALA_ID)).thenReturn(Optional.of(salaDaUnidade(UNIDADE_OK)));
        when(usuarios.findById(INSTRUTOR_ID)).thenReturn(Optional.of(instrutorDaUnidade(UNIDADE_OK)));
        when(turmas.findById(turma.getId())).thenReturn(Optional.of(turma));
        when(solicitacoes.findAll()).thenReturn(List.of());
        when(solicitacoes.findByUnidadeId(UNIDADE_OK)).thenReturn(List.of());
        when(solicitacoes.save(any(Solicitacao.class))).thenAnswer(inv -> inv.getArgument(0));

        service.criar(entrada);

        verify(solicitacoes).save(any(Solicitacao.class));
    }

    @Test
    @DisplayName("Criar: rejeita cada turno incompatível com a turma")
    void criarComTurnosIncompativeisFalha() {
        Turma turma = turmaDaUnidade("Matutino", UNIDADE_OK);
        when(salas.findById(SALA_ID)).thenReturn(Optional.of(salaDaUnidade(UNIDADE_OK)));
        when(usuarios.findById(INSTRUTOR_ID)).thenReturn(Optional.of(instrutorDaUnidade(UNIDADE_OK)));
        when(turmas.findById(turma.getId())).thenReturn(Optional.of(turma));

        for (Set<String> turnos : List.of(Set.of("Vespertino"), Set.of("Noturno"),
                Set.of("Matutino", "Vespertino", "Noturno"))) {
            assertThrows(RegraDeNegocioException.class,
                    () -> service.criar(requestComTurma(turma.getId(), turnos)));
        }
        verify(solicitacoes, never()).save(any());
    }

    @Test
    @DisplayName("Criar: rejeita turma inexistente e turma de outra unidade sem persistir")
    void criarComTurmaInvalidaFalha() {
        when(salas.findById(SALA_ID)).thenReturn(Optional.of(salaDaUnidade(UNIDADE_OK)));
        when(usuarios.findById(INSTRUTOR_ID)).thenReturn(Optional.of(instrutorDaUnidade(UNIDADE_OK)));
        when(turmas.findById(40L)).thenReturn(Optional.empty());

        assertThrows(RegraDeNegocioException.class,
                () -> service.criar(requestComTurma(40L, Set.of("Matutino"))));

        Turma outraUnidade = turmaDaUnidade("Matutino", 99L);
        when(turmas.findById(outraUnidade.getId())).thenReturn(Optional.of(outraUnidade));
        assertThrows(RegraDeNegocioException.class,
                () -> service.criar(requestComTurma(outraUnidade.getId(), Set.of("Matutino"))));
        verify(solicitacoes, never()).save(any());
    }

    @Test
    @DisplayName("Criar: INSTRUTOR autenticado emite coletiva apos salvar")
    void criarInstrutorEmiteColetivaAposSalvar() {
        Usuario instrutor = usuarioAutenticado(INSTRUTOR_ID, Perfil.INSTRUTOR, UNIDADE_OK);
        instrutor.setNome("Instrutor Teste");
        stubUsuarioAutenticado(instrutor);
        autenticar(INSTRUTOR_ID, "ROLE_INSTRUTOR");
        Sala sala = salaDaUnidade(UNIDADE_OK);
        sala.setNome("Laboratorio Teste");
        when(salas.findById(SALA_ID)).thenReturn(Optional.of(sala));
        when(usuarios.findById(INSTRUTOR_ID)).thenReturn(Optional.of(instrutor));
        when(solicitacoes.findAll()).thenReturn(List.of());
        when(solicitacoes.findByUnidadeId(UNIDADE_OK)).thenReturn(List.of());
        when(notificacoes.findAll()).thenReturn(List.of());
        when(solicitacoes.save(any(Solicitacao.class))).thenAnswer(inv -> {
            Solicitacao s = inv.getArgument(0);
            s.setId(SOLICITACAO_ID);
            return s;
        });

        service.criar(request(UNIDADE_OK));

        org.mockito.ArgumentCaptor<Notificacao> captor =
                org.mockito.ArgumentCaptor.forClass(Notificacao.class);
        verify(notificacoes).save(captor.capture());
        assertEquals(null, captor.getValue().getParaId());
        assertEquals("coordenador", captor.getValue().getParaPerfil());
        assertEquals(UNIDADE_OK, captor.getValue().getUnidadeId());
        assertEquals(false, captor.getValue().isLida());
    }

    @Test
    @DisplayName("Criar: rejeita impersonacao antes de persistir ou notificar")
    void criarInstrutorEmNomeDeOutroFalhaAntesDaPersistencia() {
        Usuario autenticado = usuarioAutenticado(AUTENTICADO_ID, Perfil.INSTRUTOR, UNIDADE_OK);
        stubUsuarioAutenticado(autenticado);
        autenticar(AUTENTICADO_ID, "ROLE_INSTRUTOR");
        when(salas.findById(SALA_ID)).thenReturn(Optional.of(salaDaUnidade(UNIDADE_OK)));
        when(usuarios.findById(INSTRUTOR_ID)).thenReturn(Optional.of(instrutorDaUnidade(UNIDADE_OK)));

        assertThrows(AcessoNegadoException.class, () -> service.criar(request(UNIDADE_OK)));

        verify(solicitacoes, never()).save(any());
        verify(notificacoes, never()).save(any());
    }

    @Test
    @DisplayName("Criar: INSTRUTOR sem unidade nao emite coletiva")
    void criarInstrutorSemUnidadeNaoEmite() {
        Usuario instrutor = usuarioAutenticado(INSTRUTOR_ID, Perfil.INSTRUTOR, null);
        stubUsuarioAutenticado(instrutor);
        autenticar(INSTRUTOR_ID, "ROLE_INSTRUTOR");
        Solicitacao salva = solicitacao(StatusSolicitacao.PENDENTE);
        salva.setInstrutorId(INSTRUTOR_ID);

        assertThrows(AcessoNegadoException.class, () -> service.notificarNovaSolicitacao(salva));
        verify(notificacoes, never()).save(any());
    }

    @Test
    @DisplayName("Criar: sala inexistente lanca 404")
    void criarComSalaInexistenteFalha() {
        when(salas.findById(SALA_ID)).thenReturn(Optional.empty());

        assertThrows(conecta.demo.exception.RecursoNaoEncontradoException.class,
                () -> service.criar(request(UNIDADE_OK)));
    }

    @Test
    @DisplayName("Listar: COORDENADOR sem filtros usa a propria unidade, nunca findAll()")
    void listarSemFiltroUsaUnidadeDoCoordenador() {
        when(solicitacoes.findByUnidadeId(UNIDADE_OK)).thenReturn(List.of());

        assertEquals(List.of(), service.listar(null, null));
        verify(solicitacoes).findByUnidadeId(UNIDADE_OK);
        verify(solicitacoes, never()).findAll();
    }

    @Test
    @DisplayName("Listar: com unidadeId usa findByUnidadeId")
    void listarComUnidadeUsaFindByUnidadeId() {
        when(solicitacoes.findByUnidadeId(UNIDADE_OK)).thenReturn(List.of());

        service.listar(UNIDADE_OK, null);

        verify(solicitacoes).findByUnidadeId(UNIDADE_OK);
    }

    @Test
    @DisplayName("Listar: COORDENADOR com instrutorId combina unidade e instrutor")
    void listarComInstrutorCombinaUnidadeEInstrutor() {
        when(solicitacoes.findByUnidadeIdAndInstrutorId(UNIDADE_OK, INSTRUTOR_ID)).thenReturn(List.of());

        service.listar(null, INSTRUTOR_ID);

        verify(solicitacoes).findByUnidadeIdAndInstrutorId(UNIDADE_OK, INSTRUTOR_ID);
        verify(solicitacoes, never()).findByInstrutorId(INSTRUTOR_ID);
        verify(solicitacoes, never()).findAll();
    }

    @Test
    @DisplayName("Listar: ADMIN consulta duas unidades e filtra por instrutor")
    void listarAdminGlobalEFiltraPorInstrutor() {
        Usuario admin = usuarioAutenticado(98L, Perfil.ADMIN, 2L);
        stubUsuarioAutenticado(admin);
        autenticar(admin.getId(), "ROLE_ADMIN");
        Solicitacao unidade1 = solicitacao(StatusSolicitacao.PENDENTE);
        Solicitacao unidade2 = solicitacao(StatusSolicitacao.PENDENTE);
        unidade2.setId(31L);
        unidade2.setUnidadeId(2L);
        when(solicitacoes.findAll()).thenReturn(List.of(unidade1, unidade2));
        when(solicitacoes.findByInstrutorId(INSTRUTOR_ID)).thenReturn(List.of(unidade1));
        when(solicitacoes.findByUnidadeId(2L)).thenReturn(List.of(unidade2));

        assertEquals(List.of(unidade1, unidade2), service.listar(null, null));
        verify(solicitacoes).findAll();
        assertEquals(List.of(unidade1), service.listar(null, INSTRUTOR_ID));
        assertEquals(List.of(unidade2), service.listar(2L, null));
    }

    @Test
    @DisplayName("Listar: COORDENADOR e RECEPCAO ficam restritos a propria unidade")
    void listarCoordenadorERecepcaoRestritosAUnidade() {
        for (Perfil perfil : List.of(Perfil.COORDENADOR, Perfil.RECEPCAO)) {
            clearInvocations(solicitacoes);
            Usuario usuario = usuarioAutenticado(AUTENTICADO_ID, perfil, UNIDADE_OK);
            stubUsuarioAutenticado(usuario);
            autenticar(usuario.getId(), "ROLE_" + perfil.name());
            Solicitacao solicitacao = solicitacao(StatusSolicitacao.PENDENTE);
            when(solicitacoes.findByUnidadeId(UNIDADE_OK)).thenReturn(List.of(solicitacao));
            when(solicitacoes.findByUnidadeIdAndInstrutorId(UNIDADE_OK, INSTRUTOR_ID))
                    .thenReturn(List.of(solicitacao));

            assertEquals(List.of(solicitacao), service.listar(null, null));
            assertEquals(List.of(solicitacao), service.listar(UNIDADE_OK, null));
            assertEquals(List.of(solicitacao), service.listar(null, INSTRUTOR_ID));
            assertThrows(AcessoNegadoException.class, () -> service.listar(2L, null));
            assertThrows(AcessoNegadoException.class, () -> service.listar(999L, null));

            verify(solicitacoes, times(2)).findByUnidadeId(UNIDADE_OK);
            verify(solicitacoes).findByUnidadeIdAndInstrutorId(UNIDADE_OK, INSTRUTOR_ID);
            verify(solicitacoes, never()).findAll();
            verify(solicitacoes, never()).findByInstrutorId(INSTRUTOR_ID);
        }
    }

    @Test
    @DisplayName("Listar: INSTRUTOR ve somente as proprias solicitacoes")
    void listarInstrutorSomenteProprias() {
        Usuario instrutor = usuarioAutenticado(INSTRUTOR_ID, Perfil.INSTRUTOR, UNIDADE_OK);
        stubUsuarioAutenticado(instrutor);
        autenticar(instrutor.getId(), "ROLE_INSTRUTOR");
        Solicitacao propria = solicitacao(StatusSolicitacao.PENDENTE);
        when(solicitacoes.findByUnidadeIdAndInstrutorId(UNIDADE_OK, INSTRUTOR_ID))
                .thenReturn(List.of(propria));

        assertEquals(List.of(propria), service.listar(null, null));
        assertEquals(List.of(propria), service.listar(UNIDADE_OK, INSTRUTOR_ID));
        assertThrows(AcessoNegadoException.class, () -> service.listar(null, 21L));
        assertThrows(AcessoNegadoException.class, () -> service.listar(2L, null));
        assertThrows(AcessoNegadoException.class, () -> service.listar(2L, INSTRUTOR_ID));

        verify(solicitacoes, times(2)).findByUnidadeIdAndInstrutorId(UNIDADE_OK, INSTRUTOR_ID);
        verify(solicitacoes, never()).findAll();
        verify(solicitacoes, never()).findByUnidadeId(UNIDADE_OK);
        verify(solicitacoes, never()).findByInstrutorId(any());
    }

    @Test
    @DisplayName("Listar/buscar: nao-ADMIN sem unidade e negado sem consultar o repository")
    void naoAdminSemUnidadeNegadoNaLeitura() {
        for (Perfil perfil : List.of(Perfil.COORDENADOR, Perfil.INSTRUTOR, Perfil.RECEPCAO)) {
            clearInvocations(solicitacoes);
            Usuario usuario = usuarioAutenticado(97L, perfil, null);
            stubUsuarioAutenticado(usuario);
            autenticar(usuario.getId(), "ROLE_" + perfil.name());

            assertThrows(AcessoNegadoException.class, () -> service.listar(null, null));
            assertThrows(AcessoNegadoException.class, () -> service.listar(UNIDADE_OK, null));
            assertThrows(AcessoNegadoException.class, () -> service.listar(null, INSTRUTOR_ID));
            assertThrows(AcessoNegadoException.class, () -> service.buscar(SOLICITACAO_ID));

            verify(solicitacoes, never()).findAll();
            verify(solicitacoes, never()).findByUnidadeId(any());
            verify(solicitacoes, never()).findByInstrutorId(any());
            verify(solicitacoes, never()).findByUnidadeIdAndInstrutorId(any(), any());
            verify(solicitacoes, never()).findById(anyLong());
        }
    }

    @Test
    @DisplayName("Buscar: respeita unidade para COORDENADOR/RECEPCAO e autoria para INSTRUTOR")
    void buscarIndividualRespeitaEscopo() {
        Solicitacao propria = solicitacao(StatusSolicitacao.PENDENTE);
        Solicitacao outroInstrutor = solicitacao(StatusSolicitacao.PENDENTE);
        outroInstrutor.setId(31L);
        outroInstrutor.setInstrutorId(21L);
        Solicitacao outraUnidade = solicitacao(StatusSolicitacao.PENDENTE);
        outraUnidade.setId(32L);
        outraUnidade.setUnidadeId(2L);
        when(solicitacoes.findById(SOLICITACAO_ID)).thenReturn(Optional.of(propria));
        when(solicitacoes.findById(31L)).thenReturn(Optional.of(outroInstrutor));
        when(solicitacoes.findById(32L)).thenReturn(Optional.of(outraUnidade));
        when(solicitacoes.findById(999L)).thenReturn(Optional.empty());

        // Fixture padrao: COORDENADOR da unidade 1.
        assertEquals(SOLICITACAO_ID, service.buscar(SOLICITACAO_ID).getId());
        assertEquals(31L, service.buscar(31L).getId());
        assertThrows(AcessoNegadoException.class, () -> service.buscar(32L));
        assertThrows(conecta.demo.exception.RecursoNaoEncontradoException.class, () -> service.buscar(999L));

        Usuario recepcao = usuarioAutenticado(96L, Perfil.RECEPCAO, UNIDADE_OK);
        stubUsuarioAutenticado(recepcao);
        autenticar(recepcao.getId(), "ROLE_RECEPCAO");
        assertEquals(31L, service.buscar(31L).getId());
        assertThrows(AcessoNegadoException.class, () -> service.buscar(32L));

        Usuario instrutor = usuarioAutenticado(INSTRUTOR_ID, Perfil.INSTRUTOR, UNIDADE_OK);
        stubUsuarioAutenticado(instrutor);
        autenticar(instrutor.getId(), "ROLE_INSTRUTOR");
        assertEquals(SOLICITACAO_ID, service.buscar(SOLICITACAO_ID).getId());
        assertThrows(AcessoNegadoException.class, () -> service.buscar(31L));
        assertThrows(AcessoNegadoException.class, () -> service.buscar(32L));

        Usuario admin = usuarioAutenticado(98L, Perfil.ADMIN, 2L);
        stubUsuarioAutenticado(admin);
        autenticar(admin.getId(), "ROLE_ADMIN");
        assertEquals(32L, service.buscar(32L).getId());
    }

    @Test
    @DisplayName("Leitura: autorizacao antecede a expiracao e nao-ADMIN expira somente o escopo")
    void autorizacaoAntecedeExpiracao() {
        SolicitacaoExpiracaoService expiracao = mock(SolicitacaoExpiracaoService.class);
        SolicitacaoService serviceComExpiracao = serviceComExpiracao(expiracao);

        Usuario instrutor = usuarioAutenticado(INSTRUTOR_ID, Perfil.INSTRUTOR, UNIDADE_OK);
        stubUsuarioAutenticado(instrutor);
        autenticar(instrutor.getId(), "ROLE_INSTRUTOR");
        Solicitacao deOutro = solicitacao(StatusSolicitacao.PENDENTE);
        deOutro.setInstrutorId(21L);
        when(solicitacoes.findById(SOLICITACAO_ID)).thenReturn(Optional.of(deOutro));

        assertThrows(AcessoNegadoException.class, () -> serviceComExpiracao.buscar(SOLICITACAO_ID));
        assertThrows(AcessoNegadoException.class, () -> serviceComExpiracao.listar(null, 21L));
        verify(expiracao, never()).expirarVencidas();
        verify(expiracao, never()).expirarSeVencida(any());

        Usuario coordenador = usuarioAutenticado(AUTENTICADO_ID, Perfil.COORDENADOR, UNIDADE_OK);
        stubUsuarioAutenticado(coordenador);
        autenticar(coordenador.getId(), "ROLE_COORDENADOR");
        Solicitacao escopada = solicitacao(StatusSolicitacao.PENDENTE);
        when(solicitacoes.findByUnidadeId(UNIDADE_OK)).thenReturn(List.of(escopada));
        serviceComExpiracao.listar(null, null);
        verify(expiracao, times(1)).expirarSeVencida(escopada);
        verify(expiracao, never()).expirarVencidas();

        clearInvocations(expiracao);
        Usuario admin = usuarioAutenticado(98L, Perfil.ADMIN, UNIDADE_OK);
        stubUsuarioAutenticado(admin);
        autenticar(admin.getId(), "ROLE_ADMIN");
        when(solicitacoes.findAll()).thenReturn(List.of(escopada));
        serviceComExpiracao.listar(null, null);
        verify(expiracao, times(1)).expirarVencidas();
        verify(expiracao, never()).expirarSeVencida(any());
    }

    private SolicitacaoService serviceComExpiracao(SolicitacaoExpiracaoService expiracao) {
        return new SolicitacaoService(solicitacoes, salas, usuarios, reservas, notificacoes,
                null, turmas, null, temporalAt("2026-08-01T09:00"), expiracao, new UsuarioAtual(usuarios));
    }

    @Test
    @DisplayName("Responder: solicitacao ja respondida lanca 409")
    void responderSolicitacaoJaRespondidaFalha() {
        Solicitacao pendente = solicitacao(StatusSolicitacao.APROVADA);
        when(solicitacoes.findById(SOLICITACAO_ID)).thenReturn(Optional.of(pendente));

        assertThrows(RegraDeNegocioException.class,
                () -> service.responder(SOLICITACAO_ID, new RespostaSolicitacaoRequest("aprovar", "ok")));
        verify(solicitacoes, never()).save(any());
    }

    @Test
    void cancelarSolicitacaoPendentePreservaRegistroERegistraTransicao() {
        Solicitacao pendente = solicitacao(StatusSolicitacao.PENDENTE);
        when(solicitacoes.findByIdForUpdate(SOLICITACAO_ID)).thenReturn(Optional.of(pendente));
        when(solicitacoes.save(any(Solicitacao.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(notificacoes.findAll()).thenReturn(java.util.List.of());

        Solicitacao resultado = service.cancelar(SOLICITACAO_ID, "Solicitação duplicada da solicitação #29");

        assertEquals(StatusSolicitacao.CANCELADA, resultado.getStatus());
        assertEquals("COORDENADOR", resultado.getOrigemStatus());
        assertEquals("Solicitação duplicada da solicitação #29", resultado.getMotivoStatus());
        assertEquals("Solicitação duplicada da solicitação #29", resultado.getResposta());
        org.junit.jupiter.api.Assertions.assertNotNull(resultado.getRespondidaEm());
        verify(solicitacoes).save(pendente);
    }

    @Test
    void aprovarSolicitacaoExpiradaFalhaSemCriarReserva() {
        Solicitacao expirada = solicitacao(StatusSolicitacao.EXPIRADA);
        when(solicitacoes.findById(SOLICITACAO_ID)).thenReturn(java.util.Optional.of(expirada));

        assertThrows(RegraDeNegocioException.class,
                () -> service.responder(SOLICITACAO_ID, new RespostaSolicitacaoRequest("aprovar", null)));
        verify(reservas, never()).criar(any());
    }

    @Test
    @DisplayName("Responder: decisao fora de aprovar/recusar lanca 409")
    void responderComDecisaoInvalidaFalha() {
        when(solicitacoes.findById(SOLICITACAO_ID)).thenReturn(Optional.of(solicitacao(StatusSolicitacao.PENDENTE)));

        assertThrows(RegraDeNegocioException.class,
                () -> service.responder(SOLICITACAO_ID, new RespostaSolicitacaoRequest("talvez", null)));
    }

    @Test
    @DisplayName("Responder: aprovar sem turnos lanca 409")
    void responderAprovarSemTurnosFalha() {
        Solicitacao semTurnos = solicitacao(StatusSolicitacao.PENDENTE);
        semTurnos.setTurnos(Set.of());
        when(solicitacoes.findById(SOLICITACAO_ID)).thenReturn(Optional.of(semTurnos));

        assertThrows(RegraDeNegocioException.class,
                () -> service.responder(SOLICITACAO_ID, new RespostaSolicitacaoRequest("aprovar", null)));
        verify(reservas, never()).criar(any());
    }

    @Test
    @DisplayName("Responder: aprovar com turnos cria uma reserva por turno")
    void responderAprovarCriaReservaPorTurno() {
        Solicitacao pendente = solicitacao(StatusSolicitacao.PENDENTE);
        pendente.setTurnos(Set.of("Matutino", "Vespertino"));
        when(solicitacoes.findById(SOLICITACAO_ID)).thenReturn(Optional.of(pendente));
        when(notificacoes.findAll()).thenReturn(List.of());

        service.responder(SOLICITACAO_ID, new RespostaSolicitacaoRequest("aprovar", "Aprovada"));

        verify(reservas, org.mockito.Mockito.times(2)).criar(any());
        assertEquals(StatusSolicitacao.APROVADA, pendente.getStatus());
    }

    @Test
    @DisplayName("Responder: aprovacao revalida turno que venceu enquanto aguardava")
    void responderAprovarTurnoVencidoFalha() {
        Solicitacao vencida = solicitacao(StatusSolicitacao.PENDENTE);
        vencida.setData(java.time.LocalDate.of(2026, 8, 1));
        vencida.setDataInicio(java.time.LocalDate.of(2026, 8, 1));
        vencida.setDataFim(java.time.LocalDate.of(2026, 8, 1));
        when(solicitacoes.findById(SOLICITACAO_ID)).thenReturn(Optional.of(vencida));
        service = new SolicitacaoService(solicitacoes, salas, usuarios, reservas, notificacoes,
                null, null, null, temporalAt("2026-08-01T12:00"));

        assertThrows(RegraDeNegocioException.class,
                () -> service.responder(SOLICITACAO_ID, new RespostaSolicitacaoRequest("aprovar", null)));
        verify(reservas, never()).criar(any());
        assertEquals(StatusSolicitacao.PENDENTE, vencida.getStatus());
    }

    @Test
    @DisplayName("Responder: aprovacao mantem a compatibilidade entre turma e turnos")
    void responderAprovarTurnoIncompativelFalha() {
        Solicitacao pendente = solicitacao(StatusSolicitacao.PENDENTE);
        pendente.setTurmaId(40L);
        pendente.setTurnos(Set.of("Matutino", "Vespertino"));
        when(solicitacoes.findById(SOLICITACAO_ID)).thenReturn(Optional.of(pendente));
        when(turmas.findById(40L)).thenReturn(Optional.of(turmaDaUnidade("Matutino", UNIDADE_OK)));

        assertThrows(RegraDeNegocioException.class,
                () -> service.responder(SOLICITACAO_ID, new RespostaSolicitacaoRequest("aprovar", null)));
        verify(reservas, never()).criar(any());
        verify(solicitacoes, never()).save(any());
    }

    @Test
    @DisplayName("Responder: recusar nao cria reserva nem altera turnos")
    void responderRecusarNaoCriaReserva() {
        Solicitacao pendente = solicitacao(StatusSolicitacao.PENDENTE);
        when(solicitacoes.findById(SOLICITACAO_ID)).thenReturn(Optional.of(pendente));
        when(notificacoes.findAll()).thenReturn(List.of());

        service.responder(SOLICITACAO_ID, new RespostaSolicitacaoRequest("recusar", "Indisponivel"));

        verify(reservas, never()).criar(any());
        assertEquals(StatusSolicitacao.RECUSADA, pendente.getStatus());
    }

    @Test
    @DisplayName("Responder: grava notificacao para o instrutor")
    void responderGravaNotificacao() {
        Solicitacao pendente = solicitacao(StatusSolicitacao.PENDENTE);
        when(solicitacoes.findById(SOLICITACAO_ID)).thenReturn(Optional.of(pendente));
        when(notificacoes.findAll()).thenReturn(List.of());

        service.responder(SOLICITACAO_ID, new RespostaSolicitacaoRequest("recusar", "Sala ocupada"));

        org.mockito.ArgumentCaptor<Notificacao> captor = org.mockito.ArgumentCaptor.forClass(Notificacao.class);
        verify(notificacoes).save(captor.capture());
        assertEquals(INSTRUTOR_ID, captor.getValue().getParaId());
        assertEquals("instrutor", captor.getValue().getParaPerfil());
    }

    @Test
    @DisplayName("Responder: sem identidade autenticada nega a operacao")
    void responderSemIdentidadeNegaOperacao() {
        SecurityContextHolder.clearContext();
        Solicitacao pendente = solicitacao(StatusSolicitacao.PENDENTE);
        when(solicitacoes.findById(SOLICITACAO_ID)).thenReturn(Optional.of(pendente));

        assertThrows(AcessoNegadoException.class,
                () -> service.responder(SOLICITACAO_ID, new RespostaSolicitacaoRequest("recusar", "x")));
        verify(solicitacoes, never()).save(any());
        verify(reservas, never()).criar(any());
    }

    @Test
    @DisplayName("Responder: usuario autenticado inexistente nega a operacao")
    void responderComUsuarioInexistenteNegaOperacao() {
        Long usuarioId = 999999L;
        lenient().when(usuarios.findById(usuarioId)).thenReturn(Optional.empty());
        autenticar(usuarioId, "ROLE_COORDENADOR");
        Solicitacao pendente = solicitacao(StatusSolicitacao.PENDENTE);
        when(solicitacoes.findById(SOLICITACAO_ID)).thenReturn(Optional.of(pendente));

        assertThrows(AcessoNegadoException.class,
                () -> service.responder(SOLICITACAO_ID, new RespostaSolicitacaoRequest("recusar", "x")));
        verify(solicitacoes, never()).save(any());
        verify(reservas, never()).criar(any());
    }

    @Test
    @DisplayName("Responder: ADMIN valido mantem acesso global")
    void responderAdminValidoMantemAcessoGlobal() {
        Usuario admin = usuarioAutenticado(98L, Perfil.ADMIN, 2L);
        stubUsuarioAutenticado(admin);
        autenticar(admin.getId(), "ROLE_ADMIN");
        Solicitacao pendente = solicitacao(StatusSolicitacao.PENDENTE);
        pendente.setUnidadeId(99L);
        when(solicitacoes.findById(SOLICITACAO_ID)).thenReturn(Optional.of(pendente));
        when(solicitacoes.save(any(Solicitacao.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(notificacoes.findAll()).thenReturn(List.of());

        service.responder(SOLICITACAO_ID, new RespostaSolicitacaoRequest("recusar", "x"));

        assertEquals(StatusSolicitacao.RECUSADA, pendente.getStatus());
        verify(solicitacoes).save(pendente);
    }

    @Test
    @DisplayName("Responder: COORDENADOR sem unidade nega a operacao")
    void responderCoordenadorSemUnidadeNegaOperacao() {
        Usuario coordenador = usuarioAutenticado(97L, Perfil.COORDENADOR, null);
        stubUsuarioAutenticado(coordenador);
        autenticar(coordenador.getId(), "ROLE_COORDENADOR");
        Solicitacao pendente = solicitacao(StatusSolicitacao.PENDENTE);
        when(solicitacoes.findById(SOLICITACAO_ID)).thenReturn(Optional.of(pendente));

        assertThrows(AcessoNegadoException.class,
                () -> service.responder(SOLICITACAO_ID, new RespostaSolicitacaoRequest("recusar", "x")));
        verify(solicitacoes, never()).save(any());
        verify(reservas, never()).criar(any());
    }

    @Test
    @DisplayName("Responder: perfil ausente no banco nega a operacao")
    void responderComPerfilAusenteNegaOperacao() {
        Usuario semPerfil = usuarioAutenticado(96L, null, UNIDADE_OK);
        stubUsuarioAutenticado(semPerfil);
        autenticar(semPerfil.getId(), "ROLE_COORDENADOR");
        Solicitacao pendente = solicitacao(StatusSolicitacao.PENDENTE);
        when(solicitacoes.findById(SOLICITACAO_ID)).thenReturn(Optional.of(pendente));

        assertThrows(AcessoNegadoException.class,
                () -> service.responder(SOLICITACAO_ID, new RespostaSolicitacaoRequest("recusar", "x")));
        verify(solicitacoes, never()).save(any());
        verify(reservas, never()).criar(any());
    }

    private void autenticar(Long userId, String authority) {
        var autenticacao = new TestingAuthenticationToken(
                "autenticado@senac.test", "n/a", authority);
        autenticacao.setDetails(Map.of("userId", userId));
        SecurityContextHolder.getContext().setAuthentication(autenticacao);
    }

    private Usuario usuarioAutenticado(Long id, Perfil perfil, Long unidadeId) {
        Usuario usuario = new Usuario();
        usuario.setId(id);
        usuario.setNome("Usuario autenticado");
        usuario.setEmail("autenticado." + id + "@senac.test");
        usuario.setSenha("$2a$10$hash");
        usuario.setPerfil(perfil);
        usuario.setUnidadeId(unidadeId);
        return usuario;
    }

    private void stubUsuarioAutenticado(Usuario usuario) {
        lenient().when(usuarios.findById(usuario.getId()))
                .thenReturn(Optional.of(usuario));
    }

    private Solicitacao solicitacao(StatusSolicitacao status) {
        Solicitacao s = new Solicitacao();
        s.setId(SOLICITACAO_ID);
        s.setSalaId(SALA_ID);
        s.setInstrutorId(INSTRUTOR_ID);
        s.setUnidadeId(UNIDADE_OK);
        s.setData(java.time.LocalDate.of(2026, 9, 1));
        s.setDataInicio(java.time.LocalDate.of(2026, 9, 1));
        s.setDataFim(java.time.LocalDate.of(2026, 9, 1));
        s.setStatus(status);
        s.setTurnos(Set.of("Matutino"));
        return s;
    }

    private SolicitacaoRequest requestComTurma(Long turmaId, Set<String> turnos) {
        SolicitacaoRequest base = request(UNIDADE_OK);
        return new SolicitacaoRequest(
                base.salaId(), base.instrutorId(), turmaId, turnos, base.data(),
                base.dataInicio(), base.dataFim(), base.diasSemana(), base.datasEspecificas(),
                base.horaInicio(), base.horaFim(), base.modo(), base.turno(), base.motivo(),
                base.unidadeId());
    }

    private conecta.demo.model.Turma turmaDaUnidade(String turno, Long unidadeId) {
        conecta.demo.model.Turma turma = new conecta.demo.model.Turma();
        turma.setId(40L);
        turma.setNome("Turma de teste");
        turma.setCodigo("T-TESTE");
        turma.setCurso("Curso de teste");
        turma.setTurno(turno);
        turma.setUnidadeId(unidadeId);
        return turma;
    }
}
