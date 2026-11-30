package br.pucminas.iceibank.agencia.service;

import br.pucminas.iceibank.agencia.entities.Conta;

// Classe criada pela IA para calcular o saldo disponivel da conta.

/** Equivalente ao saldo.js do roteiro. */
public final class Saldo {

    private Saldo() {
    }

    /**
     * Saldo que realmente pode ser gasto agora: o saldo menos o que esta
     * reservado por transacoes distribuidas que ainda nao terminaram.
     */
    public static double saldoDisponivel(Conta conta) {
        return conta.getSaldo() - conta.getReservado();
    }
}
