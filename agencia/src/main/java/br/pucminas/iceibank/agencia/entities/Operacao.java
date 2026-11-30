package br.pucminas.iceibank.agencia.entities;

// Classe criada pela IA para representar a parte de uma transferencia que cabe a um participante do 2PC.

/** tipo e "DEBITO" ou "CREDITO". */
public record Operacao(String tipo, int idConta, double valor) {
}
