# Respostas 

### Parte B

1. O relógio utiliza de max(contador_local, timestampRecebido) + 1, pois a função evita que o relógio tenha retrocesso, o + 1 garante incremento somente depois do envio.
2. O valor da agência com maior número de eventos é refletido para as agências com número menor.


### Parte D

1. O relógio local só precisa de chamar a função eventoLocal() que já garante a ordem. Entre agências, cada um tem relógio próprio e precisa escutar o relógio das demais para registrar o timestamp da operação.
2. Não, isso quebra o esperado de uma transação bancária, o dinheiro some do sistema.
3. A agência só garantir a operação quando ela foi validada nas demais ou estorno pro cliente se a operação não concluir.

### 10.2 Parte 3

- Concorrentes, não há comunicação entre as agências direta. A ordem do campo horaParede não bate com Lamport que seria 0 -> 1 -> 2, mas aparece 1 primeiro.

### Parte E

1. ?
2. Não é suficiente, Lamport não distingue A concorrente de B ou A antes de B quando os timestamp diferem.

### Parte F

1. Autenticação responde quem é o usuário no sistema. Autorização da acesso ao usuário no sistema. Um usuário com um token de outro usuário consegue acesso em um sistema sem autorização, pois não existe sistema de dono da conta.
2. O sistema fica mais escalável sem ter que validar toda requisição com uma busca no banco de dados, podendo consultar a chave secreta sem precisar consultar nenhum outro registro.
3. Qualquer pessoa consegue forjar o token e acessar a agência.

### Parte G

1. Salva no localStorage do browser.
2. O usuário ve a mensagem de token expirado.
3. Model é a conta, View o jsx etornado e Controller é as funções. Porém não há separação em camadas

---

# Sprint 2

### 6.4

1. Com 10 agências o vetor passa a ter 10 posições, uma para cada agência. Ele cresce com o número de agências e não com o número de eventos, mas toda mensagem e toda linha do log carregam o vetor inteiro.
2. [3,1,0] aconteceu antes de [3,2,0], todas as posições do primeiro são menores ou iguais às do segundo. No teste o crédito na agência 1 ficou [3,2,0] depois de receber [3,0,0] da agência 0.
3. São concorrentes, cada um é maior em uma posição (3 > 1 na primeira e 3 > 1 na segunda), então um não sabia do outro. Com Lamport não dá para ver isso.

### 7.5

1. Com a agência 1 fora a transferência respondeu 200 e a mensagem ficou guardada na fila-agencia-1. Quando a agência 1 voltou ela consumiu a mensagem na hora, mas a conta 4 não existia mais porque fica em memória, então deu CREDITO_REMOTO_FALHOU. A conta 3 ficou com 50, o dinheiro some do sistema igual no Sprint 1.
2. Melhorou que a origem não precisa que o destino esteja no ar e nem saber a porta dele, só a routing key, e a mensagem não se perde. Continua sem confirmação do crédito para a origem, sem estorno quando o crédito falha e o RabbitMQ virou um ponto único de falha.
3. Em parte não, o listener não é uma rota HTTP e para publicar na fila precisa do usuário e senha do RabbitMQ. Mas quem tiver a RABBITMQ_URL consegue publicar um crédito falso, as 3 agências usam a mesma credencial e a mensagem não é assinada.

### 8.3

1. Comparar o vetor posição por posição. Se cada um é maior em pelo menos uma posição nenhum evento sabia do outro, então são concorrentes.
2. agencia-0 CRIAR_CONTA [1,0,0] || agencia-2 CRIAR_CONTA [0,0,1], as contas foram criadas ao mesmo tempo sem comunicação entre as agências 0 e 2. Já o débito [2,0,0] e o crédito [3,2,0] aparecem como causais e não como concorrentes.
3. Comparar todos os pares é O(n²), com 10 eventos são 45 pares e com 10 mil são uns 50 milhões. Serve para poucos logs, para escalar teria que comparar só eventos da mesma conta ou de um intervalo de tempo.

### Funcionalidade adicional

Fila de auditoria. A fila-auditoria está ligada na exchange com o binding agencia.#, então recebe uma cópia de toda mensagem entre agências. As 3 agências consomem a mesma fila e quem pegar a mensagem grava no data/auditoria.jsonl. Escolhi por ser a mais simples e mostrar o topic exchange mandando a mesma mensagem para duas filas sem mudar quem publica. Para testar é só fazer transferências entre agências diferentes e olhar o data/auditoria.jsonl e a fila-auditoria no RabbitMQ Manager com 3 consumidores.

---

# Sprint 3

### 5.5

1. O maior ID é só uma regra que todas as agências conhecem, assim ninguém precisa negociar quem vence. Se fosse o menor também funcionaria, só mudaria a líder (a agência 0), o importante é todas usarem a mesma regra.
2. É esperado. Na subida as agências ainda não se enxergam e cada eleição recebida faz a agência iniciar a própria eleição, então o TORNOU_LIDER aparece mais de uma vez. No teste a agência 2 apareceu 4 vezes como TORNOU_LIDER e no fim as 3 responderam liderAtual 2.
3. Para este projeto não, roda em localhost e a líder ainda é só informativa. Em um sistema real sim, qualquer um poderia ficar disparando eleições ou mandar um coordenador falso e virar líder, e no Sprint 4 a líder vai coordenar as transações.

### 6.4

1. Com 100ms a queda é detectada quase na hora, mas são 10 requisições por segundo por agência e uma resposta um pouco lenta já vira eleição. Com 60s quase não usa rede, mas o sistema pode ficar até 1 minuto com uma líder fora do ar sem perceber.
2. Não é desejável. A líder pode estar no meio de uma operação, como coordenar uma transação no Sprint 4, e a troca deixa a operação pela metade. Seria melhor a agência que voltou aceitar a líder atual.
3. A agência acha que a líder caiu sem ela ter caído, esquece a líder e começa outra eleição. Pode ficar trocando de líder sem necessidade ou ter duas agências se achando líder até a próxima rodada.

### 7.3

1. Na subida apareceram 4 TORNOU_LIDER, todos da agência 2, então a liderança não trocou de mãos, mas foi anunciada 4 vezes. O resultado é o mesmo, mas custa mensagens a mais na rede, eventos a mais no log e no vetor, e alguns instantes sem líder definida.

### 8.3

1. O app consulta a cada 3 segundos, o mesmo tempo do heartbeat das agências. Consultar mais rápido não adianta porque as agências demoram esse tempo para perceber a queda, e só gastaria bateria e rede do celular.
2. O app mostra o que a agência que respondeu falou, então pode mostrar a líder antiga por alguns segundos. Não é um problema, na próxima consulta já corrige, e a líder ainda é só informativa.
3. Foi reaproveitado a mesma API, o login com JWT, guardar o token e mostrar o erro que a API devolve. No mobile precisou pensar em ficar sem conexão, guardar os dados no aparelho, fila de operações pendentes e mandar cada conta para a agência dona dela (id % 3), no web era uma URL só.

### 9.6

1. O saldo pode voltar ao mesmo valor, um depósito de 50 e um saque de 50 por exemplo, e parecer que nada mudou. O vetor sempre aumenta a cada evento, então mostra que aconteceu alguma coisa mesmo com o saldo igual.
2. O vetor é da agência e não da conta, qualquer evento aumenta ele, até de outra conta ou das mensagens do Bully. É mais simples porque o vetor já existia. Para ser por conta teria que guardar uma versão em cada conta e comparar só ela.
3. Perguntar ao usuário. Descartar sozinho perde a operação sem ele saber e reenviar sozinho pode sacar de um saldo que já mudou. No app a operação fica como conflito, mostra o saldo real e os botões Descartar e Reenviar.

### 10.3

1. Hive, porque é simples e guarda um Map direto sem precisar de SQL. Considerei o sqflite, que precisa criar tabela, e o shared_preferences, que só guarda valores simples e já é usado para o token.
2. A operação ficou vermelha na lista de pendentes como conflito, com a mensagem de que a conta mudou enquanto o app estava offline e o saldo real, e o saldo da tela foi atualizado com o valor da agência. Escolhi deixar o usuário decidir entre Descartar e Reenviar, porque num banco reaplicar sozinho pode deixar a conta negativa.
3. O usuário pode achar que o dinheiro já entrou ou saiu e depois a operação ser recusada, por exemplo sacar contando com um depósito que ainda não foi aplicado. O app mostra o saldo provisório separado com o aviso de pendente e não deixa sacar offline mais que o saldo provisório.

### Funcionalidade adicional

Timeout configurável. O intervalo do heartbeat e o timeout das chamadas do Bully saem do código e vêm das variáveis de ambiente BULLY_HEARTBEAT_MS e BULLY_TIMEOUT_MS (padrão 3000 e 1000, igual ao roteiro). Escolhi por ser a mais simples e ajudar a ver o trade-off da pergunta 6.4. Para testar é só subir as agências com BULLY_HEARTBEAT_MS=1000 e BULLY_TIMEOUT_MS=500, conferir a linha [Bully] timeout=500ms, heartbeat=1000ms no terminal e derrubar a líder, a nova líder aparece mais rápido.

---

# Sprint 4

### 5.10

1. Sobrescrever direto apaga o conteúdo antigo antes de terminar de gravar o novo. Se a agência cair no meio fica um JSON pela metade, a agência não consegue ler e perde todas as contas, não só a última operação. Com o temporário, o fsync e o rename, no disco fica sempre o estado antigo inteiro ou o novo inteiro. No teste derrubei a agência 2 com kill no meio de vários depósitos, sobrou um estado-agencia-2.json.tmp no volume e, ao voltar, o saldo tinha todos os depósitos que responderam 200.
2. As contas somem, o down remove o container e o disco dele vai junto, no up a agência começa com o mapa vazio. No meio de um 2PC o participante esqueceria o voto SIM e a reserva, o coordenador decide pelo commit contando com a promessa e o participante não sabe mais o que aplicar. Uma agência aplica a parte dela e a outra não, o dinheiro some ou aparece do nada e a atomicidade é quebrada.
3. Sim. No cenário 2 da Parte D a agência 1 estava em [31,28,107], caiu e voltou em [0,3,0]. Um evento novo com [0,3,0] parece ter acontecido antes de um evento antigo com [31,28,107], a ordem fica invertida no log. Também atrapalha o offline do Sprint 3, o vetor pode repetir um valor antigo e um conflito passar sem ser detectado. Correção simples é salvar o vetor no mesmo arquivo de estado e carregar ao subir.
4. O token só diz que quem chamou conhece o segredo, não diz qual agência é. Quem descobrir pode chamar qualquer rota de qualquer agência, ele passa em texto puro no HTTP, não expira e para trocar tem que mudar nas 3 ao mesmo tempo. Uma requisição capturada também pode ser repetida. O mais robusto é TLS mútuo, cada agência com o próprio certificado e tráfego criptografado, junto com uma rede privada para as rotas internas nem ficarem visíveis de fora.

### 6.6

1. O SIM é uma promessa e o coordenador decide contando com ela. Se gravasse depois e a agência caísse entre responder e gravar, ela voltaria sem a reserva e sem saber da transação. O coordenador decide COMMIT, o dinheiro pode já ter sido sacado por outra operação e o participante responde que a transação é desconhecida. Um lado aplica e o outro não.
2. Receber a mesma mensagem duas vezes tem o mesmo efeito de receber uma. O preparar repetido devolve o mesmo voto sem reservar de novo e o decidir repetido não mexe em quem já saiu do PREPARADO. É obrigatório porque, se a resposta se perde ou a agência cai, o coordenador não sabe se a mensagem chegou e a única saída é reenviar. Sem isso um COMMIT repetido debitaria duas vezes.
3. Porque o coordenador pode já ter decidido COMMIT e a outra agência já ter creditado, só a mensagem para mim que atrasou. Se eu abortar sozinho o crédito fica feito sem o débito e aparece dinheiro do nada. Decidir commit sozinho também não dá, o outro pode ter votado NAO. O jeito é ficar em dúvida com o valor preso e perguntar ao coordenador.
4. Se debitasse na fase 1 o dinheiro já teria saído antes de saber se a transação vai acontecer, e um ABORT viraria um estorno. Com a reserva o saldo só muda no COMMIT e o ABORT só libera. Sem a reserva, duas transferências de 80 numa conta com 100 passariam as duas na verificação, as duas votariam SIM e o saldo ficaria em -60. Com a reserva a segunda vê disponível 20 e vota NAO.

### 7.4

1. Porque a decisão tem que sobreviver a uma queda antes de alguém agir com base nela. Se comunicasse primeiro e caísse antes de gravar, um participante já poderia ter aplicado o COMMIT, e ao voltar o coordenador não acharia decisão nenhuma, faria o aborto presumido e mandaria ABORT para o outro. Uma agência debita e a outra não credita. Gravando antes, se cair ele volta com a mesma decisão e só reenvia.
2. Se a transação ficou na fase 1 o coordenador nunca gravou a decisão, e ele só comunica depois de gravar, então ninguém recebeu COMMIT nem aplicou nada. Abortar só libera reservas. Presumir COMMIT não é seguro porque algum participante pode ter votado NAO ou nem ter recebido a pergunta, por exemplo sem saldo, e aí um lado aplicaria e o outro não.
3. Não causa problema, os dois papéis são separados. O coordenador chama a própria agência por HTTP igual faz com as outras, com preparar e decidir, e cada papel tem seu registro (coordenacoes e participacoes), mesmo estando no mesmo arquivo. A chamada HTTP fica fora do synchronized, senão a agência esperaria ela mesma. Se ela cair os dois papéis caem juntos, e ao subir o recuperar resolve como coordenadora e o resolverEmDuvida como participante.
4. No Sprint 2 o débito era aplicado antes de saber se o crédito ia dar certo, e com conta inexistente ou falha na publicação o dinheiro sumia. O 2PC dá atomicidade, ou as duas agências aplicam ou nenhuma, mesmo com queda. O custo é latência, são 4 mensagens e várias gravações em disco antes de responder, e disponibilidade, o destino e a líder precisam estar no ar, enquanto no Sprint 2 a mensagem esperava na fila. Se a líder cair depois dos votos o valor fica reservado até ela voltar.

### 8.6 Cenários de falha

Antes dos cenários as contas 0, 1 e 2 (uma em cada agência) estavam com 890, 1110 e 1000, soma 3000. Em todos a transferência é de 100 da conta 0 para a 1, pedida na agência 0, com a agência 2 como líder e o SNS da Parte F ligado. Para cada cenário a agência com a falha foi recriada com `FALHA_2PC_n=<ponto> docker compose up -d agencia-n`. Os horários dos logs estão em UTC.

#### Cenário 1: participante fora do ar na fase 1

- **Feito:** `docker compose stop agencia-1`, transferência, `docker compose start agencia-1`.
- **Esperado:** ABORT por timeout e reserva liberada.
- **Observado:** 422 em 0,18s. Não chegou aos 2s do timeout porque, com o container parado, o nome agencia-1 some da rede e a conexão falha na hora, e o código trata igual a não responder. A agência 0 reservou e liberou. A coordenadora ficou reenviando o ABORT a cada 3s até a agência 1 voltar.

```
21:58:39.208 agencia-0-1  2PC_VOTO_SIM {tipo=DEBITO, valor=100.0, idConta=0}
21:58:39.365 agencia-2-1  2PC_VOTO_TIMEOUT {agencia=1}
21:58:39.366 agencia-2-1  2PC_DECISAO_ABORT
21:58:39.369 agencia-0-1  2PC_ABORT_APLICADO {valor=100.0, tipo=DEBITO}
21:58:51.935 agencia-2-1  2PC_DECISAO_ENVIADA {para=1, decisao=ABORT}
21:58:51.965 agencia-2-1  2PC_CONCLUIDA {decisao=ABORT}
```

- **Invariante:** respeitado, 890 + 1110 + 1000 = 3000 e nenhuma reserva.

#### Cenário 2: participante cai depois de votar

- **Feito:** `FALHA_2PC_1=participante-apos-votar` e a transferência.
- **Esperado:** ABORT, e a agência 1 descobre isso ao voltar.
- **Observado:** 422 em 0,44s. A agência 1 voltou sozinha em menos de 2s e consultou a coordenadora. A reentrega chegou 370ms depois e não fez nada, porque o decidir é idempotente.

```
22:00:07.743 agencia-1-1  2PC_VOTO_SIM {tipo=CREDITO, idConta=1, valor=100.0}
22:00:07.744 agencia-1-1  [FALHA INJETADA] participante-apos-votar: derrubando a agência 1 agora
22:00:08.126 agencia-2-1  2PC_DECISAO_ABORT
22:00:09.650 agencia-1-1  [Vetor [0, 3, 0]] 2PC_RESOLVIDA_POR_CONSULTA {decisao=ABORT}
22:00:09.650 agencia-1-1  2PC_ABORT_APLICADO {valor=100.0, tipo=CREDITO}
22:00:10.022 agencia-2-1  2PC_DECISAO_ENVIADA {para=1, decisao=ABORT}
22:00:10.051 agencia-2-1  2PC_CONCLUIDA {decisao=ABORT}
```

- **Invariante:** respeitado, soma 3000 e nenhuma reserva. O vetor da agência 1 era [31,28,107] antes da queda e voltou em [0,3,0], é a limitação da pergunta 3 da Parte A.

#### Cenário 3: coordenador cai antes de decidir

- **Feito:** `FALHA_2PC_2=coordenador-antes-de-decidir` e a transferência.
- **Esperado:** participantes em dúvida com o valor reservado, aborto presumido quando a líder volta.
- **Observado:** o cliente recebeu 503 e logo depois a conta 0 estava com 100 reservados. Os dois participantes ficaram bloqueados esperando a coordenadora, que voltou em 2s e fez o aborto presumido. Nenhum comprovante foi gerado, porque o aborto presumido não publica na nuvem.

```
22:00:51.954 agencia-0-1  2PC_VOTO_SIM {tipo=DEBITO, valor=100.0, idConta=0}
22:00:51.965 agencia-1-1  2PC_VOTO_SIM {tipo=CREDITO, idConta=1, valor=100.0}
22:00:51.969 agencia-2-1  [FALHA INJETADA] coordenador-antes-de-decidir: derrubando a agência 2 agora
22:00:52.354 agencia-0-1  2PC_BLOQUEADA_AGUARDANDO_COORDENADOR {coordenador=2}
22:00:53.855 agencia-2-1  2PC_ABORTO_PRESUMIDO
22:00:55.433 agencia-0-1  2PC_RESOLVIDA_POR_CONSULTA {decisao=ABORT}
22:00:55.433 agencia-0-1  2PC_ABORT_APLICADO {valor=100.0, tipo=DEBITO}
22:00:57.153 agencia-2-1  2PC_CONCLUIDA {decisao=ABORT}
```

- **Invariante:** respeitado, 890 + 1110 + 1000 = 3000 e a reserva foi liberada.

#### Cenário 4: coordenador cai depois de decidir COMMIT

- **Feito:** `FALHA_2PC_2=coordenador-apos-decidir` e a transferência.
- **Esperado:** o cliente recebe erro mas a transferência se completa.
- **Observado:** o cliente recebeu 503, a conta 0 ficou com 100 reservados e cerca de 4s depois o COMMIT foi aplicado. Quem chegou primeiro foi a consulta dos participantes, a reentrega veio depois e só confirmou. O comprovante dessa transferência não existe, porque a líder caiu antes de publicar o evento (pergunta 10.7.3).

```
22:02:51.502 agencia-2-1  2PC_DECISAO_COMMIT
22:02:51.503 agencia-2-1  [FALHA INJETADA] coordenador-apos-decidir: derrubando a agência 2 agora
22:02:52.521 agencia-0-1  2PC_BLOQUEADA_AGUARDANDO_COORDENADOR {coordenador=2}
22:02:55.549 agencia-0-1  2PC_RESOLVIDA_POR_CONSULTA {decisao=COMMIT}
22:02:55.550 agencia-0-1  2PC_COMMIT_APLICADO {valor=100.0, tipo=DEBITO}
22:02:56.091 agencia-1-1  2PC_COMMIT_APLICADO {tipo=CREDITO, valor=100.0}
22:02:56.372 agencia-2-1  2PC_CONCLUIDA {decisao=COMMIT}
```

- **Invariante:** respeitado, 790 + 1210 + 1000 = 3000 e nenhuma reserva. Diferente do roteiro, o texto do 503 não diz "nada foi aplicado", porque neste cenário foi aplicado. Ele pede para conferir o saldo antes de tentar de novo.

#### Cenário 5: o bloqueio do 2PC

- **Feito:** igual ao cenário 3 (com o marcador apagado), mas com `docker compose stop agencia-2` logo depois da queda. A líder ficou fora por 83s e depois `docker compose start agencia-2`.
- **Esperado:** participantes bloqueados com o valor preso até a líder voltar.
- **Observado:** a conta 0 ficou com saldo 790, reservado 100 e disponível 690. Um saque de 750, menor que o saldo, foi recusado com 422. O Bully elegeu a agência 1 e uma transferência nova de 10 foi concluída normalmente, mas a transação antiga continuou presa mesmo com a nova líder.

```
22:05:32.350 agencia-0-1  2PC_VOTO_SIM {tipo=DEBITO, valor=100.0, idConta=0}
22:05:32.359 agencia-2-1  [FALHA INJETADA] coordenador-antes-de-decidir: derrubando a agência 2 agora
22:05:32.729 agencia-1-1  TORNOU_LIDER {idAgencia=1}
22:05:36.721 agencia-0-1  2PC_BLOQUEADA_AGUARDANDO_COORDENADOR {coordenador=2}
22:05:37.259 agencia-1-1  2PC_BLOQUEADA_AGUARDANDO_COORDENADOR {coordenador=2}
22:05:45.076 agencia-1-1  2PC_DECISAO_COMMIT   (transferência nova de 10, coordenada pela agência 1)
22:06:55.163 agencia-2-1  2PC_ABORTO_PRESUMIDO
22:06:55.760 agencia-1-1  2PC_RESOLVIDA_POR_CONSULTA {decisao=ABORT}
22:06:58.437 agencia-0-1  2PC_ABORT_APLICADO {valor=100.0, tipo=DEBITO}
22:06:58.454 agencia-2-1  2PC_CONCLUIDA {decisao=ABORT}
```

- **Invariante:** durante o bloqueio a soma das contas 0 e 1 não mudou, mas havia reserva presa. Depois que a líder voltou, 780 + 1220 + 1000 = 3000 e nenhuma reserva.

### 8.7

1. Porque votar SIM é só prometer, não aplica nada no saldo. Quem vence é a decisão do coordenador gravada em disco, o ABORT. O coordenador só decide COMMIT com todos os votos na mão, então o voto que se perdeu nunca vira COMMIT em lugar nenhum. O participante volta em PREPARADO, pergunta em /2pc/status e recebe ABORT, ou recebe a reentrega, o que chegar primeiro.
2. De disponibilidade (liveness). Nenhuma regra de segurança foi quebrada, ninguém aplicou um lado sem o outro, a soma continuou a mesma e o valor não pode ser gasto duas vezes. O que falta é progresso, a transação não termina enquanto o coordenador não voltar. O 2PC escolhe ficar parado em vez de arriscar uma decisão errada.
3. O resultado está certo, mas não é aceitável o cliente não saber, ele pode repetir e transferir duas vezes. A API poderia devolver o txId assim que a transação começa e ter uma rota pública para consultar se deu COMMIT, ABORT ou ainda está em andamento, que é o comprovante por txId da Parte F. Também ajuda o cliente mandar uma chave de idempotência, para a repetição devolver a mesma transação em vez de criar outra.
4. Só a líder antiga quando voltar, os participantes perguntam para o coordenador gravado na transação e não para a líder atual. O código não cobre esse caso e foi o que apareceu no cenário 5, a agência 1 virou líder e coordenou transferências novas, mas a antiga ficou presa até a agência 2 voltar. A nova líder não pode nem presumir ABORT porque a antiga pode ter gravado COMMIT antes de cair. Se o disco da antiga se perder fica preso para sempre. Faltaria replicar o registro de decisões em mais agências, com consenso (Paxos/Raft), para a nova líder ler a decisão e terminar a transação.

### 9.2

1. Depois da transferência a agência 2 (líder) mostra a transação como coordenador, com estado=CONCLUIDA e decisao=COMMIT. As agências 0 e 1 mostram a mesma transação como participante, o DEBITO da conta 0 e o CREDITO da conta 1, as duas com estado=COMMITADO. A transferência de 10 feita durante o bloqueio aparece como coordenador na agência 1, que era a líder naquele momento.
2. No bloqueio os dois participantes ficam em PREPARADO e a agência 2 aparece como fora do ar, o estado dela está só no disco (PREPARANDO, sem decisão). Quando ela volta aparece CONCLUIDA com decisao=ABORT e os participantes passam para ABORTADO.

Trecho da saída depois de todos os cenários:

```
=== Agência 0 (http://localhost:4000) ===
  [participante] 91e0d6a9  DEBITO conta 0 valor 100.0  estado=COMMITADO
  [participante] eb5fe601  DEBITO conta 0 valor 100.0  estado=ABORTADO

=== Agência 1 (http://localhost:4001) ===
  [coordenador] a3db2e96  estado=CONCLUIDA  decisao=COMMIT
  [participante] 91e0d6a9  CREDITO conta 1 valor 100.0  estado=COMMITADO

=== Agência 2 (http://localhost:4002) ===
  [coordenador] 91e0d6a9  estado=CONCLUIDA  decisao=COMMIT
  [coordenador] eb5fe601  estado=CONCLUIDA  decisao=ABORT
```

### 9.3

1. Sim, o arquivo inteiro é regravado a cada mudança, então quanto mais transações antigas mais lenta fica cada operação, além do disco e da memória. O coordenador pode apagar uma transação só depois de CONCLUIDA, com todos confirmados, e após um prazo (30 dias por exemplo, arquivando em outro lugar para auditoria). O cuidado é nunca apagar um COMMIT que alguém ainda não confirmou, porque para uma transação desconhecida o status responde ABORT e o participante em dúvida desfaria uma parte do que já foi aplicado na outra. O participante só pode apagar o que já está COMMITADO ou ABORTADO e depois de um prazo, senão um preparar repetido seria tratado como novo e um COMMIT repetido responderia transação desconhecida. PREPARADO nunca pode ser apagado.
2. Quando as agências têm relógios diferentes ou a ordem no horário engana. No cenário 2 o 2PC_VOTO_SIM da agência 1 é 22:00:07.743 com [31,28,107] e o 2PC_DECISAO_ABORT da agência 2 é 22:00:08.126 com [39,25,110]. Pelo horário parece que a coordenadora recebeu o SIM e mesmo assim abortou. Pelo vetor os dois são concorrentes (28 > 25 e 39 > 31), a coordenadora decidiu sem saber do voto porque a agência caiu antes de responder. Só vale para eventos antes da queda, porque o vetor volta a zero quando a agência reinicia.

### 10.6 Nuvem local

As duas Lambdas foram feitas em Java, porque o projeto não pode ter Node.js, e ficam em serverless/ num único pacote (comprovantes.jar), cada função apontando para a sua classe no init.sh. A publicação no SNS fica em EventosNuvem.java. Uma transferência COMMIT e uma ABORT por saldo insuficiente geraram os dois comprovantes no S3 e no DynamoDB, e a consultar-comprovante devolve o comprovante pelo txId pelo API Gateway, ou 404 se não existir. Os cenários 2 e 3 da Parte D deram o mesmo resultado de antes com o SNS ligado. No cenário 3 nenhum comprovante foi gerado, porque o aborto presumido na recuperação não publica, e no cenário 4 também não, porque a líder caiu logo depois de decidir.

Com o LocalStack parado a transferência concluiu normalmente e a coordenadora registrou NUVEM_PUBLICACAO_FALHOU, porque a publicação roda em outra thread com timeout de 2s. Depois de subir o LocalStack de novo o comprovante não existe, a consulta dá 404. O evento nunca chegou ao SNS e ninguém tenta publicar de novo, e além disso o LocalStack não guarda estado entre reinícios, então até os comprovantes antigos somem.

### 10.7

1. No putItem do DynamoDB em GerarComprovante.java, com a condição attribute_not_exists(txId), e o ConditionalCheckFailedException é ignorado, então o índice de um txId é gravado uma vez só. No S3 a chave é o próprio txId, então a segunda entrega sobrescreve o mesmo arquivo em vez de criar outro. Exemplo: a Lambda grava o comprovante mas cai antes de responder, o SQS não recebe a confirmação e entrega a mensagem de novo depois do visibility timeout.
2. Se a função lança exceção o lote inteiro conta como falho e todas as mensagens voltam para a fila, até as que já tinham dado certo, que seriam processadas de novo. Uma mensagem com defeito faria o lote falhar para sempre e travaria as outras junto. Com batchItemFailures só a que falhou volta. No teste, um lote com uma mensagem que não era JSON gravou as boas e só a ruim voltou.
3. O dinheiro fica certo, porque o comprovante não faz parte do 2PC, mas o cliente fica sem comprovante, e num banco isso não é aceitável. No outbox a coordenadora grava o evento numa lista no mesmo arquivo e na mesma escrita atômica da decisão. Uma tarefa periódica, igual à reentrega, publica no SNS e só tira o evento da lista depois que o SNS confirmar. Se a agência cair o evento continua no disco e sai quando ela voltar, e uma duplicata é resolvida pela Lambda idempotente. Foi o que aconteceu no cenário 4 da Parte D: a líder gravou o COMMIT e caiu 1ms depois, o dinheiro foi transferido mas o comprovante não existe.
4. O container fica sempre no ar, guarda estado em disco, tem endereço fixo e não tem partida a frio, mas custa mesmo parado e escalar é subir mais instâncias. O serverless escala sozinho e só cobra quando roda, mas não guarda estado, tem limite de 15 minutos e partida a frio (cerca de 3s na primeira execução da nossa Lambda Java, contra 0,2s com ela já aquecida). O comprovante combina com serverless porque é curto e pode atrasar. O 2PC não, o coordenador precisa guardar estado entre as fases, ficar no ar para responder o /2pc/status e reenviar decisões a cada 3s, e uma função some ao terminar e pode rodar em várias cópias ao mesmo tempo.
5. Permissões. No LocalStack o lambda-role não tem nenhuma política e a Lambda grava no S3 e no DynamoDB mesmo assim, porque ele não confere o IAM por padrão. Na AWS real daria AccessDenied, e também seria preciso uma política na fila deixando o SNS mandar mensagens para ela. Outras coisas que só aparecem de verdade são os limites da conta, a latência e o custo.

### Funcionalidade adicional

Dead-letter queue na fila SQS da Parte F. No init.sh a fila comprovantes ganhou uma redrive policy com maxReceiveCount 3, então uma mensagem que a Lambda não consegue processar 3 vezes sai da fila principal e vai para a comprovantes-dlq, onde fica guardada para alguém olhar. Sem ela a mensagem com defeito voltava para a fila para sempre (pergunta 10.7.2). Escolhi por ser a mais simples de explicar e não mexer em código Java. Para testar é só mandar uma mensagem que não é JSON para a fila comprovantes e, depois de uns 90s (3 vezes o visibility timeout de 30s), ler a comprovantes-dlq com awslocal sqs receive-message. No teste a Lambda falhou 3 vezes, a mensagem apareceu na comprovantes-dlq e a fila principal ficou vazia.
