package conecta.demo.dto;

import java.time.Instant;

public record HistoricoChaveResponse(
        Long id,
        Long chaveId,
        String chaveCodigo,
        Long salaId,
        String salaNome,
        Long unidadeId,
        String acao,
        String statusAnterior,
        String statusNovo,
        Long instrutorId,
        String instrutorNome,
        String operadorRecepcao,
        String observacao,
        Instant dataHora
) { }
