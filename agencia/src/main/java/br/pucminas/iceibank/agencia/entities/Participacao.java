package br.pucminas.iceibank.agencia.entities;

// Classe criada pela IA para representar a promessa de um participante do 2PC, gravada em disco.

/**
 * O que esta agencia prometeu (ou recusou) em uma transacao: o estado comeca em
 * PREPARADO (votou SIM) ou ABORTADO (votou NAO) e a decisao do coordenador leva
 * de PREPARADO para COMMITADO ou ABORTADO.
 */
public class Participacao {

    private String txId;
    private int coordenador;
    private Operacao operacao;
    private String estado;
    /** Motivo do voto NAO; null se votou SIM. */
    private String motivo;

    /** Usado pelo Jackson ao carregar o arquivo de estado. */
    public Participacao() {
    }

    public Participacao(String txId, int coordenador, Operacao operacao, String estado, String motivo) {
        this.txId = txId;
        this.coordenador = coordenador;
        this.operacao = operacao;
        this.estado = estado;
        this.motivo = motivo;
    }

    public String getTxId() {
        return txId;
    }

    public int getCoordenador() {
        return coordenador;
    }

    public Operacao getOperacao() {
        return operacao;
    }

    public String getEstado() {
        return estado;
    }

    public void setEstado(String estado) {
        this.estado = estado;
    }

    public String getMotivo() {
        return motivo;
    }

    public void setTxId(String txId) {
        this.txId = txId;
    }

    public void setCoordenador(int coordenador) {
        this.coordenador = coordenador;
    }

    public void setOperacao(Operacao operacao) {
        this.operacao = operacao;
    }

    public void setMotivo(String motivo) {
        this.motivo = motivo;
    }
}
