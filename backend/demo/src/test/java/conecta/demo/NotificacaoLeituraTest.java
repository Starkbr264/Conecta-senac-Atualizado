package conecta.demo;

import static org.junit.jupiter.api.Assertions.assertEquals;

import conecta.demo.model.NotificacaoLeitura;
import conecta.demo.model.NotificacaoLeituraId;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class NotificacaoLeituraTest {

    @Test
    void chaveIdentificaNotificacaoEUsuarioELeituraPreservaData() {
        Instant lidaEm = Instant.parse("2026-11-28T15:00:00Z");
        NotificacaoLeitura leitura = new NotificacaoLeitura(25L, 7L, lidaEm);

        assertEquals(new NotificacaoLeituraId(25L, 7L), leitura.getId());
        assertEquals(25L, leitura.getNotificacaoId());
        assertEquals(7L, leitura.getUsuarioId());
        assertEquals(lidaEm, leitura.getLidaEm());
    }
}
