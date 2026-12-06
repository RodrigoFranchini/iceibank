# ICEIBank

Sistema bancário simplificado, desenvolvido para a disciplina de Laboratório de
Desenvolvimento de Aplicações Móveis e Distribuídas (PUC Minas).

O banco é dividido em agências: cada agência é uma partição independente de
contas (`id_conta % número_de_agências`). O projeto evolui em 4 sprints, cada
uma aplicando um conceito de Sistemas Distribuídos diferente. **Este
repositório está no Sprint 3**: as agências elegem uma líder entre si
(algoritmo de Bully com heartbeat e failover automático) e nasce o app Flutter,
offline-first, que usa o relógio vetorial do Sprint 2 para detectar conflito ao
sincronizar operações feitas sem conexão.

## Stack

- **Backend:** Java 21 + Spring Boot 3.5 (Maven)
- **Mensageria:** RabbitMQ (Spring AMQP), via CloudAMQP ou Docker local
- **Frontend:** React + TypeScript (Vite)
- **Mobile:** Flutter (http, shared_preferences, Hive, connectivity_plus)
- **Autenticação:** JWT (jjwt)

## RabbitMQ

A agência **não sobe** sem a variável de ambiente `RABBITMQ_URL` (ela contém
usuário e senha do broker, por isso nunca vai para o repositório).

- **CloudAMQP:** crie uma instância (plano Little Lemur, gratuito) e copie a
  AMQP URL (`amqps://usuario:senha@host.cloudamqp.com/vhost`).
- **Alternativa local (Docker):**

  ```bash
  docker run -d --name rabbitmq-iceibank -p 5672:5672 -p 15672:15672 rabbitmq:3-management
  ```

  Nesse caso `RABBITMQ_URL=amqp://localhost` e o RabbitMQ Manager fica em
  `http://localhost:15672` (usuário/senha `guest`/`guest`).

Topologia criada pelas agências ao subir:

| Elemento | Nome | Observação |
|---|---|---|
| Exchange (topic, durável) | `iceibank.eventos` | |
| Fila (durável) | `fila-agencia-{0,1,2}` | cada agência declara e consome a sua |
| Binding | `agencia.<id>.creditar` → `fila-agencia-<id>` | |
| Fila (durável) | `fila-auditoria` | funcionalidade adicional, binding `agencia.#` |

## Como rodar o backend com Docker (Sprint 4)

Crie um arquivo `.env` na raiz (não versionado) com o segredo das rotas
internas, `TOKEN_INTERNO=troque-este-segredo`, e suba as 3 agências e o
RabbitMQ:

```bash
docker compose up --build
```

Estado e logs de cada agência ficam no volume `dados-<id>`.
`docker compose down` mantém os volumes; `docker compose down -v` apaga.

## Nuvem local com LocalStack (Sprint 4, Parte F)

A líder publica o resultado de cada transferência num tópico SNS (só se
`SNS_TOPIC_ARN` estiver definido). O caminho é SNS → fila SQS → Lambda
`gerar-comprovante`, que grava o comprovante no S3 e um índice no DynamoDB. A
Lambda `consultar-comprovante`, atrás de um API Gateway, devolve o comprovante
pelo `txId`. As duas funções são em Java, em `serverless/`.

1. Complete o `.env` usando o [`.env.example`](.env.example) como modelo
   (`LOCALSTACK_AUTH_TOKEN` e `SNS_TOPIC_ARN`).
2. Gere o pacote das funções (`serverless/build/comprovantes.jar`):

```bash
mvn -q -f serverless/pom.xml package
```

3. Suba tudo, incluindo o LocalStack, e confira a saúde dele:

```bash
docker compose --profile nuvem up --build -d
```

```bash
curl http://localhost:4566/_localstack/health
```

4. Crie os recursos (a cada vez que o LocalStack subir, porque ele não guarda
   estado):

```bash
docker compose exec localstack sh /scripts/init.sh
```

5. Depois de uma transferência, confira o resultado:

```bash
docker compose exec localstack awslocal s3 ls s3://iceibank-comprovantes/comprovantes/
```

```bash
docker compose exec localstack awslocal dynamodb scan --table-name comprovantes
```

```bash
curl http://localhost:4566/_aws/execute-api/comprovantes/dev/comprovantes/<txId>
```

Mensagens que a Lambda não consegue processar 3 vezes vão para a fila
`comprovantes-dlq` (funcionalidade adicional do Sprint 4), para inspeção:

```bash
docker compose exec localstack awslocal sqs receive-message --queue-url http://localhost:4566/000000000000/comprovantes-dlq
```

A primeira execução de cada Lambda demora alguns segundos (partida a frio do
Java). Se o LocalStack estiver fora do ar, a transferência conclui do mesmo
jeito e a líder registra `NUVEM_PUBLICACAO_FALHOU`.

## Como rodar o backend sem Docker

Cada agência é o mesmo código, identificada por `--iceibank.id` (0, 1 ou 2).
A porta é calculada automaticamente a partir do id. Em **cada** terminal:

```bash
export RABBITMQ_URL="amqps://..."          # PowerShell: $env:RABBITMQ_URL="amqps://..."
export TOKEN_INTERNO="troque-este-segredo"  # o mesmo nas 3 agencias
cd agencia
mvn spring-boot:run -Dspring-boot.run.arguments="--iceibank.id=0"   # porta 4000
mvn spring-boot:run -Dspring-boot.run.arguments="--iceibank.id=1"   # porta 4001
mvn spring-boot:run -Dspring-boot.run.arguments="--iceibank.id=2"   # porta 4002
```

## Como rodar o frontend

```bash
cd frontend
npm install
npm run dev
```

Acesse `http://localhost:5173`. A tela permite escolher qual agência é a
"porta de entrada" (URL base).

## Login

Credencial fixa (não há modelo de usuário):

- **usuário:** `admin`
- **senha:** `admin123`

## Principais endpoints

Todas as rotas abaixo, exceto `/auth/login` e `/health`, exigem
`Authorization: Bearer <token>`.

| Método | Rota | Descrição |
|---|---|---|
| POST | `/auth/login` | Login, retorna token JWT |
| POST | `/contas` | Cria conta |
| GET | `/contas/{id}` | Consulta saldo |
| POST | `/contas/{id}/depositar` | Depósito |
| POST | `/contas/{id}/sacar` | Saque |
| POST | `/transferencias` | Transferência (2PC), em qualquer agência |
| POST | `/contas/{id}/sincronizar` | Aplica operação feita offline pelo app (409 se o vetor mudou) |
| GET | `/health` | Health-check público (id da agência + status) |
| GET | `/status` | Health-check protegido (relógio vetorial + total de contas) |

`GET /contas/{id}` também devolve `vetorAtual` (relógio vetorial da agência no
momento da leitura), que o app guarda para sincronizar depois.

Rotas internas (exigem o cabeçalho `x-token-interno`, exceto `GET /bully/lider`):

| Método | Rota | Descrição |
|---|---|---|
| POST | `/bully/eleicao` | Recebe `{origemId, vetorEnvio}`; o 200 é o "OK" e a agência inicia a própria eleição |
| POST | `/bully/coordenador` | Recebe `{liderId, vetorEnvio}` e passa a reconhecer essa líder |
| POST | `/2pc/preparar` | Fase 1: recebe `{txId, operacao, coordenador}` e vota SIM (reservando o valor do débito) ou NAO |
| POST | `/2pc/decidir` | Fase 2: recebe `{txId, decisao}` e aplica (COMMIT) ou descarta (ABORT) |
| POST | `/2pc/coordenar` | Pede para a líder coordenar uma transferência (409 se não for a líder) |
| GET | `/2pc/status/{txId}` | Decisão da transação, para participante em dúvida |
| GET | `/2pc/transacoes` | Estado das transações gravado nesta agência |
| GET | `/bully/lider` | Pública (usada pelo app): `{idAgencia, liderAtual}` (`liderAtual` null = eleição em andamento) |

A rota `/contas/{id}/creditar-remoto` do Sprint 1 foi removida: o crédito
entre agências agora chega pela fila.

## Transferência (Sprint 4: Two-Phase Commit)

1. Qualquer agência recebe `POST /transferencias` e encaminha para a líder
   eleita pelo Bully, que é a coordenadora (`/2pc/coordenar`).
2. **Votação:** a coordenadora pergunta às agências do débito e do crédito
   (`/2pc/preparar`). Quem vota SIM grava a promessa em disco; no débito o
   valor fica reservado. Sem resposta em 2s conta como NAO.
3. **Decisão:** COMMIT só se todos votaram SIM. A decisão é gravada em disco
   antes de ser enviada (`/2pc/decidir`) e reenviada a cada 3s até todos
   confirmarem.
4. **Recuperação:** ao subir, a coordenadora aborta as transações sem decisão
   (aborto presumido); o participante em dúvida consulta `/2pc/status/{txId}`
   a cada 3s.

Respostas: `200` (COMMIT), `422` (ABORT, com os motivos) e `503` (sem líder ou
coordenadora inacessível).

Estado das transações em cada agência (com as 3 no ar):

```bash
cd agencia
TOKEN_INTERNO=troque-este-segredo mvn -q spring-boot:run -Dspring-boot.run.main-class=br.pucminas.iceibank.agencia.Transacoes
```

## Linha do tempo unificada

Depois de gerar eventos com as agências, para mesclar os
`data/eventos-agencia-*.jsonl` numa linha do tempo e listar os pares de
eventos **causais** e **concorrentes** entre agências (comparando os relógios
vetoriais):

```bash
cd agencia
mvn spring-boot:run -Dspring-boot.run.main-class=br.pucminas.iceibank.agencia.MesclarLogs
```

## Eleição de líder (Sprint 3)

Ao subir, cada agência inicia uma eleição (Bully): pergunta às agências de id
maior; se nenhuma responder em 1s ela vira líder e anuncia a todas. A cada 3s
o heartbeat consulta `/bully/lider` na líder; se ela não responder, a agência
registra `LIDER_NAO_RESPONDEU` e inicia nova eleição. A líder era só
informativa no Sprint 3 e coordena o 2PC a partir do Sprint 4.

Funcionalidade adicional: os dois tempos são configuráveis por variável de
ambiente (o terminal mostra `[Bully] timeout=...ms, heartbeat=...ms` ao subir):

```bash
export BULLY_HEARTBEAT_MS=1000   # padrao 3000
export BULLY_TIMEOUT_MS=500      # padrao 1000
```

Histórico de lideranças a partir dos logs das 3 agências:

```bash
cd agencia
mvn spring-boot:run -Dspring-boot.run.main-class=br.pucminas.iceibank.agencia.HistoricoLideranca
```

## App mobile (Sprint 3)

```bash
cd app_mobile
flutter pub get
flutter run            # com um emulador Android (ou simulador iOS) aberto
```

Login `admin`/`admin123`. O campo "Host das agências" vem com `10.0.2.2` no
emulador Android (o `localhost` do computador) e `localhost` no simulador iOS;
a agência N responde na porta 4000 + N e cada conta é consultada na agência
`id % 3`.

- **Painel de liderança:** consulta `/bully/lider` a cada 3s, tentando as
  outras agências se a consultada não responder.
- **Offline-first:** saldo e `vetorAtual` de cada conta consultada ficam em
  cache (Hive). Depósito/saque sem conexão vai para uma fila de pendentes, com
  saldo provisório na tela, e é sincronizado sozinho (`/sincronizar`) quando a
  conexão volta. Em conflito (409) a operação fica marcada e o app mostra o
  saldo real com as opções Descartar e Reenviar.

## Limitações conhecidas

- **Bloqueio do 2PC:** se a coordenadora cair depois dos votos SIM, o valor
  fica reservado até ela voltar.
- **Relógio vetorial em memória:** as contas são persistidas em disco, mas o
  vetor volta para zero quando a agência reinicia.
- **Conflito por agência, não por conta:** qualquer evento da agência (até de
  outra conta ou das mensagens do Bully) muda o vetor, então a sincronização
  offline pode recusar uma operação que não tinha conflito real.
- **Comprovante pode se perder:** se a nuvem estiver fora do ar, ou se a
  líder cair entre gravar a decisão e publicar o evento, o comprovante daquela
  transferência não é gerado (não há outbox).
- **Testes gravam em `data/`:** o `mvn test` sobe a aplicação, que já inicia
  uma eleição e grava eventos em `data/eventos-agencia-0.jsonl`.

## Documentação do sprint

- Respostas e justificativas de design: [`RESPOSTAS.md`](RESPOSTAS.md)
- Evidências de teste: [`evidencias/sprint1/`](evidencias/sprint1),
  [`evidencias/sprint2/`](evidencias/sprint2),
  [`evidencias/sprint3/`](evidencias/sprint3) e
  [`evidencias/sprint4/`](evidencias/sprint4)

## Nota de transparência: uso de IA

Assim como previsto no roteiro, ferramentas de IA foram utilizadas neste
sprint, de forma responsável, para apoiar a revisão de código, geração de
alguns arquivos e documentação. Quando a IA foi usada para criar código diretamente, o
arquivo correspondente traz um comentário declarando esse uso. 
