package br.pucminas.iceibank.agencia.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;

import org.springframework.stereotype.Component;

import br.pucminas.iceibank.agencia.config.AgenciaProperties;

// Classe criada pela IA para injetar quedas em pontos exatos do 2PC, equivalente ao falhas.js do roteiro.

/**
 * Derruba o processo em um ponto exato do protocolo, UMA unica vez: um arquivo
 * marcador impede que a agencia caia de novo toda vez que o Docker a reiniciar
 * (o que causaria um loop de quedas).
 *
 * Uso: variavel de ambiente FALHA_2PC com o nome do ponto. Para repetir um
 * cenario, apague o arquivo falha-*.consumida da pasta de dados.
 */
@Component
public class Falhas {

    private final AgenciaProperties agenciaProperties;

    public Falhas(AgenciaProperties agenciaProperties) {
        this.agenciaProperties = agenciaProperties;
    }

    public void falhar(String ponto) throws IOException {
        if (!ponto.equals(System.getenv("FALHA_2PC"))) {
            return;
        }
        int idAgencia = agenciaProperties.getId();
        Path marcador = Paths.get(agenciaProperties.getDataDir())
                .resolve("falha-" + idAgencia + "-" + ponto + ".consumida");
        if (Files.exists(marcador)) {
            return;
        }
        Files.writeString(marcador, Instant.now().toString());
        System.err.println("[FALHA INJETADA] " + ponto + ": derrubando a agência " + idAgencia + " agora");
        // halt (e nao System.exit): queda abrupta, sem o encerramento organizado do Spring
        Runtime.getRuntime().halt(1);
    }
}
