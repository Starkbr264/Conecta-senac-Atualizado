package conecta.demo;

import conecta.demo.controller.SalaController;
import conecta.demo.dto.SalaStatusResponse;
import conecta.demo.exception.AcessoNegadoException;
import conecta.demo.exception.ApiExceptionHandler;
import conecta.demo.exception.RegraDeNegocioException;
import conecta.demo.model.Sala;
import conecta.demo.service.SalaService;
import conecta.demo.service.SalaStatusService;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Camada HTTP de {@link SalaController} — 201 na criacao e 403 quando o usuario
 * pertence a outra unidade.
 *
 * <p>Usa {@link MockMvcBuilders#standaloneSetup}: o MockMvc completo (status,
 * body e mapeamento de excecoes via {@code ApiExceptionHandler}) sem subir o
 * contexto do Spring nem tocar o banco.</p>
 */
@ExtendWith(MockitoExtension.class)
class SalaControllerTest {

    private static final String CORPO_SALA =
            "{\"nome\":\"Laboratorio 1\",\"tipo\":\"Laboratorio\",\"capacidade\":25,"
            + "\"andar\":\"Terreo\",\"bloco\":\"A\",\"unidadeId\":1}";

    @Mock
    private SalaService service;

    @Mock
    private SalaStatusService statusService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new SalaController(service, statusService))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("GET /api/salas/status mantem o contrato consumido pelo Web")
    void statusMantemContratoHttp() throws Exception {
        SalaStatusResponse resposta = new SalaStatusResponse(
                5001L, "Lab Informatica 01", "livre", null, null, null, null, "livre");
        when(statusService.listar(
                eq(1L),
                eq(LocalDate.of(2026, 1, 10)),
                eq(LocalDate.of(2026, 1, 10)),
                eq("08:00"),
                eq("10:00"),
                eq("Matutino"))).thenReturn(List.of(resposta));

        mockMvc.perform(get("/api/salas/status")
                        .param("unidadeId", "1")
                        .param("inicio", "2026-01-10")
                        .param("fim", "2026-01-10")
                        .param("horaInicio", "08:00")
                        .param("horaFim", "10:00")
                        .param("turno", "Matutino"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(5001))
                .andExpect(jsonPath("$[0].nome").value("Lab Informatica 01"))
                .andExpect(jsonPath("$[0].status").value("livre"))
                .andExpect(jsonPath("$[0].statusAtual").value("livre"));

        verify(statusService).listar(
                eq(1L),
                eq(LocalDate.of(2026, 1, 10)),
                eq(LocalDate.of(2026, 1, 10)),
                eq("08:00"),
                eq("10:00"),
                eq("Matutino"));
    }

    @Test
    @DisplayName("GET /api/salas/status negado pelo service responde 403")
    void statusNegadoResponde403() throws Exception {
        when(statusService.listar(any(), any(), any(), any(), any(), any()))
                .thenThrow(new AcessoNegadoException("Acesso negado a outra unidade"));

        mockMvc.perform(get("/api/salas/status").param("unidadeId", "2"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /api/salas valido responde 201")
    void criarResponde201() throws Exception {
        Sala salva = new Sala();
        salva.setId(1L);
        when(service.criar(any(Sala.class))).thenReturn(salva);

        mockMvc.perform(post("/api/salas")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CORPO_SALA))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("POST /api/salas com unidade inexistente responde 409")
    void criarComUnidadeInexistenteResponde409() throws Exception {
        when(service.criar(any(Sala.class)))
                .thenThrow(new RegraDeNegocioException("Unidade informada nao existe"));

        mockMvc.perform(post("/api/salas")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CORPO_SALA))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("PUT /api/salas/{id} do usuario da mesma unidade responde 200")
    void atualizarMesmaUnidadeResponde200() throws Exception {
        Sala salva = new Sala();
        salva.setId(1L);
        when(service.atualizar(anyLong(), any(Sala.class))).thenReturn(salva);

        mockMvc.perform(put("/api/salas/1")
                        .header("X-Usuario-Id", "999")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CORPO_SALA))
                .andExpect(status().isOk());
        verify(service).atualizar(anyLong(), any(Sala.class));
    }

    @Test
    @DisplayName("PUT /api/salas/{id} de outra unidade responde 403")
    void atualizarOutraUnidadeResponde403() throws Exception {
        when(service.atualizar(anyLong(), any(Sala.class)))
                .thenThrow(new AcessoNegadoException("Nao e possivel atualizar salas de outras unidades"));

        mockMvc.perform(put("/api/salas/1")
                        .header("X-Usuario-Id", "999")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CORPO_SALA))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("PUT /api/salas/{id} delega a identidade autenticada do backend")
    void atualizarSemUsuarioResponde403() throws Exception {
        when(service.atualizar(anyLong(), any(Sala.class)))
                .thenThrow(new AcessoNegadoException("Identificacao do usuario e obrigatoria para alterar sala"));

        mockMvc.perform(put("/api/salas/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CORPO_SALA))
                .andExpect(status().isForbidden());
    }
}
