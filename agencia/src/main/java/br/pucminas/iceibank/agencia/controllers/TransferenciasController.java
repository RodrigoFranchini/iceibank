package br.pucminas.iceibank.agencia.controllers;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import br.pucminas.iceibank.agencia.config.AgenciaProperties;
import br.pucminas.iceibank.agencia.service.BullyService;
import br.pucminas.iceibank.agencia.service.ClienteInterno;
import br.pucminas.iceibank.agencia.service.CoordenadorService;

/**
 * Qualquer agencia recebe o pedido do cliente, mas quem COORDENA o 2PC e sempre
 * a lider eleita pelo Bully. Se esta agencia nao for a lider, encaminha o pedido.
 */
@RestController
public class TransferenciasController {

    private static final long TIMEOUT_ENCAMINHAR_MS = 15000;

    private final AgenciaProperties agenciaProperties;
    private final BullyService bullyService;
    private final CoordenadorService coordenador;
    private final ClienteInterno clienteInterno;

    public TransferenciasController(AgenciaProperties agenciaProperties, BullyService bullyService,
                                     CoordenadorService coordenador, ClienteInterno clienteInterno) {
        this.agenciaProperties = agenciaProperties;
        this.bullyService = bullyService;
        this.coordenador = coordenador;
        this.clienteInterno = clienteInterno;
    }

    @PostMapping("/transferencias")
    public ResponseEntity<?> transferir(@RequestBody Map<String, Object> corpo) throws IOException {
        if (!(corpo.get("idOrigem") instanceof Integer idOrigem)
                || !(corpo.get("idDestino") instanceof Integer idDestino)
                || !(corpo.get("valor") instanceof Number valor) || valor.doubleValue() <= 0) {
            return ResponseEntity.badRequest()
                    .body(Map.of("erro", "Informe idOrigem, idDestino (inteiros) e valor (> 0)."));
        }
        if (idOrigem.equals(idDestino)) {
            return ResponseEntity.badRequest().body(Map.of("erro", "Origem e destino devem ser diferentes."));
        }

        Integer lider = bullyService.obterLiderAtual();
        if (lider == null) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("erro", "Sem líder eleito no momento. Tente novamente."));
        }
        if (lider == agenciaProperties.getId()) {
            return responder(coordenador.coordenar(idOrigem, idDestino, valor.doubleValue()));
        }

        try {
            HttpResponse<String> resposta = clienteInterno.postar(lider, "/2pc/coordenar", Map.of(
                    "idOrigem", idOrigem,
                    "idDestino", idDestino,
                    "valor", valor), TIMEOUT_ENCAMINHAR_MS);
            return ResponseEntity.status(resposta.statusCode())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(resposta.body());
        } catch (IOException excecao) {
            // A lider pode ter caido DEPOIS de iniciar a transacao: nesse caso o 2PC a
            // resolve sozinho na recuperacao, entao nao da para afirmar que nada foi aplicado.
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("erro", "Coordenador indisponível. Confira o saldo antes de tentar novamente: "
                            + "se a transação começou, o 2PC a resolve sozinho."));
        }
    }

    /** Rota interna: outra agencia pede para esta lider coordenar. */
    @PostMapping("/2pc/coordenar")
    public ResponseEntity<?> coordenarARequisicao(@RequestBody Map<String, Object> corpo) throws IOException {
        Integer lider = bullyService.obterLiderAtual();
        if (lider == null || lider != agenciaProperties.getId()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("erro", "Esta agência não é a líder."));
        }
        return responder(coordenador.coordenar(
                ((Number) corpo.get("idOrigem")).intValue(),
                ((Number) corpo.get("idDestino")).intValue(),
                ((Number) corpo.get("valor")).doubleValue()));
    }

    /** "mensagem" e "erro" sao os campos que o app e o front ja exibem. */
    private ResponseEntity<?> responder(Map<String, Object> resumo) {
        Map<String, Object> corpo = new LinkedHashMap<>(resumo);
        if (resumo.get("resultado").equals("COMMIT")) {
            corpo.put("mensagem", "Transferência concluída.");
            return ResponseEntity.ok(corpo);
        }
        List<?> motivos = (List<?>) resumo.get("motivos");
        corpo.put("erro", "Transferência abortada: "
                + String.join(" ", motivos.stream().map(String::valueOf).toList()));
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(corpo);
    }
}
