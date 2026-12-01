package br.pucminas.iceibank.agencia.service;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;

import br.pucminas.iceibank.agencia.entities.Conta;
import br.pucminas.iceibank.agencia.entities.Operacao;
import br.pucminas.iceibank.agencia.entities.Participacao;
import br.pucminas.iceibank.agencia.store.EstadoDuravel;

// Classe criada pela IA para implementar o participante do 2PC (voto, decisao e resolucao de duvida), equivalente ao participante.js do roteiro.

/**
 * Papel de PARTICIPANTE no 2PC: cada agencia envolvida na transferencia (a do
 * debito e a do credito) responde a "preparar" e "decidir".
 *
 * Toda leitura + alteracao + gravacao do estado fica dentro de synchronized
 * (estado): sem isso, duas transacoes simultaneas poderiam reservar o mesmo
 * saldo. Chamadas HTTP ficam FORA do bloco, para nao travar a agencia.
 */
@Service
public class ParticipanteService {

    private static final long TIMEOUT_MS = 2000;
    private static final long INTERVALO_RESOLUCAO_MS = 3000;

    private final RelogioVetorial relogio;
    private final EventLogService registro;
    private final EstadoDuravel estado;
    private final ClienteInterno clienteInterno;
    private final Falhas falhas;

    private final ObjectMapper mapeadorJson = new ObjectMapper();

    /** Transacoes cujo bloqueio ja foi registrado no log. So a thread da resolucao usa. */
    private final Set<String> avisouBloqueio = new HashSet<>();

    private final ScheduledExecutorService agendadorResolucao = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "2pc-resolucao");
        thread.setDaemon(true);
        return thread;
    });

    public ParticipanteService(RelogioVetorial relogio, EventLogService registro, EstadoDuravel estado,
                               ClienteInterno clienteInterno, Falhas falhas) {
        this.relogio = relogio;
        this.registro = registro;
        this.estado = estado;
        this.clienteInterno = clienteInterno;
        this.falhas = falhas;
    }

    /**
     * FASE 1: o participante vota. So vota SIM se tem certeza de que conseguira
     * aplicar a operacao quando o coordenador mandar. E, ao votar SIM, ele se
     * COMPROMETE: grava a promessa em disco ANTES de responder.
     */
    public Map<String, Object> preparar(String txId, Operacao operacao, int coordenador, int[] vetorEnvio)
            throws IOException {
        synchronized (estado) {
            if (vetorEnvio != null) {
                relogio.aoReceber(vetorEnvio);
            }

            // A chave inclui o tipo porque, numa transferencia entre contas da MESMA
            // agencia, ela participa duas vezes da mesma transacao (debito e credito).
            String chave = txId + ":" + operacao.tipo();
            Participacao existente = estado.getParticipacoes().get(chave);
            if (existente != null) {
                // idempotencia: o coordenador pode repetir a pergunta
                return voto(existente.getEstado().equals("ABORTADO") ? "NAO" : "SIM", null);
            }

            Conta conta = estado.getContas().get(operacao.idConta());
            String motivo = null;
            if (conta == null) {
                motivo = "Conta não encontrada nesta agência.";
            } else if (operacao.tipo().equals("DEBITO") && Saldo.saldoDisponivel(conta) < operacao.valor()) {
                motivo = "Saldo insuficiente.";
            }

            if (motivo != null) {
                estado.getParticipacoes().put(chave,
                        new Participacao(txId, coordenador, operacao, "ABORTADO", motivo));
                estado.salvar();
                registro.registrar("2PC_VOTO_NAO", relogio.eventoLocal(), Map.of("txId", txId, "motivo", motivo));
                return voto("NAO", motivo);
            }

            if (operacao.tipo().equals("DEBITO")) {
                conta.setReservado(conta.getReservado() + operacao.valor()); // o dinheiro fica "travado"
            }
            estado.getParticipacoes().put(chave,
                    new Participacao(txId, coordenador, operacao, "PREPARADO", null));
            estado.salvar(); // promessa duravel ANTES de responder SIM
            registro.registrar("2PC_VOTO_SIM", relogio.eventoLocal(), Map.of(
                    "txId", txId,
                    "tipo", operacao.tipo(),
                    "idConta", operacao.idConta(),
                    "valor", operacao.valor()));
            falhas.falhar("participante-apos-votar"); // caiu depois de se comprometer, antes de responder
            return voto("SIM", null);
        }
    }

    /**
     * FASE 2: o coordenador comunica a decisao final (COMMIT ou ABORT). Aplica
     * (ou descarta) a operacao preparada. Idempotente: receber a mesma decisao
     * duas vezes e seguro.
     */
    public Map<String, Object> decidir(String txId, String decisao, int[] vetorEnvio) throws IOException {
        synchronized (estado) {
            if (vetorEnvio != null) {
                relogio.aoReceber(vetorEnvio);
            }

            List<Participacao> minhas = estado.getParticipacoes().values().stream()
                    .filter(p -> p.getTxId().equals(txId))
                    .toList();
            if (minhas.isEmpty() && decisao.equals("COMMIT")) {
                return Map.of("erro", "Transação desconhecida por este participante.");
            }
            if (minhas.isEmpty()) {
                return Map.of("ok", true, "vetorEnvio", relogio.aoEnviar());
            }

            falhas.falhar("participante-antes-de-aplicar"); // caiu com a decisao em maos, sem aplica-la
            for (Participacao p : minhas) {
                if (!p.getEstado().equals("PREPARADO")) {
                    continue;
                }
                Conta conta = estado.getContas().get(p.getOperacao().idConta());
                String tipo = p.getOperacao().tipo();
                double valor = p.getOperacao().valor();
                if (decisao.equals("COMMIT")) {
                    if (tipo.equals("DEBITO")) {
                        conta.setSaldo(conta.getSaldo() - valor);
                        conta.setReservado(conta.getReservado() - valor);
                    } else {
                        conta.setSaldo(conta.getSaldo() + valor);
                    }
                    p.setEstado("COMMITADO");
                } else {
                    if (tipo.equals("DEBITO")) {
                        conta.setReservado(conta.getReservado() - valor);
                    }
                    p.setEstado("ABORTADO");
                }
                registro.registrar("2PC_" + decisao + "_APLICADO", relogio.eventoLocal(), Map.of(
                        "txId", txId,
                        "tipo", tipo,
                        "valor", valor));
            }
            estado.salvar(); // saldo, reserva e estado da transacao mudam juntos, de forma atomica
            return Map.of("ok", true, "vetorEnvio", relogio.aoEnviar());
        }
    }

    /**
     * Se este participante votou SIM e nunca recebeu a decisao (o coordenador
     * caiu, a rede falhou...), ele esta "em duvida": nao pode decidir sozinho. So
     * resta perguntar ao coordenador, repetidamente, ate conseguir resposta.
     */
    private void resolverEmDuvida() throws IOException {
        List<Participacao> emDuvida;
        synchronized (estado) {
            emDuvida = estado.getParticipacoes().values().stream()
                    .filter(p -> p.getEstado().equals("PREPARADO"))
                    .toList();
        }

        for (Participacao p : emDuvida) {
            String txId = p.getTxId();
            String decisao;
            try {
                decisao = consultarDecisao(p.getCoordenador(), txId);
            } catch (IOException excecao) {
                if (avisouBloqueio.add(txId)) {
                    registro.registrar("2PC_BLOQUEADA_AGUARDANDO_COORDENADOR", relogio.eventoLocal(), Map.of(
                            "txId", txId,
                            "coordenador", p.getCoordenador()));
                }
                continue;
            }
            if ("COMMIT".equals(decisao) || "ABORT".equals(decisao)) {
                registro.registrar("2PC_RESOLVIDA_POR_CONSULTA", relogio.eventoLocal(), Map.of(
                        "txId", txId,
                        "decisao", decisao));
                decidir(txId, decisao, null);
                avisouBloqueio.remove(txId);
            }
        }
    }

    /** Pergunta ao coordenador; qualquer resposta que nao seja 2xx conta como "nao respondeu". */
    private String consultarDecisao(int coordenador, String txId) throws IOException {
        HttpResponse<String> resposta = clienteInterno.obter(coordenador, "/2pc/status/" + txId, TIMEOUT_MS);
        if (resposta.statusCode() / 100 != 2) {
            throw new IOException("Coordenador respondeu HTTP " + resposta.statusCode());
        }
        return mapeadorJson.readTree(resposta.body()).path("decisao").asText();
    }

    /**
     * Roda ao subir e depois a cada 3s. O try/catch dentro da tarefa e
     * obrigatorio: uma excecao nao tratada cancela as execucoes futuras.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void iniciarResolucao() {
        agendadorResolucao.scheduleWithFixedDelay(() -> {
            try {
                resolverEmDuvida();
            } catch (Exception excecao) {
                System.err.println("Falha na resolução de dúvida do 2PC: " + excecao.getMessage());
            }
        }, 0, INTERVALO_RESOLUCAO_MS, TimeUnit.MILLISECONDS);
    }

    private Map<String, Object> voto(String voto, String motivo) {
        Map<String, Object> resposta = new LinkedHashMap<>();
        resposta.put("voto", voto);
        if (motivo != null) {
            resposta.put("motivo", motivo);
        }
        resposta.put("vetorEnvio", relogio.aoEnviar());
        return resposta;
    }
}
