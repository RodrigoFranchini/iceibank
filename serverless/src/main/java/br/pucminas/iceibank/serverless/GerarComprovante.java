package br.pucminas.iceibank.serverless;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse.BatchItemFailure;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.amazonaws.services.lambda.runtime.events.SQSEvent.SQSMessage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.s3.S3Client;

// Classe criada pela IA para gerar o comprovante de cada transferencia (S3 + DynamoDB), equivalente ao gerar-comprovante/index.mjs do roteiro.

/**
 * Funcao Lambda acionada por uma fila SQS. Cada mensagem e o resultado de uma
 * transferencia (publicado pela agencia coordenadora via SNS). Para cada uma:
 *   1. grava o comprovante (JSON) em um bucket S3;
 *   2. registra um indice no DynamoDB, com chave txId.
 * SQS entrega "pelo menos uma vez", entao a funcao precisa ser IDEMPOTENTE.
 */
public class GerarComprovante implements RequestHandler<SQSEvent, SQSBatchResponse> {

    // Criados uma vez por ambiente de execucao e reaproveitados entre invocacoes
    private static final S3Client S3 = ClientesAws.s3();
    private static final DynamoDbClient DYNAMO = ClientesAws.dynamo();
    private static final ObjectMapper JSON = new ObjectMapper();

    @Override
    public SQSBatchResponse handleRequest(SQSEvent evento, Context contexto) {
        List<BatchItemFailure> falhas = new ArrayList<>();
        for (SQSMessage registro : evento.getRecords()) {
            try {
                processar(registro.getBody());
            } catch (Exception erro) {
                contexto.getLogger().log("falha ao processar " + registro.getMessageId() + ": " + erro);
                falhas.add(new BatchItemFailure(registro.getMessageId())); // so esta mensagem volta para a fila
            }
        }
        return new SQSBatchResponse(falhas);
    }

    private void processar(String corpo) throws Exception {
        JsonNode ev = lerEvento(corpo);
        String txId = ev.get("txId").asText();
        String emitidoEm = Instant.now().toString();

        ObjectNode comprovante = ((ObjectNode) ev.deepCopy())
                .put("emitidoEm", emitidoEm)
                .put("mensagem", ev.get("resultado").asText().equals("COMMIT")
                        ? "Transferencia concluida."
                        : "Transferencia nao realizada.");
        S3.putObject(pedido -> pedido
                        .bucket(ClientesAws.BUCKET)
                        .key(ClientesAws.chaveNoS3(txId))
                        .contentType("application/json"),
                RequestBody.fromString(JSON.writeValueAsString(comprovante)));

        try {
            DYNAMO.putItem(pedido -> pedido
                    .tableName(ClientesAws.TABELA)
                    .item(Map.of(
                            "txId", AttributeValue.fromS(txId),
                            "resultado", AttributeValue.fromS(ev.get("resultado").asText()),
                            "valor", AttributeValue.fromN(ev.get("valor").asText()),
                            "idOrigem", AttributeValue.fromN(ev.get("idOrigem").asText()),
                            "idDestino", AttributeValue.fromN(ev.get("idDestino").asText()),
                            "emitidoEm", AttributeValue.fromS(emitidoEm)))
                    .conditionExpression("attribute_not_exists(txId)")); // reentrega da mesma mensagem: ignora
        } catch (ConditionalCheckFailedException jaExiste) {
            // o indice desta transacao ja foi gravado por uma entrega anterior
        }
    }

    private static JsonNode lerEvento(String corpo) throws Exception {
        JsonNode externo = JSON.readTree(corpo);
        // Sem "raw message delivery", o SNS embrulha o evento em um envelope com o campo Message.
        return externo.has("Message") ? JSON.readTree(externo.get("Message").asText()) : externo;
    }
}
