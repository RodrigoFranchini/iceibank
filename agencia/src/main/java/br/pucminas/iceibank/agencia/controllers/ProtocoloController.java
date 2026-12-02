package br.pucminas.iceibank.agencia.controllers;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import br.pucminas.iceibank.agencia.config.AgenciaProperties;
import br.pucminas.iceibank.agencia.entities.Operacao;
import br.pucminas.iceibank.agencia.service.BullyService;
import br.pucminas.iceibank.agencia.service.CoordenadorService;
import br.pucminas.iceibank.agencia.service.ParticipanteService;
import br.pucminas.iceibank.agencia.service.RelogioVetorial;
import br.pucminas.iceibank.agencia.store.EstadoDuravel;

// Classe criada pela IA para reunir as rotas internas do Bully e do 2PC, equivalente ao protocoloController.js do roteiro.

/**
 * Rotas do Bully e do 2PC, chamadas pelas outras agencias (sem JWT). Exigem o
 * token interno, exceto GET /bully/lider (ver RotasInternasConfig).
 */
@RestController
public class ProtocoloController {

    public record PedidoPreparar(String txId, Operacao operacao, int coordenador, int[] vetorEnvio) {
    }

    public record PedidoDecidir(String txId, String decisao, int[] vetorEnvio) {
    }

    private final BullyService bullyService;
    private final ParticipanteService participante;
    private final CoordenadorService coordenador;
    private final EstadoDuravel estado;
    private final RelogioVetorial relogio;
    private final AgenciaProperties agenciaProperties;

    public ProtocoloController(BullyService bullyService, ParticipanteService participante,
                               CoordenadorService coordenador, EstadoDuravel estado, RelogioVetorial relogio,
                               AgenciaProperties agenciaProperties) {
        this.bullyService = bullyService;
        this.participante = participante;
        this.coordenador = coordenador;
        this.estado = estado;
        this.relogio = relogio;
        this.agenciaProperties = agenciaProperties;
    }

    @PostMapping("/bully/eleicao")
    public ResponseEntity<?> eleicao(@RequestBody Map<String, Object> corpo) {
        int origemId = ((Number) corpo.get("origemId")).intValue();
        bullyService.receberEleicao(origemId, converterVetor(corpo.get("vetorEnvio")));
        return ResponseEntity.ok().build();
    }

    @PostMapping("/bully/coordenador")
    public ResponseEntity<?> coordenadorAnunciado(@RequestBody Map<String, Object> corpo) {
        int liderId = ((Number) corpo.get("liderId")).intValue();
        bullyService.receberCoordenador(liderId, converterVetor(corpo.get("vetorEnvio")));
        return ResponseEntity.ok().build();
    }

    // liderAtual pode ser null; por isso LinkedHashMap (Map.of rejeita null)
    @GetMapping("/bully/lider")
    public ResponseEntity<?> lider() {
        Map<String, Object> resposta = new LinkedHashMap<>();
        resposta.put("idAgencia", agenciaProperties.getId());
        resposta.put("liderAtual", bullyService.obterLiderAtual());
        return ResponseEntity.ok(resposta);
    }

    @PostMapping("/2pc/preparar")
    public ResponseEntity<?> preparar(@RequestBody PedidoPreparar pedido) throws IOException {
        return ResponseEntity.ok(participante.preparar(
                pedido.txId(), pedido.operacao(), pedido.coordenador(), pedido.vetorEnvio()));
    }

    @PostMapping("/2pc/decidir")
    public ResponseEntity<?> decidir(@RequestBody PedidoDecidir pedido) throws IOException {
        Map<String, Object> resposta = participante.decidir(pedido.txId(), pedido.decisao(), pedido.vetorEnvio());
        return ResponseEntity.status(resposta.containsKey("erro") ? HttpStatus.CONFLICT : HttpStatus.OK)
                .body(resposta);
    }

    @GetMapping("/2pc/status/{txId}")
    public ResponseEntity<?> status(@PathVariable("txId") String txId) {
        return ResponseEntity.ok(coordenador.statusDe(txId));
    }

    @GetMapping("/2pc/transacoes")
    public ResponseEntity<?> transacoes() {
        synchronized (estado) {
            return ResponseEntity.ok(Map.of(
                    "coordenacoes", List.copyOf(estado.getCoordenacoes().values()),
                    "participacoes", List.copyOf(estado.getParticipacoes().values()),
                    "vetor", relogio.vetorAtual()));
        }
    }

    /** O JSON entrega o vetor como lista de numeros; o relogio trabalha com int[]. */
    private int[] converterVetor(Object vetorJson) {
        List<?> lista = (List<?>) vetorJson;
        int[] vetor = new int[lista.size()];
        for (int i = 0; i < vetor.length; i++) {
            vetor[i] = ((Number) lista.get(i)).intValue();
        }
        return vetor;
    }
}
