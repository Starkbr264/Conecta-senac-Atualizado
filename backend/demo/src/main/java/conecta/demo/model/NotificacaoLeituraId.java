package conecta.demo.model;

import java.io.Serializable;
import java.util.Objects;

/** Chave composta da leitura individual de uma notificacao. */
public class NotificacaoLeituraId implements Serializable {

    private Long notificacaoId;
    private Long usuarioId;

    public NotificacaoLeituraId() {
    }

    public NotificacaoLeituraId(Long notificacaoId, Long usuarioId) {
        this.notificacaoId = notificacaoId;
        this.usuarioId = usuarioId;
    }

    public Long getNotificacaoId() {
        return notificacaoId;
    }

    public Long getUsuarioId() {
        return usuarioId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof NotificacaoLeituraId other)) return false;
        return Objects.equals(notificacaoId, other.notificacaoId)
                && Objects.equals(usuarioId, other.usuarioId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(notificacaoId, usuarioId);
    }
}
