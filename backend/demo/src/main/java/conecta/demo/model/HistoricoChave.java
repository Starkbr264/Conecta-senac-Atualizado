package conecta.demo.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "historico_chaves")
public class HistoricoChave {

    @Id
    private Long id;

    @Column(name = "chave_id", nullable = false)
    private Long chaveId;

    @Column(name = "sala_id")
    private Long salaId;

    @Column(name = "unidade_id")
    private Long unidadeId;

    @Column(name = "acao", nullable = false, length = 30)
    private String acao;

    @Column(name = "status_anterior", nullable = false, length = 30)
    private String statusAnterior;

    @Column(name = "status_novo", nullable = false, length = 30)
    private String statusNovo;

    @Column(name = "instrutor_id")
    private Long instrutorId;

    @Column(name = "instrutor_nome", length = 150)
    private String instrutorNome;

    @Column(name = "operador_recepcao", length = 150)
    private String operadorRecepcao;

    @Column(name = "observacao", columnDefinition = "TEXT")
    private String observacao;

    @Column(name = "data_hora", nullable = false)
    private Instant dataHora;

    public HistoricoChave() {
    }

    public HistoricoChave(
            Long id,
            Long chaveId,
            Long salaId,
            Long unidadeId,
            String acao,
            String statusAnterior,
            String statusNovo,
            Long instrutorId,
            String instrutorNome,
            String operadorRecepcao,
            String observacao,
            Instant dataHora
    ) {
        this.id = id;
        this.chaveId = chaveId;
        this.salaId = salaId;
        this.unidadeId = unidadeId;
        this.acao = acao;
        this.statusAnterior = statusAnterior;
        this.statusNovo = statusNovo;
        this.instrutorId = instrutorId;
        this.instrutorNome = instrutorNome;
        this.operadorRecepcao = operadorRecepcao;
        this.observacao = observacao;
        this.dataHora = dataHora;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getChaveId() {
        return chaveId;
    }

    public void setChaveId(Long chaveId) {
        this.chaveId = chaveId;
    }

    public Long getSalaId() {
        return salaId;
    }

    public void setSalaId(Long salaId) {
        this.salaId = salaId;
    }

    public Long getUnidadeId() {
        return unidadeId;
    }

    public void setUnidadeId(Long unidadeId) {
        this.unidadeId = unidadeId;
    }

    public String getAcao() {
        return acao;
    }

    public void setAcao(String acao) {
        this.acao = acao;
    }

    public String getStatusAnterior() {
        return statusAnterior;
    }

    public void setStatusAnterior(String statusAnterior) {
        this.statusAnterior = statusAnterior;
    }

    public String getStatusNovo() {
        return statusNovo;
    }

    public void setStatusNovo(String statusNovo) {
        this.statusNovo = statusNovo;
    }

    public Long getInstrutorId() {
        return instrutorId;
    }

    public void setInstrutorId(Long instrutorId) {
        this.instrutorId = instrutorId;
    }

    public String getInstrutorNome() {
        return instrutorNome;
    }

    public void setInstrutorNome(String instrutorNome) {
        this.instrutorNome = instrutorNome;
    }

    public String getOperadorRecepcao() {
        return operadorRecepcao;
    }

    public void setOperadorRecepcao(String operadorRecepcao) {
        this.operadorRecepcao = operadorRecepcao;
    }

    public String getObservacao() {
        return observacao;
    }

    public void setObservacao(String observacao) {
        this.observacao = observacao;
    }

    public Instant getDataHora() {
        return dataHora;
    }

    public void setDataHora(Instant dataHora) {
        this.dataHora = dataHora;
    }
}
