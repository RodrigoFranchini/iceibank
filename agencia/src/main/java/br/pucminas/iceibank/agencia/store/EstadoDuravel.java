package br.pucminas.iceibank.agencia.store;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;

import br.pucminas.iceibank.agencia.config.AgenciaProperties;
import br.pucminas.iceibank.agencia.entities.Conta;
import br.pucminas.iceibank.agencia.entities.Coordenacao;
import br.pucminas.iceibank.agencia.entities.Participacao;

// Classe criada pela IA para guardar em disco, de forma atomica, o estado da agencia, equivalente ao armazenamento.js do roteiro.

/**
 * Tudo que precisa sobreviver a uma queda (contas, reservas e o estado das
 * transacoes distribuidas) vive em UM unico arquivo, gravado de forma atomica:
 * escreve num arquivo temporario, forca a gravacao em disco (fsync) e so entao
 * troca o nome para o arquivo definitivo (rename e atomico).
 *
 * Diferente do Node, o Spring atende requisicoes em varias threads: quem le e
 * altera o estado deve fazer isso, junto com o salvar(), dentro de um
 * synchronized (estado). Sem isso, dois saques simultaneos poderiam passar na
 * mesma verificacao de saldo, e o salvar() poderia serializar o mapa no meio
 * de uma alteracao.
 */
@Component
public class EstadoDuravel {

    /** Formato do arquivo em disco. */
    private record Dados(Map<Integer, Conta> contas,
                         Map<String, Coordenacao> coordenacoes,
                         Map<String, Participacao> participacoes) {
    }

    private final ObjectMapper mapeadorJson = new ObjectMapper();
    private final Path caminho;

    private final Map<Integer, Conta> contas = new LinkedHashMap<>();
    private final Map<String, Coordenacao> coordenacoes = new LinkedHashMap<>();
    private final Map<String, Participacao> participacoes = new LinkedHashMap<>();

    public EstadoDuravel(AgenciaProperties agenciaProperties) throws IOException {
        Path pastaDados = Paths.get(agenciaProperties.getDataDir());
        Files.createDirectories(pastaDados);
        this.caminho = pastaDados.resolve("estado-agencia-" + agenciaProperties.getId() + ".json");
        carregar();
    }

    private void carregar() throws IOException {
        if (!Files.exists(caminho)) {
            return;
        }
        Dados dados = mapeadorJson.readValue(Files.readAllBytes(caminho), Dados.class);
        contas.putAll(dados.contas());
        coordenacoes.putAll(dados.coordenacoes());
        participacoes.putAll(dados.participacoes());
    }

    public synchronized void salvar() throws IOException {
        byte[] json = mapeadorJson.writeValueAsBytes(new Dados(contas, coordenacoes, participacoes));
        Path temporario = caminho.resolveSibling(caminho.getFileName() + ".tmp");
        try (FileChannel canal = FileChannel.open(temporario,
                StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            ByteBuffer buffer = ByteBuffer.wrap(json);
            while (buffer.hasRemaining()) {
                canal.write(buffer);
            }
            canal.force(true);
        }
        Files.move(temporario, caminho, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    public Map<Integer, Conta> getContas() {
        return contas;
    }

    public Map<String, Coordenacao> getCoordenacoes() {
        return coordenacoes;
    }

    public Map<String, Participacao> getParticipacoes() {
        return participacoes;
    }
}
