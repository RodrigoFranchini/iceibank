package br.pucminas.iceibank.agencia.service;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;

import br.pucminas.iceibank.agencia.config.AgenciaProperties;
import br.pucminas.iceibank.agencia.entities.Coordenacao;
import br.pucminas.iceibank.agencia.entities.Coordenacao.Participante;
import br.pucminas.iceibank.agencia.entities.Operacao;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.SnsClientBuilder;

// Classe criada pela IA para publicar no SNS (LocalStack) o resultado de cada transferencia, equivalente ao eventosNuvem.js do roteiro.

/**
 * Publica, em um topico SNS (na nuvem local, o LocalStack), o resultado de cada
 * transferencia decidida. E uma notificacao "melhor esforco": acontece FORA do
 * caminho critico do 2PC. Se a nuvem estiver fora do ar, a transferencia nao e
 * afetada (so o comprovante deixa de ser gerado).
 *
 * So fica ativo se SNS_TOPIC_ARN estiver definido. O endpoint vem de
 * AWS_ENDPOINT_URL (ex.: http://localstack:4566).
 */
@Service
public class EventosNuvem {

    private static final Duration TIMEOUT = Duration.ofSeconds(2);

    private final String topico = valorOuVazio(System.getenv("SNS_TOPIC_ARN"));
    private final SnsClient cliente;

    private final AgenciaProperties agenciaProperties;
    private final RelogioVetorial relogio;
    private final EventLogService registro;
    private final ObjectMapper mapeadorJson = new ObjectMapper();

    public EventosNuvem(AgenciaProperties agenciaProperties, RelogioVetorial relogio, EventLogService registro) {
        this.agenciaProperties = agenciaProperties;
        this.relogio = relogio;
        this.registro = registro;
        this.cliente = topico.isEmpty() ? null : criarCliente();
    }

    private static SnsClient criarCliente() {
        SnsClientBuilder construtor = SnsClient.builder()
                .overrideConfiguration(config -> config.apiCallTimeout(TIMEOUT));
        String endpoint = valorOuVazio(System.getenv("AWS_ENDPOINT_URL"));
        if (!endpoint.isEmpty()) {
            construtor.endpointOverride(URI.create(endpoint));
        }
        return construtor.build();
    }

    /** Dispara a publicacao em outra thread e volta na hora: quem chama nao espera a nuvem. */
    public void publicarDecisao(Coordenacao coord) {
        if (cliente == null) {
            return;
        }
        Operacao debito = operacao(coord, "DEBITO");
        Operacao credito = operacao(coord, "CREDITO");
        Map<String, Object> evento = new LinkedHashMap<>();
        evento.put("txId", coord.getTxId());
        evento.put("resultado", coord.getDecisao()); // COMMIT ou ABORT
        evento.put("idOrigem", debito.idConta());
        evento.put("idDestino", credito.idConta());
        evento.put("valor", debito.valor());
        evento.put("coordenador", agenciaProperties.getId());
        evento.put("decididaEm", Instant.now().toString());

        Thread.startVirtualThread(() -> {
            try {
                String mensagem = mapeadorJson.writeValueAsString(evento);
                cliente.publish(pedido -> pedido.topicArn(topico).message(mensagem));
                registrar("NUVEM_EVENTO_PUBLICADO", Map.of("txId", coord.getTxId()));
            } catch (Exception erro) {
                registrar("NUVEM_PUBLICACAO_FALHOU", Map.of(
                        "txId", coord.getTxId(),
                        "erro", erro.getClass().getSimpleName()));
            }
        });
    }

    private static Operacao operacao(Coordenacao coord, String tipo) {
        return coord.getParticipantes().stream()
                .map(Participante::getOperacao)
                .filter(op -> op.tipo().equals(tipo))
                .findFirst()
                .orElseThrow();
    }

    private void registrar(String tipo, Map<String, Object> detalhes) {
        try {
            registro.registrar(tipo, relogio.eventoLocal(), detalhes);
        } catch (IOException | RuntimeException excecao) {
            System.err.println("Falha ao registrar evento " + tipo + ": " + excecao.getMessage());
        }
    }

    private static String valorOuVazio(String valor) {
        return valor == null ? "" : valor.trim();
    }
}
