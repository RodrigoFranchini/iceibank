#!/bin/sh
# Cria, dentro do LocalStack, os recursos "AWS" do ICEIBank.
# Rode UMA vez a cada vez que o LocalStack subir (ele nao guarda estado entre
# reinicios):  docker compose exec localstack sh /scripts/init.sh
# Antes, gere o pacote das funcoes: mvn -q -f serverless/pom.xml package
set -e
CONTA=000000000000
REGIAO=us-east-1
PACOTE=fileb:///serverless/comprovantes.jar

echo "Criando topico SNS, fila SQS e a inscricao entre eles..."
awslocal sns create-topic --name iceibank-transferencias-concluidas
# Funcionalidade adicional: dead-letter queue. Mensagem que falha 3 vezes sai da
# fila principal e vai para comprovantes-dlq, para inspecao, em vez de voltar para sempre.
awslocal sqs create-queue --queue-name comprovantes-dlq
cat > /tmp/fila-comprovantes.json <<JSON
{"RedrivePolicy": "{\"deadLetterTargetArn\":\"arn:aws:sqs:$REGIAO:$CONTA:comprovantes-dlq\",\"maxReceiveCount\":\"3\"}"}
JSON
awslocal sqs create-queue --queue-name comprovantes --attributes file:///tmp/fila-comprovantes.json
awslocal sns subscribe \
  --topic-arn arn:aws:sns:$REGIAO:$CONTA:iceibank-transferencias-concluidas \
  --protocol sqs \
  --notification-endpoint arn:aws:sqs:$REGIAO:$CONTA:comprovantes \
  --attributes RawMessageDelivery=true

echo "Criando bucket S3 e tabela DynamoDB..."
awslocal s3 mb s3://iceibank-comprovantes
awslocal dynamodb create-table \
  --table-name comprovantes \
  --attribute-definitions AttributeName=txId,AttributeType=S \
  --key-schema AttributeName=txId,KeyType=HASH \
  --billing-mode PAY_PER_REQUEST

echo "Criando o papel (IAM) e a funcao gerar-comprovante, e ligando a fila a ela..."
awslocal iam create-role \
  --role-name lambda-role \
  --assume-role-policy-document '{"Version":"2012-10-17","Statement":[{"Effect":"Allow","Principal":{"Service":"lambda.amazonaws.com"},"Action":"sts:AssumeRole"}]}'
# Java: a partida a frio e mais lenta que no Node.js, por isso timeout de 30s e 512 MB
awslocal lambda create-function \
  --function-name gerar-comprovante \
  --runtime java21 \
  --handler br.pucminas.iceibank.serverless.GerarComprovante::handleRequest \
  --timeout 30 \
  --memory-size 512 \
  --role arn:aws:iam::$CONTA:role/lambda-role \
  --zip-file $PACOTE \
  --environment "Variables={BUCKET=iceibank-comprovantes,TABELA=comprovantes}"
awslocal lambda wait function-active-v2 --function-name gerar-comprovante
awslocal lambda create-event-source-mapping \
  --function-name gerar-comprovante \
  --event-source-arn arn:aws:sqs:$REGIAO:$CONTA:comprovantes \
  --batch-size 5 \
  --function-response-types ReportBatchItemFailures

echo "Criando a funcao consultar-comprovante e o API Gateway (GET /comprovantes/{txId})..."
awslocal lambda create-function \
  --function-name consultar-comprovante \
  --runtime java21 \
  --handler br.pucminas.iceibank.serverless.ConsultarComprovante::handleRequest \
  --timeout 30 \
  --memory-size 512 \
  --role arn:aws:iam::$CONTA:role/lambda-role \
  --zip-file $PACOTE \
  --environment "Variables={BUCKET=iceibank-comprovantes,TABELA=comprovantes}"
awslocal lambda wait function-active-v2 --function-name consultar-comprovante

# _custom_id_ fixa o id da API no LocalStack, para a URL nao mudar a cada reinicio
API=$(awslocal apigateway create-rest-api --name iceibank-comprovantes \
  --tags _custom_id_=comprovantes --query id --output text)
RAIZ=$(awslocal apigateway get-resources --rest-api-id $API --query 'items[?path==`/`].id' --output text)
COMPROVANTES=$(awslocal apigateway create-resource --rest-api-id $API --parent-id $RAIZ \
  --path-part comprovantes --query id --output text)
TXID=$(awslocal apigateway create-resource --rest-api-id $API --parent-id $COMPROVANTES \
  --path-part '{txId}' --query id --output text)
awslocal apigateway put-method --rest-api-id $API --resource-id $TXID \
  --http-method GET --authorization-type NONE
# AWS_PROXY: o API Gateway repassa a requisicao inteira para a Lambda e devolve a resposta dela
awslocal apigateway put-integration --rest-api-id $API --resource-id $TXID \
  --http-method GET --type AWS_PROXY --integration-http-method POST \
  --uri arn:aws:apigateway:$REGIAO:lambda:path/2015-03-31/functions/arn:aws:lambda:$REGIAO:$CONTA:function:consultar-comprovante/invocations
awslocal lambda add-permission --function-name consultar-comprovante \
  --statement-id api-gateway --action lambda:InvokeFunction --principal apigateway.amazonaws.com \
  --source-arn "arn:aws:execute-api:$REGIAO:$CONTA:$API/*/GET/comprovantes/*"
awslocal apigateway create-deployment --rest-api-id $API --stage-name dev

echo "Pronto. Consulta de comprovante:"
echo "  http://localhost:4566/_aws/execute-api/$API/dev/comprovantes/<txId>"
