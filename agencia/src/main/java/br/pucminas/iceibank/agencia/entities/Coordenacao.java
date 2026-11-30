package br.pucminas.iceibank.agencia.entities;

import java.util.List;

// Classe criada pela IA para representar uma transacao coordenada por esta agencia no 2PC, gravada em disco.

/**
 * estado: PREPARANDO (fase 1) -> DECIDIDA (decisao gravada) -> CONCLUIDA (todos
 * os participantes confirmaram). decisao: null, "COMMIT" ou "ABORT".
 */
public class Coordenacao {

    /** Um participante da transacao, do ponto de vista do coordenador. */
    public static class Participante {

        private int agencia;
        private Operacao operacao;
        /** null = ainda nao votou. */
        private String voto;
        private String motivo;
        private boolean confirmou;

        /** Usado pelo Jackson ao carregar o arquivo de estado. */
        public Participante() {
        }

        public Participante(int agencia, Operacao operacao) {
            this.agencia = agencia;
            this.operacao = operacao;
        }

        public int getAgencia() {
            return agencia;
        }

        public void setAgencia(int agencia) {
            this.agencia = agencia;
        }

        public Operacao getOperacao() {
            return operacao;
        }

        public void setOperacao(Operacao operacao) {
            this.operacao = operacao;
        }

        public String getVoto() {
            return voto;
        }

        public void setVoto(String voto) {
            this.voto = voto;
        }

        public String getMotivo() {
            return motivo;
        }

        public void setMotivo(String motivo) {
            this.motivo = motivo;
        }

        public boolean isConfirmou() {
            return confirmou;
        }

        public void setConfirmou(boolean confirmou) {
            this.confirmou = confirmou;
        }
    }

    private String txId;
    private String estado;
    private String decisao;
    private List<Participante> participantes;

    /** Usado pelo Jackson ao carregar o arquivo de estado. */
    public Coordenacao() {
    }

    public Coordenacao(String txId, String estado, List<Participante> participantes) {
        this.txId = txId;
        this.estado = estado;
        this.participantes = participantes;
    }

    public String getTxId() {
        return txId;
    }

    public void setTxId(String txId) {
        this.txId = txId;
    }

    public String getEstado() {
        return estado;
    }

    public void setEstado(String estado) {
        this.estado = estado;
    }

    public String getDecisao() {
        return decisao;
    }

    public void setDecisao(String decisao) {
        this.decisao = decisao;
    }

    public List<Participante> getParticipantes() {
        return participantes;
    }

    public void setParticipantes(List<Participante> participantes) {
        this.participantes = participantes;
    }
}
