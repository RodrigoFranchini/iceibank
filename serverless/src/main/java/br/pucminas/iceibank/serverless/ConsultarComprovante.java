package br.pucminas.iceibank.serverless;

import java.util.Map;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;

import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.s3.S3Client;

// Classe criada pela IA para consultar o comprovante de uma transferencia pelo txId, exposta pelo API Gateway.

/**
 * Funcao Lambda atras do API Gateway: GET /comprovantes/{txId}.
 *   1. consulta o indice no DynamoDB (chave txId); se nao existir, devolve 404;
 *   2. se existir, le o comprovante completo no S3 e devolve 200.
 */
public class ConsultarComprovante
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final S3Client S3 = ClientesAws.s3();
    private static final DynamoDbClient DYNAMO = ClientesAws.dynamo();
    private static final Map<String, String> CABECALHOS = Map.of("Content-Type", "application/json");

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent requisicao, Context contexto) {
        Map<String, String> parametros = requisicao.getPathParameters();
        String txId = parametros == null ? null : parametros.get("txId");
        if (txId == null || txId.isBlank()) {
            return resposta(400, "{\"erro\":\"Informe o txId.\"}");
        }

        boolean existe = DYNAMO.getItem(pedido -> pedido
                .tableName(ClientesAws.TABELA)
                .key(Map.of("txId", AttributeValue.fromS(txId)))).hasItem();
        if (!existe) {
            return resposta(404, "{\"erro\":\"Comprovante nao encontrado.\",\"txId\":\"" + txId + "\"}");
        }

        String comprovante = S3.getObjectAsBytes(pedido -> pedido
                .bucket(ClientesAws.BUCKET)
                .key(ClientesAws.chaveNoS3(txId))).asUtf8String();
        return resposta(200, comprovante);
    }

    private static APIGatewayProxyResponseEvent resposta(int status, String corpo) {
        return new APIGatewayProxyResponseEvent()
                .withStatusCode(status)
                .withHeaders(CABECALHOS)
                .withBody(corpo);
    }
}
