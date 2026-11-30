package br.pucminas.iceibank.agencia.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

// Classe criada pela IA para guardar a identidade desta agencia e a regra de particionamento das contas entre as agencias do ICEIBank, equivalente ao config.js do roteiro.

/**
 * Equivalente ao config.js do roteiro: guarda a identidade desta agencia e a
 * regra de particionamento das contas entre as agencias do ICEIBank.
 *
 * Os valores vem do application.properties (prefixo "iceibank"), que le as
 * variaveis de ambiente usadas nos containers (AGENCIA_ID, PORTA_BASE,
 * AGENCIAS_HOSTS, DATA_DIR e TOKEN_INTERNO), e podem ser sobrescritos na linha
 * de comando, ex.: --iceibank.id=1
 */
@Component
@ConfigurationProperties(prefix = "iceibank")
public class AgenciaProperties {

    /** Porta base do roteiro, antes de somar o OFFSET pessoal. */
    private int portaBase;

    /** Dois ultimos digitos da matricula/RA, para evitar conflito de portas em maquina compartilhada. */
    private int offset;

    /** Quantidade total de agencias do sistema (fixado em 3 no Sprint 1). */
    private int numeroAgencias;

    /** Identificador desta agencia (0, 1 ou 2). */
    private int id;

    /** Host de cada agencia: em containers e o nome do servico; fora deles, localhost. */
    private List<String> hosts;

    /** Pasta dos arquivos que precisam sobreviver a um reinicio (estado e logs). Em containers, um volume. */
    private String dataDir;

    /** Segredo compartilhado entre as agencias para as rotas internas (Bully e 2PC). */
    private String tokenInterno;

    /**
     * Regra de particionamento: cada conta pertence a exatamente uma agencia.
     * Math.floorMod (e nao o operador %) garante resultado nao negativo caso
     * algum dia um id de conta negativo chegue ate aqui.
     */
    public int agenciaResponsavel(int idConta) {
        return Math.floorMod(idConta, numeroAgencias);
    }

    /** Porta em que a agencia informada escuta. */
    public int portaDaAgencia(int idAgencia) {
        return portaBase + offset + idAgencia;
    }

    /** AGENCIA_URL_<id> permite sobrescrever a URL completa de uma agencia (util na nuvem). */
    public String urlDaAgencia(int idAgencia) {
        String url = System.getenv("AGENCIA_URL_" + idAgencia);
        if (url != null && !url.isBlank()) {
            return url;
        }
        return "http://" + hosts.get(idAgencia) + ":" + portaDaAgencia(idAgencia);
    }

    public int getPortaBase() {
        return portaBase;
    }

    public void setPortaBase(int portaBase) {
        this.portaBase = portaBase;
    }

    public int getOffset() {
        return offset;
    }

    public void setOffset(int offset) {
        this.offset = offset;
    }

    public int getNumeroAgencias() {
        return numeroAgencias;
    }

    public void setNumeroAgencias(int numeroAgencias) {
        this.numeroAgencias = numeroAgencias;
    }

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public List<String> getHosts() {
        return hosts;
    }

    public void setHosts(List<String> hosts) {
        this.hosts = hosts;
    }

    public String getDataDir() {
        return dataDir;
    }

    public void setDataDir(String dataDir) {
        this.dataDir = dataDir;
    }

    public String getTokenInterno() {
        return tokenInterno;
    }

    public void setTokenInterno(String tokenInterno) {
        this.tokenInterno = tokenInterno;
    }
}
