package conecta.demo;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("test")
@Import(conecta.demo.config.TestSecurityConfig.class)
class NotificacaoSincLeiturasProtocolTest {

    @BeforeEach
    void autenticarAdmin() {
        var autenticacao = new TestingAuthenticationToken("admin@senac.test", "n/a", "ROLE_ADMIN");
        autenticacao.setDetails(java.util.Map.of("userId", 1L));
        SecurityContextHolder.getContext().setAuthentication(autenticacao);
    }

    @AfterEach
    void limpar() {
        SecurityContextHolder.clearContext();
    }

    @Autowired
    private MockMvc mockMvc;

    private Map<String, Object> obj(Object... pares) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        for (int i = 0; i < pares.length; i += 2) m.put(pares[i].toString(), pares[i + 1]);
        return m;
    }

    private String json(Object o) throws Exception {
        return new tools.jackson.databind.ObjectMapper().writeValueAsString(o);
    }

    @Test
    void leiturasAninhadasEmCriadosSaoRejeitadas() throws Exception {
        String corpo = json(java.util.Map.of("criados", java.util.Map.of("leituras",
                List.of(obj("notificacaoId", 9001L)))));
        mockMvc.perform(post("/api/sinc")
                .contentType(MediaType.APPLICATION_JSON)
                .content(corpo))
                .andExpect(status().isBadRequest());
    }

    @Test
    void leiturasTopLevelSaoAceitas() throws Exception {
        String corpo = json(java.util.Map.of("leituras", List.of(obj("notificacaoId", 9001L)),
                "operacaoId", "teste-leituras-top-level"));
        mockMvc.perform(post("/api/sinc")
                .contentType(MediaType.APPLICATION_JSON)
                .content(corpo))
                .andExpect(status().isOk());
    }
}
