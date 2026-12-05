package br.pucminas.iceibank.serverless;

import java.net.URI;

import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClientBuilder;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;

// Classe criada pela IA para montar os clientes S3 e DynamoDB das duas funcoes Lambda.

/**
 * Clientes S3 e DynamoDB usados pelas funcoes. No LocalStack, a variavel
 * AWS_ENDPOINT_URL aponta para o emulador; na AWS real ela nao existe e o SDK
 * usa os enderecos oficiais.
 */
final class ClientesAws {

    static final String BUCKET = variavel("BUCKET", "iceibank-comprovantes");
    static final String TABELA = variavel("TABELA", "comprovantes");
    private static final String ENDPOINT = variavel("AWS_ENDPOINT_URL", "");

    private ClientesAws() {
    }

    static S3Client s3() {
        S3ClientBuilder construtor = S3Client.builder();
        if (!ENDPOINT.isEmpty()) {
            // forcePathStyle: necessario para o S3 funcionar contra um endpoint local
            construtor.endpointOverride(URI.create(ENDPOINT)).forcePathStyle(true);
        }
        return construtor.build();
    }

    static DynamoDbClient dynamo() {
        DynamoDbClientBuilder construtor = DynamoDbClient.builder();
        if (!ENDPOINT.isEmpty()) {
            construtor.endpointOverride(URI.create(ENDPOINT));
        }
        return construtor.build();
    }

    static String chaveNoS3(String txId) {
        return "comprovantes/" + txId + ".json";
    }

    private static String variavel(String nome, String padrao) {
        String valor = System.getenv(nome);
        return valor == null || valor.isBlank() ? padrao : valor;
    }
}
