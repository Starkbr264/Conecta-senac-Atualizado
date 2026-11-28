package conecta.demo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import conecta.demo.model.Notificacao;
import conecta.demo.model.Perfil;
import conecta.demo.model.Unidade;
import conecta.demo.model.Usuario;
import conecta.demo.repository.NotificacaoLeituraRepository;
import conecta.demo.repository.NotificacaoRepository;
import conecta.demo.repository.UnidadeRepository;
import conecta.demo.repository.UsuarioRepository;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
        "JWT_SECRET=teste-seguro-com-pelo-menos-32-caracteres-123456",
        "spring.datasource.url=jdbc:h2:mem:notificacao-leitura;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@ActiveProfiles("integration")
class NotificacaoLeituraRepositoryTest {

    @Autowired private NotificacaoLeituraRepository leituras;
    @Autowired private NotificacaoRepository notificacoes;
    @Autowired private UnidadeRepository unidades;
    @Autowired private UsuarioRepository usuarios;

    @BeforeEach
    void prepararFixture() {
        if (!unidades.existsById(1001L)) {
            Unidade unidade = new Unidade();
            unidade.setId(1001L);
            unidade.setNome("Unidade de teste");
            unidade.setCep("70000-000");
            unidade.setCidade("Brasilia");
            unidade.setEndereco("Endereco de teste");
            unidades.saveAndFlush(unidade);
        }
        if (!usuarios.existsById(2L)) {
            Usuario usuario = new Usuario();
            usuario.setId(2L);
            usuario.setNome("Instrutor de teste");
            usuario.setEmail("instrutor.leitura@senacdf.com");
            usuario.setSenha("hash");
            usuario.setPerfil(Perfil.INSTRUTOR);
            usuario.setUnidadeId(1001L);
            usuarios.saveAndFlush(usuario);
        }
        if (!notificacoes.existsById(9001L)) {
            Notificacao notificacao = new Notificacao();
            notificacao.setId(9001L);
            notificacao.setTipo("info");
            notificacao.setTitulo("Aviso");
            notificacao.setMsg("Mensagem");
            notificacao.setParaPerfil("instrutor");
            notificacao.setUnidadeId(1001L);
            notificacao.setLida(false);
            notificacao.setCriadaEm(Instant.now());
            notificacoes.saveAndFlush(notificacao);
        }
    }

    @Test
    @Transactional
    void inserirLeituraEhIdempotentePorNotificacaoEUsuario() {
        assertEquals(1, leituras.inserirSeAusente(9001L, 2L));
        assertEquals(0, leituras.inserirSeAusente(9001L, 2L));
        assertTrue(leituras.existsByNotificacaoIdAndUsuarioId(9001L, 2L));
    }
}
