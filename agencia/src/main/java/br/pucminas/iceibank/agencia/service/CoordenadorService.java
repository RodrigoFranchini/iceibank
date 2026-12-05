package br.pucminas.iceibank.agencia.service;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import br.pucminas.iceibank.agencia.config.AgenciaProperties;
import br.pucminas.iceibank.agencia.entities.Coordenacao;
import br.pucminas.iceibank.agencia.entities.Coordenacao.Participante;
import br.pucminas.iceibank.agencia.entities.Operacao;
import br.pucminas.iceibank.agencia.store.EstadoDuravel;
import jakarta.annotation.PostConstruct;

// Classe criada pela IA para implementar o coordenador do 2PC (votacao, decisao duravel, reentrega e aborto presumido), equivalente ao coordenador.js do roteiro.

/**
 * Papel de COORDENADOR no 2PC: quem conduz a transacao. No ICEIBank, e a
 * agencia que o Bully elegeu como lider.
 *
 * As alteracoes na coordenacao ficam dentro de synchronized (estado); as
 * chamadas HTTP ficam FORA, porque o participante pode ser esta mesma agencia
 * e precisa do mesmo bloqueio para votar.
 */
@Service
public class CoordenadorService {

    private static final long TIMEOUT_MS = 2000;
    private static final long INTERVALO_REENTREGA_MS = 3000;

    private final AgenciaProperties agenciaProperties;
    private final RelogioVetorial relogio;
    private final EventLogService registro;
    private final EstadoDuravel estado;
    private final ClienteInterno clienteInterno;
    private final Falhas falhas;
    private final EventosNuvem eventosNuvem;

    private final ObjectMapper mapeadorJson = new ObjectMapper();

    /** Fala com os participantes em paralelo (equivalente ao Promise.all do roteiro). */
    private final ExecutorService executorParticipantes = Executors.newVirtualThreadPerTaskExecutor();

    private final ScheduledExecutorService agendadorReentrega = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "2pc-reentrega");
        thread.setDaemon(true);
        return thread;
    });

    public CoordenadorService(AgenciaProperties agenciaProperties, RelogioVetorial relogio, EventLogService registro,
                              EstadoDuravel estado, ClienteInterno clienteInterno, Falhas falhas,
                              EventosNuvem eventosNuvem) {
        this.agenciaProperties = agenciaProperties;
        this.relogio = relogio;
        this.registro = registro;
        this.estado = estado;
        this.clienteInterno = clienteInterno;
        this.falhas = falhas;
        this.eventosNuvem = eventosNuvem;
    }

    /**
     * Roda UMA vez, ao subir, antes de aceitar requisicoes (o Tomcat so abre a
     * porta depois que todos os beans estao prontos). Transacoes que estavam na
     * fase 1 quando a agencia caiu nunca chegaram a uma decisao: por seguranca,
     * sao abortadas ("aborto presumido").
     */
    @PostConstruct
    public void recuperar() throws IOException {
        synchronized (estado) {
            boolean mudou = false;
            for (Coordenacao coord : estado.getCoordenacoes().values()) {
                if (coord.getEstado().equals("PREPARANDO")) {
                    coord.setDecisao("ABORT");
                    coord.setEstado("DECIDIDA");
                    mudou = true;
                    registro.registrar("2PC_ABORTO_PRESUMIDO", relogio.eventoLocal(), Map.of("txId", coord.getTxId()));
                }
            }
            if (mudou) {
                estado.salvar();
            }
        }
    }

    public Map<String, Object> coordenar(int idOrigem, int idDestino, double valor) throws IOException {
        String txId = UUID.randomUUID().toString();
        Coordenacao coord = new Coordenacao(txId, "PREPARANDO", List.of(
                new Participante(agenciaProperties.agenciaResponsavel(idOrigem),
                        new Operacao("DEBITO", idOrigem, valor)),
                new Participante(agenciaProperties.agenciaResponsavel(idDestino),
                        new Operacao("CREDITO", idDestino, valor))));
        synchronized (estado) {
            estado.getCoordenacoes().put(txId, coord);
            estado.salvar();
        }
        registro.registrar("2PC_INICIO", relogio.eventoLocal(), Map.of(
                "txId", txId,
                "idOrigem", idOrigem,
                "idDestino", idDestino,
                "valor", valor));

        // FASE 1: pergunta a todos os participantes se podem se comprometer
        paraTodos(coord.getParticipantes(), p -> pedirVoto(txId, p));
        falhas.falhar("coordenador-antes-de-decidir");

        // DECISAO: commit so se TODOS votaram SIM; qualquer outra coisa e abort.
        // Gravar a decisao em disco e o ponto sem volta da transacao.
        synchronized (estado) {
            boolean todosSim = coord.getParticipantes().stream().allMatch(p -> "SIM".equals(p.getVoto()));
            coord.setDecisao(todosSim ? "COMMIT" : "ABORT");
            coord.setEstado("DECIDIDA");
            estado.salvar();
        }
        registro.registrar("2PC_DECISAO_" + coord.getDecisao(), relogio.eventoLocal(), Map.of("txId", txId));
        // Parte F: avisa a nuvem (melhor esforco, fora do caminho critico)
        eventosNuvem.publicarDecisao(coord);
        falhas.falhar("coordenador-apos-decidir");

        // FASE 2: comunica a decisao a todos
        paraTodos(coord.getParticipantes(), p -> entregarDecisao(coord, p));
        concluirSeTudoConfirmado(coord);
        return resumo(coord);
    }

    private void pedirVoto(String txId, Participante p) {
        String voto;
        String motivo;
        try {
            int[] vetorEnvio = relogio.aoEnviar();
            registro.registrar("2PC_PREPARAR_ENVIADO", vetorEnvio, Map.of(
                    "txId", txId,
                    "para", p.getAgencia(),
                    "tipo", p.getOperacao().tipo(),
                    "idConta", p.getOperacao().idConta(),
                    "valor", p.getOperacao().valor()));
            JsonNode resposta = postar(p.getAgencia(), "/2pc/preparar", Map.of(
                    "txId", txId,
                    "operacao", p.getOperacao(),
                    "coordenador", agenciaProperties.getId(),
                    "vetorEnvio", vetorEnvio));
            relogio.aoReceber(mapeadorJson.convertValue(resposta.get("vetorEnvio"), int[].class));
            voto = resposta.get("voto").asText();
            motivo = resposta.hasNonNull("motivo") ? resposta.get("motivo").asText() : null;
        } catch (IOException | RuntimeException excecao) {
            // sem resposta dentro do prazo conta como voto NAO
            voto = "NAO";
            motivo = "Agência não respondeu a tempo.";
            registrarSemFalhar("2PC_VOTO_TIMEOUT", Map.of("txId", txId, "agencia", p.getAgencia()));
        }
        synchronized (estado) {
            p.setVoto(voto);
            p.setMotivo(motivo);
        }
    }

    private void entregarDecisao(Coordenacao coord, Participante p) {
        if (p.isConfirmou()) {
            return;
        }
        try {
            int[] vetorEnvio = relogio.aoEnviar();
            registro.registrar("2PC_DECISAO_ENVIADA", vetorEnvio, Map.of(
                    "txId", coord.getTxId(),
                    "para", p.getAgencia(),
                    "decisao", coord.getDecisao()));
            JsonNode resposta = postar(p.getAgencia(), "/2pc/decidir", Map.of(
                    "txId", coord.getTxId(),
                    "decisao", coord.getDecisao(),
                    "vetorEnvio", vetorEnvio));
            relogio.aoReceber(mapeadorJson.convertValue(resposta.get("vetorEnvio"), int[].class));
            synchronized (estado) {
                p.setConfirmou(true);
            }
        } catch (IOException | RuntimeException excecao) {
            // participante fora do ar: a reentrega periodica tenta de novo
        }
    }

    private void concluirSeTudoConfirmado(Coordenacao coord) throws IOException {
        synchronized (estado) {
            if (coord.getEstado().equals("DECIDIDA")
                    && coord.getParticipantes().stream().allMatch(Participante::isConfirmou)) {
                coord.setEstado("CONCLUIDA");
                estado.salvar();
                registro.registrar("2PC_CONCLUIDA", relogio.eventoLocal(), Map.of(
                        "txId", coord.getTxId(),
                        "decisao", coord.getDecisao()));
            }
        }
    }

    /** Reenvia decisoes que algum participante ainda nao confirmou. */
    private void reentregarPendentes() throws IOException {
        List<Coordenacao> decididas;
        synchronized (estado) {
            decididas = estado.getCoordenacoes().values().stream()
                    .filter(coord -> coord.getEstado().equals("DECIDIDA"))
                    .toList();
        }
        for (Coordenacao coord : decididas) {
            paraTodos(coord.getParticipantes(), p -> entregarDecisao(coord, p));
            concluirSeTudoConfirmado(coord);
        }
    }

    /** Resposta a pergunta de um participante em duvida: "qual foi a decisao?" */
    public Map<String, Object> statusDe(String txId) {
        synchronized (estado) {
            Coordenacao coord = estado.getCoordenacoes().get(txId);
            if (coord == null) {
                return Map.of("decisao", "ABORT", "observacao", "transação desconhecida (aborto presumido)");
            }
            return Map.of("decisao", coord.getDecisao() != null ? coord.getDecisao() : "EM_ANDAMENTO");
        }
    }

    /** Roda a cada 3s. Excecao nao tratada cancelaria as execucoes futuras. */
    @EventListener(ApplicationReadyEvent.class)
    public void iniciarReentrega() {
        agendadorReentrega.scheduleWithFixedDelay(() -> {
            try {
                reentregarPendentes();
            } catch (Exception excecao) {
                System.err.println("Falha na reentrega do 2PC: " + excecao.getMessage());
            }
        }, INTERVALO_REENTREGA_MS, INTERVALO_REENTREGA_MS, TimeUnit.MILLISECONDS);
    }

    private Map<String, Object> resumo(Coordenacao coord) {
        synchronized (estado) {
            List<String> motivos = coord.getParticipantes().stream()
                    .filter(p -> !"SIM".equals(p.getVoto()))
                    .map(Participante::getMotivo)
                    .toList();
            List<Integer> pendentes = coord.getParticipantes().stream()
                    .filter(p -> !p.isConfirmou())
                    .map(Participante::getAgencia)
                    .toList();
            Map<String, Object> resumo = new LinkedHashMap<>();
            resumo.put("txId", coord.getTxId());
            resumo.put("resultado", coord.getDecisao());
            resumo.put("motivos", motivos);
            resumo.put("pendentesDeConfirmacao", pendentes);
            return resumo;
        }
    }

    private void paraTodos(List<Participante> participantes, Consumer<Participante> acao) {
        CompletableFuture.allOf(participantes.stream()
                .map(p -> CompletableFuture.runAsync(() -> acao.accept(p), executorParticipantes))
                .toArray(CompletableFuture[]::new)).join();
    }

    /** Qualquer resposta que nao seja 2xx conta como falha, e o chamador trata como "nao respondeu". */
    private JsonNode postar(int idAgencia, String caminho, Map<String, Object> corpo) throws IOException {
        HttpResponse<String> resposta = clienteInterno.postar(idAgencia, caminho, corpo, TIMEOUT_MS);
        if (resposta.statusCode() / 100 != 2) {
            throw new IOException("Agência " + idAgencia + " respondeu HTTP " + resposta.statusCode());
        }
        return mapeadorJson.readTree(resposta.body());
    }

    private void registrarSemFalhar(String tipo, Map<String, Object> detalhes) {
        try {
            registro.registrar(tipo, relogio.eventoLocal(), detalhes);
        } catch (IOException | RuntimeException excecao) {
            System.err.println("Falha ao registrar evento " + tipo + ": " + excecao.getMessage());
        }
    }
}
