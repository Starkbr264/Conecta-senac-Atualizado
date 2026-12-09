package conecta.demo.controller;

import conecta.demo.dto.HistoricoChaveResponse;
import conecta.demo.model.Chave;
import conecta.demo.service.ChaveService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/chaves")
public class ChaveController {

    private final ChaveService service;

    public ChaveController(ChaveService service) {
        this.service = service;
    }

    @GetMapping
    public List<Chave> listar(@RequestParam(required = false) Long unidadeId) {
        return service.listar(unidadeId);
    }

    @GetMapping("/historico")
    public List<HistoricoChaveResponse> listarHistorico(
            @RequestParam(required = false) Long unidadeId,
            @RequestParam(required = false) Long chaveId) {
        return service.listarHistorico(unidadeId, chaveId);
    }

    @GetMapping("/{id}")
    public Chave buscar(@PathVariable Long id) {
        return service.buscar(id);
    }

    @GetMapping("/{id}/historico")
    public List<HistoricoChaveResponse> listarHistoricoPorChave(@PathVariable Long id) {
        return service.listarHistorico(null, id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Chave criar(@Valid @RequestBody Chave chave) {
        return service.criar(chave);
    }

    @PostMapping("/{id}/retirada")
    public Chave retirar(@PathVariable Long id, @Valid @RequestBody RetiradaRequest request) {
        return service.retirar(id, request.instrutorId(), request.operadorRecepcao(), request.observacao());
    }

    @PostMapping("/{id}/devolucao")
    public Chave devolver(@PathVariable Long id, @RequestBody(required = false) DevolucaoRequest request) {
        String operador = request == null ? null : request.operadorRecepcao();
        String observacao = request == null ? null : request.observacao();
        return service.devolver(id, operador, observacao);
    }

    public record RetiradaRequest(
            @NotNull Long instrutorId,
            String operadorRecepcao,
            String observacao
    ) { }

    public record DevolucaoRequest(
            String operadorRecepcao,
            String observacao
    ) { }

}
