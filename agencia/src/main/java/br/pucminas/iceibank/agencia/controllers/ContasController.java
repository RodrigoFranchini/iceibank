package br.pucminas.iceibank.agencia.controllers;

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import br.pucminas.iceibank.agencia.config.AgenciaProperties;
import br.pucminas.iceibank.agencia.entities.Conta;
import br.pucminas.iceibank.agencia.service.CompararVetores;
import br.pucminas.iceibank.agencia.service.CompararVetores.Relacao;
import br.pucminas.iceibank.agencia.service.EventLogService;
import br.pucminas.iceibank.agencia.service.RelogioVetorial;
import br.pucminas.iceibank.agencia.service.Saldo;
import br.pucminas.iceibank.agencia.store.EstadoDuravel;

@RestController
@RequestMapping("/contas")
public class ContasController {

    private final AgenciaProperties agenciaProperties;
    private final RelogioVetorial relogio;
    private final EventLogService registro;
    private final EstadoDuravel estado;
    private final Map<Integer, Conta> contas;

    public ContasController(AgenciaProperties agenciaProperties,
                             RelogioVetorial relogio,
                             EventLogService registro,
                             EstadoDuravel estado) {
        this.agenciaProperties = agenciaProperties;
        this.relogio = relogio;
        this.registro = registro;
        this.estado = estado;
        this.contas = estado.getContas();
    }

    @PostMapping
    public ResponseEntity<?> criarConta(@RequestBody Map<String, Object> corpo) throws IOException {
        // "titular" e o nome do campo no roteiro do Sprint 4; o front e o app usam "nomeAluno"
        String nomeAluno = (String) (corpo.get("nomeAluno") != null ? corpo.get("nomeAluno") : corpo.get("titular"));
        Object saldoInformado = corpo.getOrDefault("saldoInicial", 0);
        if (nomeAluno == null || nomeAluno.isBlank()
                || !(saldoInformado instanceof Number numero) || numero.doubleValue() < 0) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("erro", "Informe titular e saldoInicial (número >= 0)."));
        }
        double saldoInicial = numero.doubleValue();

        synchronized (estado) {
            int id = corpo.get("id") != null ? ((Number) corpo.get("id")).intValue() : proximoId();

            int agenciaCorreta = agenciaProperties.agenciaResponsavel(id);
            if (agenciaCorreta != agenciaProperties.getId()) {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                        .body(Map.of("erro", "Conta " + id + " não pertence à agência " + agenciaProperties.getId()
                                + ". Ela deve ser criada na agência " + agenciaCorreta
                                + " (porta " + agenciaProperties.portaDaAgencia(agenciaCorreta) + ")."));
            }
            if (contas.containsKey(id)) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(Map.of("erro", "Conta já existe."));
            }

            Conta conta = new Conta();
            conta.setId(id);
            conta.setNomeAluno(nomeAluno);
            conta.setSaldo(saldoInicial);
            contas.put(id, conta);
            estado.salvar();

            registro.registrar("CRIAR_CONTA", relogio.eventoLocal(), Map.of(
                    "id", id,
                    "nomeAluno", nomeAluno,
                    "saldoInicial", saldoInicial));

            return ResponseEntity.status(HttpStatus.CREATED).body(visao(conta));
        }
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> consultarSaldo(@PathVariable("id") int id) {
        synchronized (estado) {
            Conta conta = contas.get(id);
            if (conta == null) {
                return contaNaoEncontrada();
            }
            return ResponseEntity.ok(contaComVetor(conta));
        }
    }

    @PostMapping("/{id}/depositar")
    public ResponseEntity<?> depositar(@PathVariable("id") int id, @RequestBody Map<String, Object> corpo) throws IOException {
        synchronized (estado) {
            Conta conta = contas.get(id);
            if (conta == null) {
                return contaNaoEncontrada();
            }
            if (!(corpo.get("valor") instanceof Number numero) || numero.doubleValue() <= 0) {
                return valorInvalido();
            }
            double valor = numero.doubleValue();

            conta.setSaldo(conta.getSaldo() + valor);
            estado.salvar();

            registro.registrar("DEPOSITO", relogio.eventoLocal(), Map.of(
                    "id", id,
                    "valor", valor,
                    "novoSaldo", conta.getSaldo()));

            return ResponseEntity.ok(visao(conta));
        }
    }

    @PostMapping("/{id}/sacar")
    public ResponseEntity<?> sacar(@PathVariable("id") int id, @RequestBody Map<String, Object> corpo) throws IOException {
        synchronized (estado) {
            Conta conta = contas.get(id);
            if (conta == null) {
                return contaNaoEncontrada();
            }
            if (!(corpo.get("valor") instanceof Number numero) || numero.doubleValue() <= 0) {
                return valorInvalido();
            }
            double valor = numero.doubleValue();
            if (Saldo.saldoDisponivel(conta) < valor) {
                return saldoInsuficiente();
            }

            conta.setSaldo(conta.getSaldo() - valor);
            estado.salvar();

            registro.registrar("SAQUE", relogio.eventoLocal(), Map.of(
                    "id", id,
                    "valor", valor,
                    "novoSaldo", conta.getSaldo()));

            return ResponseEntity.ok(visao(conta));
        }
    }

    /**
     * Aplica uma operacao feita offline pelo app. So aceita se o vetor que o
     * app conhecia for igual ao atual; caso contrario outras operacoes
     * aconteceram na agencia desde a ultima leitura do app, entao nao aplicamos
     * as cegas: devolvemos 409 com o estado atual para o app decidir.
     */
    @PostMapping("/{id}/sincronizar")
    public ResponseEntity<?> sincronizar(@PathVariable("id") int id, @RequestBody Map<String, Object> corpo) throws IOException {
        synchronized (estado) {
            Conta conta = contas.get(id);
            if (conta == null) {
                return contaNaoEncontrada();
            }

            int[] vetorConhecido = lerVetor(corpo.get("vetorConhecido"));
            if (vetorConhecido == null || vetorConhecido.length != agenciaProperties.getNumeroAgencias()) {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                        .body(Map.of("erro", "vetorConhecido inválido."));
            }

            int[] vetorAtual = relogio.vetorAtual();
            if (CompararVetores.comparar(vetorConhecido, vetorAtual) != Relacao.IGUAIS) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                        "erro", "Conflito detectado: o estado da conta mudou desde a última sincronização do app.",
                        "vetorConhecido", vetorConhecido,
                        "vetorAtual", vetorAtual,
                        "contaAtual", contaComVetor(conta)));
            }

            String tipo = (String) corpo.get("tipo");
            if (!(corpo.get("valor") instanceof Number numero) || numero.doubleValue() <= 0) {
                return valorInvalido();
            }
            double valor = numero.doubleValue();
            if ("DEPOSITO".equals(tipo)) {
                conta.setSaldo(conta.getSaldo() + valor);
            } else if ("SAQUE".equals(tipo)) {
                if (Saldo.saldoDisponivel(conta) < valor) {
                    return saldoInsuficiente();
                }
                conta.setSaldo(conta.getSaldo() - valor);
            } else {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                        .body(Map.of("erro", "Tipo de operação pendente não suportado."));
            }
            estado.salvar();

            registro.registrar("SINCRONIZACAO_OFFLINE", relogio.eventoLocal(), Map.of(
                    "id", id,
                    "tipo", tipo,
                    "valor", valor,
                    "novoSaldo", conta.getSaldo()));

            return ResponseEntity.ok(contaComVetor(conta));
        }
    }

    /** Ids das contas desta agencia: idAgencia, idAgencia+3, idAgencia+6... */
    private int proximoId() {
        if (contas.isEmpty()) {
            return agenciaProperties.getId();
        }
        return Collections.max(contas.keySet()) + agenciaProperties.getNumeroAgencias();
    }

    private Map<String, Object> visao(Conta conta) {
        Map<String, Object> resposta = new LinkedHashMap<>();
        resposta.put("id", conta.getId());
        resposta.put("nomeAluno", conta.getNomeAluno());
        resposta.put("saldo", conta.getSaldo());
        resposta.put("reservado", conta.getReservado());
        resposta.put("disponivel", Saldo.saldoDisponivel(conta));
        return resposta;
    }

    private static ResponseEntity<?> contaNaoEncontrada() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("erro", "Conta não encontrada nesta agência."));
    }

    private static ResponseEntity<?> valorInvalido() {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("erro", "Valor inválido."));
    }

    private static ResponseEntity<?> saldoInsuficiente() {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(Map.of("erro", "Saldo insuficiente."));
    }

    /** Conta + vetor atual, para o app saber a versao do estado que esta vendo. */
    private Map<String, Object> contaComVetor(Conta conta) {
        Map<String, Object> resposta = visao(conta);
        resposta.put("vetorAtual", relogio.vetorAtual());
        return resposta;
    }

    private static int[] lerVetor(Object bruto) {
        if (!(bruto instanceof List<?> lista)) return null;
        int[] vetor = new int[lista.size()];
        for (int i = 0; i < vetor.length; i++) {
            if (!(lista.get(i) instanceof Number n)) return null;
            vetor[i] = n.intValue();
        }
        return vetor;
    }
}
