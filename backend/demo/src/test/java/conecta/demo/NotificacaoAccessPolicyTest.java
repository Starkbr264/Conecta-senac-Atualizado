package conecta.demo;

import conecta.demo.model.Notificacao;
import conecta.demo.model.Perfil;
import conecta.demo.model.Usuario;
import conecta.demo.service.NotificacaoAccessPolicy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NotificacaoAccessPolicyTest {

    private final NotificacaoAccessPolicy policy = new NotificacaoAccessPolicy();

    @Test
    void destinatarioDiretoNaoFazFallbackParaPerfil() {
        Usuario instrutor = usuario(13L, Perfil.INSTRUTOR, 1001L);
        Notificacao paraOutroInstrutor = notificacao(99L, null, 14L, 1001L);

        assertFalse(policy.podeVisualizar(instrutor, paraOutroInstrutor));
        assertFalse(policy.podeMarcarComoLida(instrutor, paraOutroInstrutor));
    }

    @Test
    void notificacaoPorPerfilExigeMesmaUnidade() {
        Usuario instrutor = usuario(13L, Perfil.INSTRUTOR, 1001L);
        Notificacao mesmaUnidade = notificacao(99L, "instrutor", null, 1001L);
        Notificacao outraUnidade = notificacao(100L, "instrutor", null, 1002L);

        assertTrue(policy.podeVisualizar(instrutor, mesmaUnidade));
        assertTrue(policy.podeMarcarComoLida(instrutor, mesmaUnidade));
        assertFalse(policy.podeVisualizar(instrutor, outraUnidade));
    }

    @Test
    void adminVisualizaMasNaoMarcaLeituraDeTerceiro() {
        Usuario admin = usuario(1L, Perfil.ADMIN, 1001L);
        Notificacao paraInstrutor = notificacao(99L, "instrutor", 13L, 1001L);

        assertTrue(policy.podeVisualizar(admin, paraInstrutor));
        assertFalse(policy.podeMarcarComoLida(admin, paraInstrutor));
    }

    private Usuario usuario(Long id, Perfil perfil, Long unidadeId) {
        Usuario usuario = new Usuario();
        usuario.setId(id);
        usuario.setPerfil(perfil);
        usuario.setUnidadeId(unidadeId);
        return usuario;
    }

    private Notificacao notificacao(Long id, String paraPerfil, Long paraId, Long unidadeId) {
        Notificacao notificacao = new Notificacao();
        notificacao.setId(id);
        notificacao.setTipo("info");
        notificacao.setTitulo("Aviso");
        notificacao.setMsg("Mensagem");
        notificacao.setParaPerfil(paraPerfil);
        notificacao.setParaId(paraId);
        notificacao.setUnidadeId(unidadeId);
        return notificacao;
    }
}
