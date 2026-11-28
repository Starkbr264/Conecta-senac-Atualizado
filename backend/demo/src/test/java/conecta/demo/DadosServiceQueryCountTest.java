package conecta.demo;

import conecta.demo.model.Reserva;
import conecta.demo.model.Sala;
import conecta.demo.model.Solicitacao;
import conecta.demo.model.SolicitacaoDataExpirada;
import conecta.demo.model.Perfil;
import conecta.demo.model.Usuario;
import conecta.demo.service.DadosService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "spring.flyway.enabled=false",
        "JWT_SECRET=teste-seguro-com-pelo-menos-32-caracteres-123456"
})
@Import(DadosService.class)
@Transactional
class DadosServiceQueryCountTest {

    private static final long UNIDADE_LOCAL = 1001L;
    private static final long UNIDADE_FORA = 1002L;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private DadosService dadosService;

    private Statistics statistics;

    @BeforeEach
    void prepararEstatisticas() {
        SessionFactory sessionFactory = entityManager.getEntityManagerFactory()
                .unwrap(SessionFactory.class);
        statistics = sessionFactory.getStatistics();
        statistics.clear();
    }

    @Test
    void snapshotNaoCriaConsultaPorEntidadeNasColecoesEager() {
        persistirFixture(4, UNIDADE_LOCAL);
        persistirFixture(2, UNIDADE_FORA);
        entityManager.flush();
        entityManager.clear();
        statistics.clear();

        Map<String, Object> snapshot = dadosService.banco(usuarioAdmin());
        long consultas = statistics.getPrepareStatementCount();
        System.out.println("QUERY_COUNT_AFTER_SUBSELECT=" + consultas);

        assertEquals(Set.of(
                "usuarios", "unidades", "salas", "turmas",
                "reservas", "chaves", "notificacoes", "solicitacoes"
        ), snapshot.keySet());
        assertEquals(6, ((List<?>) snapshot.get("salas")).size());
        assertEquals(6, ((List<?>) snapshot.get("reservas")).size());
        assertEquals(6, ((List<?>) snapshot.get("solicitacoes")).size());
        Solicitacao solicitacao = ((List<?>) snapshot.get("solicitacoes")).stream()
                .map(Solicitacao.class::cast)
                .filter(item -> item.getId().equals(UNIDADE_LOCAL * 10))
                .findFirst()
                .orElseThrow();
        assertEquals(1, solicitacao.getDatasExpiradas().size());
        assertEquals(LocalDate.of(2026, 1, 1), solicitacao.getDatasExpiradas().get(0).getData());
        assertEquals("auditoria", solicitacao.getDatasExpiradas().get(0).getOrigem());
        assertTrue(consultas <= 20,
                () -> "snapshot executou " + consultas
                        + " consultas; colecoes EAGER nao devem crescer por entidade");
    }

    @Test
    void consultasNaoCrescemLinearmenteQuandoAumentaQuantidadeDeEntidades() {
        persistirFixture(1, UNIDADE_LOCAL);
        entityManager.flush();
        entityManager.clear();
        long consultasPequena = medirSnapshot();

        persistirFixture(5, 1003L);
        entityManager.flush();
        entityManager.clear();
        long consultasGrande = medirSnapshot();
        System.out.println("QUERY_COUNT_SCALING=" + consultasPequena + "->" + consultasGrande);

        assertTrue(consultasGrande <= consultasPequena + 5,
                () -> "consultas cresceram de " + consultasPequena + " para "
                        + consultasGrande + " ao adicionar entidades");
    }

    @Test
    void snapshotEscopadoPreservaIsolamentoPorUnidade() {
        persistirFixture(2, UNIDADE_LOCAL);
        persistirFixture(2, UNIDADE_FORA);
        entityManager.flush();
        entityManager.clear();
        statistics.clear();

        var usuario = new conecta.demo.model.Usuario();
        usuario.setId(9001L);
        usuario.setNome("Coordenador local");
        usuario.setEmail("coordenador.local@edu.df.senac.br");
        usuario.setSenha("hash");
        usuario.setPerfil(conecta.demo.model.Perfil.COORDENADOR);
        usuario.setUnidadeId(UNIDADE_LOCAL);

        Map<String, Object> snapshot = dadosService.banco(usuario);
        long consultas = statistics.getPrepareStatementCount();
        System.out.println("QUERY_COUNT_COORDENADOR=" + consultas);

        assertEquals(Set.of(
                "usuarios", "unidades", "salas", "turmas",
                "reservas", "chaves", "notificacoes", "solicitacoes"
        ), snapshot.keySet());
        assertEquals(2, ((List<?>) snapshot.get("salas")).size());
        assertEquals(2, ((List<?>) snapshot.get("reservas")).size());
        assertEquals(2, ((List<?>) snapshot.get("solicitacoes")).size());
        assertTrue(((List<?>) snapshot.get("salas")).stream()
                .allMatch(item -> ((Sala) item).getUnidadeId().equals(UNIDADE_LOCAL)));
        assertTrue(((List<?>) snapshot.get("reservas")).stream()
                .allMatch(item -> ((Reserva) item).getUnidadeId().equals(UNIDADE_LOCAL)));
        assertTrue(((List<?>) snapshot.get("solicitacoes")).stream()
                .allMatch(item -> ((Solicitacao) item).getUnidadeId().equals(UNIDADE_LOCAL)));
    }

    private void persistirFixture(int quantidade, long unidadeId) {
        for (int i = 0; i < quantidade; i++) {
            long id = unidadeId * 10 + i;

            Sala sala = new Sala();
            sala.setId(id);
            sala.setNome("Sala " + id);
            sala.setTipo("Sala");
            sala.setCapacidade(20);
            sala.setUnidadeId(unidadeId);
            sala.setTurnosDisponiveis(List.of("MATUTINO", "VESPERTINO"));
            sala.setTurnos(List.of("MANHA"));
            entityManager.persist(sala);

            Reserva reserva = new Reserva();
            reserva.setId(id);
            reserva.setSalaId(id);
            reserva.setTurno("MATUTINO");
            reserva.setDiasSemana(java.util.Set.of("SEGUNDA"));
            reserva.setDataInicio(LocalDate.of(2026, 1, 1));
            reserva.setDataFim(LocalDate.of(2026, 12, 31));
            reserva.setUnidadeId(unidadeId);
            entityManager.persist(reserva);

            Solicitacao solicitacao = new Solicitacao();
            solicitacao.setId(id);
            solicitacao.setSalaId(id);
            solicitacao.setInstrutorId(id);
            solicitacao.setData(LocalDate.of(2026, 1, 1));
            solicitacao.setTurnos(java.util.Set.of("MATUTINO"));
            solicitacao.setDiasSemana(java.util.Set.of("SEGUNDA"));
            solicitacao.setDatasEspecificas(List.of("2026-01-01"));
            solicitacao.setDatasExpiradas(List.of(new SolicitacaoDataExpirada(
                    LocalDate.of(2026, 1, 1),
                    Instant.parse("2026-01-02T10:15:30Z"),
                    "auditoria",
                    "data expirada na fixture")));
            solicitacao.setUnidadeId(unidadeId);
            entityManager.persist(solicitacao);
        }
    }

    private long medirSnapshot() {
        statistics.clear();
        Map<String, Object> snapshot = dadosService.banco(usuarioAdmin());
        assertEquals(8, snapshot.size());
        return statistics.getPrepareStatementCount();
    }

    private Usuario usuarioAdmin() {
        var admin = new Usuario();
        admin.setId(9000L);
        admin.setNome("Administrador");
        admin.setEmail("admin.local@edu.df.senac.br");
        admin.setSenha("hash");
        admin.setPerfil(Perfil.ADMIN);
        admin.setUnidadeId(UNIDADE_LOCAL);
        return admin;
    }
}
