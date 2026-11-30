package br.pucminas.iceibank.agencia.service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;

import br.pucminas.iceibank.agencia.auth.AutenticacaoInterna;
import br.pucminas.iceibank.agencia.config.AgenciaProperties;

// Classe criada pela IA para fazer as requisicoes entre agencias com o token interno.

/**
 * Cliente HTTP para falar com as OUTRAS agencias nas rotas internas (Bully e
 * 2PC), ja com o token compartilhado. Equivalente ao clienteInterno.js do roteiro.
 */
@Component
public class ClienteInterno {

    private final AgenciaProperties agenciaProperties;
    private final HttpClient clienteHttp = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();
    private final ObjectMapper mapeadorJson = new ObjectMapper();

    public ClienteInterno(AgenciaProperties agenciaProperties) {
        this.agenciaProperties = agenciaProperties;
    }

    public HttpRequest.Builder requisicao(int idAgencia, String caminho) {
        return HttpRequest.newBuilder(URI.create(agenciaProperties.urlDaAgencia(idAgencia) + caminho))
                .header(AutenticacaoInterna.CABECALHO, agenciaProperties.getTokenInterno());
    }

    public HttpResponse<String> obter(int idAgencia, String caminho, long timeoutMs) throws IOException {
        return enviar(requisicao(idAgencia, caminho).GET(), timeoutMs);
    }

    public HttpResponse<String> postar(int idAgencia, String caminho, Object corpo, long timeoutMs) throws IOException {
        return enviar(requisicao(idAgencia, caminho)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(mapeadorJson.writeValueAsString(corpo))), timeoutMs);
    }

    private HttpResponse<String> enviar(HttpRequest.Builder requisicao, long timeoutMs) throws IOException {
        try {
            return clienteHttp.send(requisicao.timeout(Duration.ofMillis(timeoutMs)).build(),
                    HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException excecao) {
            Thread.currentThread().interrupt();
            throw new IOException("Requisição interrompida.", excecao);
        }
    }
}
