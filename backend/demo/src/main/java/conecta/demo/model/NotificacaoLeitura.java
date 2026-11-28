package conecta.demo.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Registro de leitura por usuario, independente do estado legado compartilhado
 * em {@link Notificacao#isLida()}.
 */
@Entity
@Table(name = "notificacao_leituras")
@IdClass(NotificacaoLeituraId.class)
public class NotificacaoLeitura {

    @Id
    @Column(name = "notificacao_id", nullable = false)
    private Long notificacaoId;

    @Id
    @Column(name = "usuario_id", nullable = false)
    private Long usuarioId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "notificacao_id", insertable = false, updatable = false)
    private Notificacao notificacao;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "usuario_id", insertable = false, updatable = false)
    private Usuario usuario;

    @Column(name = "lida_em", nullable = false)
    private Instant lidaEm;

    protected NotificacaoLeitura() {
    }

    public NotificacaoLeitura(Long notificacaoId, Long usuarioId, Instant lidaEm) {
        this.notificacaoId = notificacaoId;
        this.usuarioId = usuarioId;
        this.lidaEm = lidaEm;
    }

    public NotificacaoLeituraId getId() {
        return new NotificacaoLeituraId(notificacaoId, usuarioId);
    }

    public Long getNotificacaoId() {
        return notificacaoId;
    }

    public Long getUsuarioId() {
        return usuarioId;
    }

    public Notificacao getNotificacao() {
        return notificacao;
    }

    public Usuario getUsuario() {
        return usuario;
    }

    public Instant getLidaEm() {
        return lidaEm;
    }
}
