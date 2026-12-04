package br.pucminas.iceibank.agencia;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

// Classe criada pela IA para mostrar o estado das transacoes 2PC em cada agencia, equivalente ao transacoes.js do roteiro.

/**
 * Mostra, para cada agencia, as transacoes 2PC que ela conhece e em que estado
 * estao. Le TOKEN_INTERNO do ambiente e fala com as agencias em localhost
 * (portas 4000 a 4002, as mesmas publicadas pelo docker compose).
 *
 * Executar (a partir da pasta agencia/, com as agencias no ar):
 *   TOKEN_INTERNO=... mvn -q spring-boot:run -Dspring-boot.run.main-class=br.pucminas.iceibank.agencia.Transacoes
 */
public class Transacoes {

    private static final int NUMERO_AGENCIAS = 3;
    private static final int PORTA_BASE = 4000;
    private static final Duration TIMEOUT = Duration.ofSeconds(2);

    public static void main(String[] args) throws Exception {
        String token = System.getenv().getOrDefault("TOKEN_INTERNO", "");
        HttpClient cliente = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
        ObjectMapper mapper = new ObjectMapper();

        for (int id = 0; id < NUMERO_AGENCIAS; id++) {
            String url = "http://localhost:" + (PORTA_BASE + id);
            System.out.println("\n=== Agência " + id + " (" + url + ") ===");
            try {
                HttpRequest requisicao = HttpRequest.newBuilder(URI.create(url + "/2pc/transacoes"))
                        .header("x-token-interno", token)
                        .timeout(TIMEOUT)
                        .build();
                HttpResponse<String> resposta = cliente.send(requisicao, HttpResponse.BodyHandlers.ofString());
                if (resposta.statusCode() != 200) {
                    System.out.println("  resposta " + resposta.statusCode() + " (token interno correto?)");
                    continue;
                }
                imprimir(mapper.readTree(resposta.body()));
            } catch (IOException excecao) {
                System.out.println("  fora do ar");
            }
        }
    }

    private static void imprimir(JsonNode transacoes) {
        for (JsonNode c : transacoes.get("coordenacoes")) {
            System.out.println("  [coordenador] " + curto(c)
                    + "  estado=" + c.get("estado").asText()
                    + "  decisao=" + c.get("decisao").asText());
        }
        for (JsonNode p : transacoes.get("participacoes")) {
            JsonNode operacao = p.get("operacao");
            System.out.println("  [participante] " + curto(p)
                    + "  " + operacao.get("tipo").asText()
                    + " conta " + operacao.get("idConta").asInt()
                    + " valor " + operacao.get("valor").asDouble()
                    + "  estado=" + p.get("estado").asText());
        }
        if (transacoes.get("coordenacoes").isEmpty() && transacoes.get("participacoes").isEmpty()) {
            System.out.println("  (nenhuma transação)");
        }
    }

    /** Primeiros 8 caracteres do txId (ids digitados a mao podem ser menores). */
    private static String curto(JsonNode transacao) {
        String txId = transacao.get("txId").asText();
        return txId.substring(0, Math.min(8, txId.length()));
    }
}
