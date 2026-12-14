# Backlog operacional - aceitação, ciclo de vida e limitações conhecidas

O que resta fazer, avaliar ou deliberadamente não fazer **em torno da arquitetura que já existe**.
Nada aqui reabre uma decisão arquitetural: como App e Worker funcionam está em
[`architecture/worker-architecture.md`](architecture/worker-architecture.md), e o porquê está nos
ADRs 0003 a 0008.

Este documento é separado de [`evolucao-arquitetura-e-produto.md`](evolucao-arquitetura-e-produto.md)
de propósito. Aquele é uma lista de **sugestões** de para onde o produto pode ir; este é o que
sobrou de operar o que já foi construído - aceitação, empacotamento, e as coisas que se decidiu não
fazer e que não devem voltar como defeito na próxima auditoria.

**Três categorias, e a diferença entre elas importa:**

| Categoria | O que significa |
| --- | --- |
| **PENDÊNCIA** | precisa ser feito ou validado; a ausência é dívida |
| **MELHORIA CANDIDATA** | avaliar custo/benefício antes de fazer; não fazer não é dívida |
| **DECISÃO / LIMITAÇÃO CONHECIDA** | deliberadamente não é para agora; **não é defeito** e não deve ser reportado como tal |

Item concluído sai daqui, como no documento de evolução - histórico é assunto do git.

---

## 1. Aceitação / QA

**PENDÊNCIA - aceitação manual dos `ExecutionType`.** O caminho a validar em cada um é o mesmo:
tela → `Execution` enfileirada → Worker reivindica → efeito real no disco/catálogo → status terminal
com mensagem legível.

Priorizar por evidência, não por ordem alfabética. No banco real do desenvolvimento, três tipos já
atravessaram o dispatcher de ponta a ponta (`INVENTORY`, `RECONCILE`, `GEO_DATASET_UPDATE`) e
`FINGERPRINT_PHOTO`/`FINGERPRINT_VIDEO` têm prova em Testcontainers. Os demais têm cobertura de
unidade e de integração parcial, mas **nenhuma execução real registrada** - e foi exatamente essa
diferença que escondeu um defeito por uma fase inteira. A consulta que responde quem já rodou de
verdade é a que distingue `claimed_by IS NOT NULL AND claim_count > 0` de linha migrada.

**PENDÊNCIA - o piso de cobertura.** Instrução e linha seguem alguns centésimos abaixo do piso
registrado no README, com o resíduo declarado ali. Regravar o piso exige o procedimento
*Recalcular o piso* de `rules/testes.md`, que é decisão deliberada e não efeito colateral de tarefa.

## 2. Empacotamento e ciclo de vida do processo

**PENDÊNCIA - aceitação do produto instalado.** Nada disto é exercitável a partir do código-fonte:
depende do MSI, de serviços do Windows e de reinícios de máquina.

- App supervisionando o Worker na instalação real;
- Worker morto → restart → reclaim de startup;
- shutdown coordenado, e saída pela bandeja;
- atualização com Worker vivo, e desinstalação com Worker vivo;
- *repair* do instalador;
- Worker antigo não pode sobreviver a um upgrade;
- dois Workers não podem coexistir indevidamente;
- falha ao iniciar o Worker, incluindo o estado em que a supervisão desiste;
- PostgreSQL embarcado ao longo de todos esses ciclos;
- aceitação manual do MSI.

## 3. Experiência das execuções

**MELHORIA CANDIDATA.** A fila é sólida; o que se vê dela ainda não é uniforme.

- um `202 Accepted` deve levar claramente à `Execution` criada;
- mensagens acionáveis: dizer o que fazer, não só o que houve;
- dizer **por que** uma execução está esperando. Que ela espera já aparece: a faixa global mostra
  quem está na fila e, ao passar o mouse, quem está à frente. O que falta é o motivo - contenção de
  caminho, limite de concorrência do tipo - em vez de o usuário deduzir pela lista;
- oferecer cancelamento **apenas onde ele é suportado** (§5 da arquitetura), em vez de um botão que
  às vezes não faz nada;
- reexecutar um pedido, onde isso fizer sentido;
- pedir a atualização da faixa no instante em que uma tela enfileira algo por `fetch`, em vez de
  esperar o intervalo. Hoje toda tela que enfileira recarrega ou navega, e a faixa consulta assim
  que a página abre - o intervalo só aparece nos fluxos que não recarregam, onde a espera é de
  poucos segundos. O gancho seria um evento no `document`, para que nenhuma tela precise conhecer o
  endpoint.

## 3.1 Similarity - escala e geração global de candidatos

A análise de fotos e de vídeos considera a biblioteca inteira, com relações duráveis e chegada incremental; as
decisões e as medições que as sustentam estão no [ADR 0013](adr/0013-semelhanca-de-fotos-sobre-a-biblioteca-inteira.md).
O que segue é o que ficou aberto.

**DECISÃO / LIMITAÇÃO CONHECIDA - lote independente não é solução.** Semelhança é uma relação
global: dois arquivos separados pela fronteira do lote nunca seriam comparados, e o complete-linkage
sobre lotes isolados estaria errado por construção.

**MELHORIA CANDIDATA - geração global de candidatos indexada** (índice sobre o pHash em vez de
all-pairs). É o caminho para acervos muito maiores que o medido, e não é urgente: 33 s e 469 MB para
120 mil fotos não é um problema a resolver hoje. As propriedades que já estão certas seguem valendo:
`BUILDING` invisível, `ACTIVE` anterior intacto até a promoção, índice parcial garantindo um `ACTIVE`
por família, e cancelamento sem publicar parcial.

**PENDÊNCIA - calibração pHash × SSIM.** A varredura de candidatos enumera pares em O(n²) sobre o
conjunto carregado: a complexidade vem do algoritmo, não do raio. O raio
`MAX_PHASH_CANDIDATE_DISTANCE = 96` em 256 bits (37,5% do hash) **agrava** o problema por outro
caminho - sendo amplo, ele poda pouco, e uma vizinhança que cobre 37,5% do espaço inviabiliza as
estratégias simples de *blocking*, que dependem de o raio ser pequeno em relação ao hash.

Antes de escolher a estrutura de índice é preciso medir, no acervo real, qual raio preserva os pares
que o SSIM confirma. A escolha entre *banding*/multi-index hashing e BK-tree depende desse número: um
raio efetivamente necessário de 24/256 e um de 80/256 levam a desenhos completamente diferentes.

> A instrumentação de calibração (amostragem de pares, varredura de Hamming, histogramas por faixa,
> estatísticas de luminância) não fica no código: o raio 96 e o threshold já estão nele, e spike
> guardado custa manutenção sem proteger comportamento. Se a escolha do índice voltar à mesa, ela se
> reescreve a partir dos carregadores read-only `CalibrationHashes` e `CalibrationSamples`.

**Ressalvas metodológicas da calibração - valem para toda leitura dos números medidos, inclusive os
do ADR 0013.**

1. **Um acervo, não o produto.** Os resultados vêm de um único acervo real e de amostras dele. Não
   validam thresholds globais para todos os usuários: a composição do acervo (proporção de
   *screenshots*, rajadas, documentos digitalizados, fotografia de estúdio ou noturna) muda o que
   cada faixa contém. A formulação correta é *"na amostra do acervo analisado, não foram observados
   pares com SSIM >= 90 fora do raio 96; isso é evidência local, não validação global do
   threshold"* - e não "96 está validado" nem "90/95 não perde nada".
2. **Ausência observada tem poder estatístico limitado.** Um par só entra na amostra se os dois
   arquivos forem sorteados, então a amostra preserva apenas o quadrado da fração de arquivos -
   0,17% dos pares para 5.000 de ~120 mil. "Zero casos observados" é compatível com centenas de
   casos na biblioteca inteira; zero na amostra não é zero na biblioteca.

## 3.2 Teste intermitente - captura de log × reset do Logback

**BUG DE TESTE, aberto.** `SecureFileMoveTest.warnsWhenTheFileIsNotAtTheTargetOnceTheMoveReturned`
falha cerca de **uma vez a cada três execuções completas** e **nunca isolado** (12/12 repetidamente).
A asserção quebra assim:

```text
Expecting any elements of: [] to match given predicate but none did.
	at SecureFileMoveTest.warnsWhenTheFileIsNotAtTheTargetOnceTheMoveReturned(SecureFileMoveTest.java:103)
```

A lista de eventos volta **vazia** - indistinguível de um move que não registrou nada.

**Causa provada.** O appender vive no contexto Logback do processo inteiro, e um `reset()` desse
contexto **desanexa todo appender ligado programaticamente** (verificado por experimento: após
`LoggerContext.reset()`, `logger.isAttached(appender)` é falso). Quem reseta é o **Spring**: o
bytecode de `LogbackLoggingSystem.stopAndReset` chama `LoggerContext.stop()` e `reset()` a cada
inicialização do sistema de log, isto é, **a cada contexto Spring que sobe**. A suíte roda classes em
paralelo (`junit.jupiter.execution.parallel.mode.classes.default=concurrent`) e sobe ~50 contextos,
então a janela entre anexar o appender e ler a lista é real.

Descartado como causa: outra captura concorrente. Só **duas** classes usam `ListAppender`
(`SecureFileMoveTest` e `InventoryWatchServiceTest`) e elas capturam *loggers diferentes*. O
interferente é qualquer teste `@SpringBootTest`, não um par específico.

**Duas correções tentadas e refutadas por experimento:**

1. segurar `LoggerContext.getConfigurationLock()` em torno de anexar → agir → ler. **Não exclui
   nada**: o bytecode mostra que `stopAndReset` executa o `reset()` sem tomar lock algum;
2. um `LoggerContextListener` com `isResetResistant()` reanexando em `onReset`. **Não restaura a
   captura** nesta versão do Logback - o evento não é ponto de reanexação útil.

Nada foi alterado no teste além do Javadoc que registra isto. **Retry está descartado** (esconderia
tão bem um move que legitimamente não logou quanto um appender perdido) e serializar a suíte
(`@Execution(SAME_THREAD)`) ainda **não foi provado** como a solução mínima.

Próximos candidatos a investigar, quando a fatia chegar: impedir a reinicialização do Logback por
contexto (`org.springframework.boot.logging.LoggingSystem`, cuidando de não perder o
`logback-tests.xml`, que é aplicado justamente via `logging.config`); ou dar ao caso uma asserção que
não dependa do contexto global. Vale notar que `InventoryWatchServiceTest` tem a mesma exposição e
ainda não foi vista falhando.

## 3.3 Catraca candidata - quem muda o conjunto elegível anuncia que ele mudou

**MELHORIA CANDIDATA.** A regra já vale na prática e é verificada por leitura; o que não existe é o
teste que a impede de regredir.

**Formulação:** *todo mutador persistente do conjunto elegível deve alcançar `EligibilityChanged` por
uma boundary aprovada.*

Duas boundaries são legítimas hoje, e a formulação tem de acomodar as duas:

- `EligibilityAnnouncer`, que é o caminho de quase todos - quarentena, explorador, organização,
  reconciliação, inventário, troca de biblioteca, mudança de conteúdo, expurgo definitivo;
- **publicação direta de `EligibilityChanged`** pela própria operação, quando ela já sabe que a
  elegibilidade mudou. É o caso de `DuplicateExclusionService`: o anunciador o injeta para responder
  `repointCanChangeEligibility`, então mandá-lo passar por ali seria um ciclo, e editar a lista de
  exclusão é a única mudança de elegibilidade cujo publicador é a própria coisa consultada.

**Não** formular como "todo mutador depende de `EligibilityAnnouncer`": isso condenaria o segundo
caso, que é correto, e a auditoria da Fase 17 chegou a suspeitar dele por essa formulação antes de
descartar a suspeita.

O detector, quando a fatia chegar, parte de quem escreve: classes que alteram `duplicate_exclusion*`,
o *hard delete* de `catalog_file`, e as demais mutações conhecidas da elegibilidade - e verifica a
alcançabilidade de uma das duas boundaries. O que já é travado hoje está em
`EligibilityAnnouncementArchitectureTest`: quem pode construir o evento, que há um único consumidor,
e que nada chamado uma vez por arquivo detém o anunciador. O que falta é o outro lado - que ninguém
mude o conjunto **sem** dizer.

## 4. Observabilidade

**MELHORIA CANDIDATA.** Sem tabela nova: tudo abaixo é leitura do que já é durável.

- saúde do Worker visível fora do log;
- diagnóstico da fila (o que espera, e desde quando);
- motivo estruturado de espera, em vez de texto;
- duração por `ExecutionType`;
- tentativas, *retries* e *hand-backs* legíveis.


## 5. Resiliência

**MELHORIA CANDIDATA - exercícios de caos.** Cada um responde a mesma pergunta: o catálogo e o disco
continuam de acordo depois?

Matar o Worker durante cada operação; matar o PostgreSQL; reiniciar a máquina; disco cheio; perder a
unidade da biblioteca no meio; arquivo movido por fora durante uma operação; concorrência entre pasta
pai e filha; FFmpeg ausente ou morto no meio de uma conversão.

**MELHORIA CANDIDATA - colisão de exclusão simultânea vira 500 em vez de idempotência.**
`DuplicateExclusionService.excludeFile` consulta e depois escreve, então dois pedidos simultâneos
sobre o mesmo arquivo passam os dois pela consulta. O **estado final é correto** - quem escreve por
último é recusado pela `UNIQUE (catalog_file_id)`, provada em
`DuplicateExclusionSchemaIntegrationTest` - e não há anúncio duplicado, porque quem falha faz
rollback e o ouvinte é `AFTER_COMMIT`. O que sobra é o mapeamento do erro: o segundo cliente recebe
500 onde a resposta honesta seria "já está excluído". Não é corrupção, e a constraint continua sendo
a autoridade certa; corrigir é traduzir a violação em idempotência, **não** tomar lock pessimista. A
prova concorrente vem antes da correção, e custa um contexto próprio: a que existe é transacional e
não consegue ver duas transações.

## 6. Política de recursos do FFmpeg

**PENDÊNCIA DE AVALIAÇÃO TÉCNICA.** Decidir com medição, não por uniformidade - e o risco a evitar
está no enunciado: **não degradar aceleração por GPU só para deixar o comportamento igual ao da CPU**.

Detecção de GPU; decoder/encoder por hardware; filtros; uso combinado de GPU e CPU; *fallback* para
CPU; número de threads; e como tudo isso se relaciona com o `concurrencyLimit` do handler.

## 7. Decisões e limitações conhecidas

Nenhum destes é defeito. Estão aqui para que uma auditoria futura os reconheça como deliberados.

**`GEO_DATASET_UPDATE` não é cancelável durante a aquisição.** Só antes de começar. O protocolo é
baixar → importar em transação → promover, e entre importar e promover não existe ponto seguro:
cancelar ali deixaria as tabelas descrevendo uma versão e o disco outra. Torná-lo cancelável exigiria
reescrever o protocolo de import. Ver §5 da arquitetura.

**Um 23505 do enqueue, quando acontece, aparece no log em nível de erro.** A admissão toma um
advisory lock por identidade antes de procurar e inserir, então o segundo pedido espera o primeiro e
o encontra; a recusa do índice fica para os caminhos que não tomam o lock, e é rara. Quando ela
acontece, a camada de persistência registra a violação em nível de erro antes de qualquer código
classificá-la. O comportamento está correto: uma execução, os dois pedintes
atendidos. Eliminar também esse ERROR exigiria escrever à mão o `INSERT` que hoje é gerado da
entidade, cujo modo de falhar é uma coluna nova esquecida no SQL, ou suprimir um logger que também
esconde violações reais. O motivo completo está em `ExecutionEnqueueService`.

**O estado do Worker não vai para a bandeja.** Decisão registrada no
[ADR 0008](adr/0008-operacoes-assincronas-da-app.md), com o caso estreito em que ela é mais apertada
do que parece: quando a supervisão desiste, o Worker não volta sozinho e o que informa isso é um
ERROR no log, execuções paradas em `PENDING` e, nas telas que consultam `/api/worker`, o aviso de que
o pedido aguarda um Worker.