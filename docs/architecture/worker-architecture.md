# Arquitetura App × Worker

Como o Nimbus File Manager executa trabalho pesado. Este documento descreve **o que existe hoje** e
basta por si: não é preciso conhecer o histórico do projeto para lê-lo.

- **Por que** cada decisão foi tomada está nos ADRs, linkados ao longo do texto.
- **Como se chegou até aqui** está em `../archive/`, preservado como histórico.

---

## 1. Dois processos

O produto roda em duas JVMs, cujos papéis são Spring profiles.

| | **App** (`app`) | **Worker** (`worker`) |
| --- | --- | --- |
| Serve UI e API | sim | não |
| Sobe o PostgreSQL embarcado e roda as migrations | sim | não |
| Observa a pasta da biblioteca | sim | não |
| Bandeja do sistema | sim | não |
| Valida pedidos e os enfileira | sim | não |
| Reivindica e executa trabalho | não | sim |
| Instala atualização da aplicação | sim | não |

A App **inicia e supervisiona** o processo do Worker (`WorkerSupervisor`): um Worker que trabalhou
por um tempo e caiu é substituído na hora; um que cai logo ao subir conta como falha de partida, e
cada nova tentativa espera mais que a anterior. O Worker herda o runtime Java e o jar da própria
instalação, com heap configurado à parte - é o ganho da separação, a interface não disputa memória
com o trabalho.

**A supervisão desiste.** Depois de um número de falhas consecutivas de partida definido em
`WorkerRestartPolicy`, a App para de tentar e registra um ERROR dizendo que o trabalho de fundo não
vai rodar até alguém reiniciar. É deliberado - o que estiver errado a essa altura não se conserta com
mais uma JVM. A ausência de Worker é um fato consultável: cada Worker grava um heartbeat, e
`WorkerAvailability` (exposto em `/api/worker`) responde se há algum vivo. Quem decide o que dizer
com isso é cada tela - os comandos da tela de arquivos avisam que o pedido aguarda um Worker; nas
demais, o sintoma é execução parada em `PENDING`.

Existe ainda o profile `app-worker-combined`, que ativa os dois papéis numa JVM só. É para
desenvolvimento: o Eclipse tem uma launch configuration versionada com ele.

**Cada processo escreve o seu log.** `logs/nimbus-file-manager-app.log` e
`…-worker.log` - separados porque um arquivo rotativo não é seguro entre duas JVMs. O console traz o
papel da linha (`[APP]`, `[WORKER]`, `[COMBINED]`), que é o que distingue os dois quando a execução é
combinada e há um console só.

> **ADR:** [0003 - App e Worker como processos separados](../adr/0003-app-e-worker-como-processos-separados.md) ·
> [0009 - Um arquivo de log por processo](../adr/0009-um-arquivo-de-log-por-processo.md)

**Consequência prática:** com o Worker indisponível, um pedido fica `PENDING` até que um Worker o
tome. A App **não** executa localmente como alternativa - não existe caminho de fallback.

---

## 2. `Execution`: a fila e o histórico

Um pedido é uma linha na tabela `execution`. O que aconteceu com ele são colunas da mesma linha. Não
existe segundo modelo persistente de job.

O que a linha carrega:

| Coluna | Para quê |
| --- | --- |
| `execution_type` | qual handler executa, e como a concorrência é contada |
| `request_payload` | o que o pedido tem de específico, com `schemaVersion` explícito |
| `source_path`, `target_path` | o recurso sobre o qual a execução se exclui (§4) |
| `dedup_key` | o que distingue dois pedidos de verdade |
| `status`, `claimed_by`, `claimed_at`, `lease_until`, `claim_count` | ciclo de vida (§3) |
| contadores, `phase`, `current_item_percent`, `status_message` | progresso e resultado |

**Deduplicação - a regra é 1 + 1, não "só pode existir uma".** Dois índices únicos parciais sobre
`(execution_type, dedup_key)`, um restrito a `PENDING` e outro a `RUNNING`, fazem o banco recusar o
duplicado; quem pede recebe de volta a execução que já está a caminho. São **dois** índices
justamente para permitir o caso legítimo: **uma esperando enquanto uma idêntica roda**. Um índice
sobre os dois estados proibiria isso.

O claim completa a regra do outro lado: **não toma a que espera enquanto a idêntica está em
execução**, porque tomá-la escreveria `RUNNING` uma segunda vez para a mesma chave - que é o que o
índice recusa.

Um `dedup_key` nulo opta por não ser deduplicado: é como uma conversão, um undo ou uma exclusão de
duplicados aceitam pedidos repetidos.

**A admissão pergunta antes de inserir, e a recusa do banco continua sendo a autoridade.**
`ExecutionEnqueueService` toma, na transação de quem pede, um advisory lock por identidade
(`execution_type`, `dedup_key`), e só então procura um equivalente e insere. Dois pedidos idênticos
simultâneos não correm: o segundo espera o primeiro commitar e o encontra. É também o caso comum,
que nem é corrida - no boot a App pede os backlogs de impressão digital e a recuperação costuma ter
acabado de devolver o pedido anterior à fila; ele é encontrado, e nenhum INSERT é tentado.

A pergunta é só sobre o que está **esperando**: uma execução em andamento não proíbe sucessora, e
respondê-la com a que roda transformaria 1 + 1 em 1 + 0 sem nada falhar.

Os índices únicos seguem sendo quem define a equivalência, e a recusa deles continua tratada para
qualquer caminho que os alcance sem ter tomado o lock. Quando isso acontece, a camada de
persistência registra a violação em nível de erro antes de qualquer código classificá-la - o porquê
de não ser eliminado está em `ExecutionEnqueueService`. Uma violação de **outra** constraint não é
tratada como duplicata: o nome da constraint é conferido, e o que não for índice de deduplicação
sobe.

**Payload versionado.** Um handler que encontra um `schemaVersion` que não é o seu **falha alto** em
vez de ler o payload pela metade.

**Mensagem sem idioma.** O que a linha guarda é um código e seus argumentos; quem lê resolve no
idioma de quem está olhando. Um enum é gravado como enum, nunca como a frase que ele vira - o Worker
não tem requisição atrás de si e, portanto, não tem idioma.

> **ADR:** [0004 - `Execution` como protocolo durável](../adr/0004-execution-como-protocolo-duravel.md)

### Como um pedido vira trabalho

```
    App                          PostgreSQL                     Worker
     │                                │                            │
     │  launcher valida + enfileira   │                            │
     ├───────────────────────────────►│  INSERT (PENDING)          │
     │                                │◄───────────────────────────┤  reserve()
     │                                │   UPDATE ... SKIP LOCKED   │  RUNNING + posse + lease
     │                                │                            │
     │                                │◄───────────────────────────┤  advisory locks dos caminhos
     │                                │                            │
     │  a tela lê a linha             │◄───────────────────────────┤  progresso, a cada lote
     │◄──────────────────────────────►│                            │
     │                                │◄───────────────────────────┤  status final + mensagem
```

Quem escreve o pedido são os *launchers*, por `ExecutionEnqueueService`. As políticas de admissão
diferem só em quais status já representam o pedido:

- `enqueueOrExisting` - quem tem alguém olhando a tela: um segundo pedido idêntico recebe o que já
  espera, e se aquela linha terminar entre a recusa e a busca o pedido é feito **uma vez mais** em
  vez de falhar por um motivo que deixou de existir;
- `enqueue` / `enqueueAll` - cede a um equivalente que espera (vazio como resposta); `enqueueAll`
  admite numa chamada só todos os pedidos de uma transação, com os locks tomados em ordem, para que
  duas transações não se travem;
- `enqueueUnlessAlreadyActive` - para quem se repete sozinho, o timer de reconciliação: um
  equivalente **em execução** também já representa o pedido, porque o próximo tique vem de qualquer
  jeito e uma sucessora sempre esperando impediria a fila de esvaziar.

Quem executa são os *handlers* (`ExecutionJobHandler`), um por tipo. Agendadores e o watcher de
pasta também apenas enfileiram trabalho.

O INSERT emite, na mesma transação, um `pg_notify` (`ExecutionQueueNotifier`) que acorda os loops de
claim do Worker. O sinal só acelera: perdido, os loops consultam a fila de qualquer forma ao fim da
espera.

**Um pedido que não pode nomear o recurso de que precisa é recusado no launcher**, com a mensagem
localizada, em vez de virar uma linha que o Worker teria de reprovar: é o que acontece quando se pede
uma operação de quarentena sem pasta de quarentena configurada. O agendador equivalente simplesmente
não enfileira nada - ninguém está olhando um timer.

### Tipos e handlers

| `ExecutionType` | Handler |
| --- | --- |
| `INVENTORY` | `InventoryJobHandler` |
| `ORGANIZATION`, `ORGANIZATION_PREVIEW`, `UNDO` | `OrganizationJobHandler`, `OrganizationPreviewJobHandler`, `OrganizationUndoJobHandler` |
| `RECONCILE` | `ReconcileJobHandler` |
| `CONVERSION` | `ConversionJobHandler` |
| `DEDUP_DELETE` | `DuplicateDeletionJobHandler` |
| `EXPLORER_RENAME`, `EXPLORER_QUARANTINE`, `EXPLORER_DELETE` | `Explorer*JobHandler` |
| `QUARANTINE_RESTORE`, `QUARANTINE_PURGE`, `QUARANTINE_CLEANUP` | `Quarantine*JobHandler` |
| `CATALOG_PURGE` | `CatalogPurgeJobHandler` |
| `SIMILARITY_PHOTO`, `SIMILARITY_VIDEO` | `PhotoSimilarityJobHandler`, `VideoSimilarityJobHandler` |
| `FINGERPRINT_PHOTO`, `FINGERPRINT_VIDEO` | `PhotoFingerprintJobHandler`, `VideoFingerprintJobHandler` (base comum `FingerprintBacklogJobHandler`) |
| `METADATA_REBUILD` | `MetadataRebuildJobHandler` |
| `CONTENT_VERIFICATION` | `ContentVerificationJobHandler` |
| `LOCATION_REBUILD`, `GEO_DATASET_UPDATE` | `LocationRebuildJobHandler`, `GeoDatasetJobHandler` |
| `LIBRARY_SWITCH` | `LibrarySwitchJobHandler` |

---

## 3. Posse, vivacidade e recuperação

**`RUNNING` nasce só do claim.** O `UPDATE ... FOR UPDATE SKIP LOCKED` que muda o status escreve
`claimed_by`, `claimed_at` e `lease_until` na mesma instrução. Não há outro caminho para `RUNNING`.

O claim também decide admissão entre tipos: as duas impressões digitais (`FINGERPRINT_PHOTO`,
`FINGERPRINT_VIDEO`) não rodam lado a lado, porque disputam a máquina inteira, e a de fotos tem
precedência - um `FINGERPRINT_VIDEO` não é tomado enquanto houver um de fotos admissível. Nada é
cancelado por isso; o que já roda termina.

**O lease é a autoridade de posse e de vivacidade, entre processos.** Uma execução está viva porque
seu lease está no futuro; está abandonada porque o dono parou de renovar. Nenhum processo precisa
conhecer nada que outro guarde em memória - e nada em memória decide ciclo de vida.

**Renovação por heartbeat, só pelo dono.** `lease_until` significa posse, nunca prazo de
processamento: um job renovado corretamente dura horas. O `UPDATE` de renovação é condicionado ao
dono, então um segundo Worker não estende um lease que não tem.

**Uma política de recuperação** (`ExecutionReclaim`), executada pelos dois papéis ao subir (a App em
`StartupExecutionRecoveryListener`, o Worker em `WorkerConfig`) e, pelo Worker, também
periodicamente enquanto ele roda (`ExecutionReclaimScheduler`, numa thread própria, no intervalo de
renovação do lease). Só na partida não bastaria: um Worker que morre com lease ainda válido é
substituído antes de o lease vencer, o substituto não encontra nada vencido, e ninguém olharia de
novo. Rodar a política mais de uma vez é seguro, porque cada escrita é condicional ao estado lido.
Para cada lease vencido:

| Situação | O que acontece |
| --- | --- |
| Tentativas esgotadas | encerrada em `ERROR`, definitivamente |
| Handler declara `resumable()` | volta para a fila - ou, se um pedido idêntico já espera, é encerrada como `REJECTED` (substituída) |
| Não retomável | fechada como `INTERRUPTED`, e um `RECONCILE` é enfileirado para as pastas que ela tocava |

**A ordem dos passos é a arquitetura, não um detalhe:**

```
reivindicar  →  adquirir os locks de caminho  →  contar a tentativa  →  executar
```

Reivindicar é uma transação curta que termina antes de qualquer trabalho começar, então nenhum lock
de linha fica seguro enquanto arquivos se movem. Os locks de caminho vêm depois, em outra conexão. A
tentativa é contada só com os dois na mão, e nada do domínio roda antes de essa contagem estar
persistida.

`claim_count` é o freio de poison job, e **nunca decrementa**. O que o consome:

| Situação | Tentativa | O que acontece |
| --- | --- | --- |
| Caminho ocupado por outra execução | **não** consome | *hand-back*: volta para a fila com um backoff e roda quando o outro soltar |
| Qualquer outra falha entre reivindicar e contar | consome | é cobrada e tratada como falha comum - repetida enquanto houver orçamento, encerrada quando não houver |
| Falha durante o trabalho | consome | mesma política |

A segunda linha existe porque a alternativa não tem freio: uma linha que voltasse para a fila com o
contador congelado em zero seria reivindicada de novo, falharia de novo, e o freio nunca engataria
porque lê justamente o contador que não se moveu.

Um `PENDING` não é trabalho abandonado - nunca foi reivindicado, não tem lease para vencer.

> **ADR:** [0005 - Claim, lease, vivacidade e recuperação](../adr/0005-claim-lease-e-recuperacao.md)

---

## 4. Concorrência sobre arquivos

**Fronteira de mutação.** Mudar arquivos do usuário ou o catálogo da coleção como um todo passa por
ports (`LibraryFileMutations`, `CatalogCollectionMutations`). Quem os detém é trabalho do Worker
alcançável a partir de um handler - nada mais, sem exceções.

Convergir o catálogo para o que o sistema operacional já fez (uma pasta renomeada fora do Nimbus) é
outra autoridade e tem port próprio, `CatalogConvergenceMutations`: é ele que o watcher da App pode
deter, sem alcançar os dois anteriores.

**Exclusão por caminho.** Uma execução cujo trabalho é uma pasta declara onde trabalha, e o
dispatcher toma advisory locks do PostgreSQL sobre a cadeia de prefixos canônicos desses caminhos.
Ancestrais são tomados em modo compartilhado:

- uma operação exclusiva sobre uma pasta impede operações nela e abaixo dela;
- árvores irmãs independentes **não** se bloqueiam por compartilharem um ancestral.

**Nem toda execução tem caminho.** Trabalho definido por uma *consulta*, e não por uma pasta, declara
isso em `ExecutionJobHandler.requiresPathLock()`. São os tipos abaixo, todos pelo mesmo motivo - o
que eles percorrem é o resultado de uma pergunta ao banco, não uma árvore:

| Tipo | O que ele percorre |
| --- | --- |
| `FINGERPRINT_PHOTO`, `FINGERPRINT_VIDEO` | os arquivos daquele tipo que ainda não têm impressão digital |
| `SIMILARITY_PHOTO`, `SIMILARITY_VIDEO` | as impressões digitais que já existem |
| `CATALOG_PURGE` | as linhas de catálogo cujo arquivo sumiu há mais tempo que a janela |

Obrigá-los a inventar um caminho os faria esperar por - e bloquear - trabalho com o qual não têm nada
a ver. Três propriedades sustentam isso:

- **o padrão é sim**, então quem esquece de responder fica dentro da exclusão;
- **quem alcança `LibraryFileMutations` não pode responder não**, e isso é verificado, não confiado;
- **a decisão vem do tipo, nunca de haver ou não um caminho preenchido na linha.** "Sem caminho, logo
  sem lock" deixaria uma execução mutadora sair da exclusão por um campo esquecido; um tipo que exige
  caminho e não nomeia nenhum **falha alto** no dispatcher.

Essa última é a barreira final, não a primeira: o launcher recusa antes de enfileirar um pedido que
não consegue nomear seu recurso (§2). O dispatcher existe para o caso de um launcher futuro errar.

**Quem chega segundo espera, não falha:** a execução volta para a fila com o orçamento de tentativas
intacto e roda quando a primeira soltar. Só contenção de caminho é isenta de gastar tentativa;
qualquer outra falha entre o claim e a contagem consome uma, para que nada possa ser retomado sem
limite (§3).

**Não existe janela de manutenção global.** Dois workloads se excluem simplesmente declarando o
mesmo caminho - é assim que o rebuild de localização e a atualização da base geográfica
se excluem, sem que nenhum saiba que o outro existe.

Todo movimento de arquivo do usuário passa por `SecureFileMove`: baseline SHA-256, verificação byte a
byte e rollback.

> **ADR:** [0006 - Concorrência de mutação](../adr/0006-concorrencia-de-mutacao-do-filesystem.md)

---

## 5. Resultados que a tela lê

Contadores e uma frase cabem na linha da execução. O que é maior - os grupos de fotos semelhantes, o
plano de uma organização, a simulação de um rebuild de metadados - tem tabela própria, com o id da
execução como chave primária.

**Nada parcial aparece.** Ou o registro nasce `BUILDING` e é promovido por um `UPDATE` condicional,
ou o próprio status da execução terminada é a bandeira que o torna visível.

**Os parâmetros fazem parte da identidade do resultado**: um agrupamento pedido a 85% não é
respondido com um calculado a 90%. E um resultado **desatualizado é entregue com a ressalva**, não
escondido - a biblioteca mudou desde o cálculo, mas a resposta continua verdadeira sobre o que
examinou.

Quando não há resultado publicado para o que se pediu, a API responde `202` com a execução a
acompanhar.

### Cancelamento

O pedido de parada é durável (`cancel_requested` na linha), porque quem clica e quem trabalha são
processos diferentes. O handler o consulta em **pontos naturais do próprio trabalho**, nunca numa
cadência inventada, e o ponto tem de ser um em que **nada durável está pela metade**. Quanto disso
existe depende do protocolo de publicação de cada tipo, então o suporte **não é uniforme** - e onde
não existe, isso é dito em vez de contornado.

| Tipo | Onde pode parar |
| --- | --- |
| `SIMILARITY_PHOTO`, `SIMILARITY_VIDEO` | cooperativo: na entrada, uma vez por candidato durante a clusterização, e imediatamente antes de escrever o agrupamento |
| `GEO_DATASET_UPDATE` | apenas antes de a aquisição começar |
| Demais tipos que percorrem itens | nos pontos que cada um já usa para reportar progresso, antes de tocar o próximo item (`ExecutionStopReason`) |
| `EXPLORER_DELETE`, `EXPLORER_QUARANTINE` | não canceláveis - o motivo está em `ExplorerDeletionService` |

**Semelhança** para em qualquer momento até a publicação porque tudo antes dela é cálculo: o
agrupamento só é escrito depois de a análise retornar, e a resposta vigente só é aposentada pela
publicação. Cancelar não deixa nem uma linha `BUILDING` para trás, e o agrupamento que a tela já
mostrava continua sendo a resposta.

**A base geográfica** não é cancelável durante a aquisição, e isso é deliberado. O protocolo é baixar
para um staging, importar numa transação própria e só então promover o que foi baixado; entre o
import e a promoção as tabelas já descrevem uma versão e o disco ainda descreve outra. Não há ponto
seguro ali, e inventar um trocaria um cancelamento por uma base inconsistente. Morte do processo no
meio continua coberta pelo mesmo protocolo, que é por que o tipo é retomável (§3).

**Cancelar termina em `CANCELLED`, nunca em `ERROR`.** Quem apertou um botão não causou uma falha, e
o histórico precisa distinguir as duas coisas - inclusive de `INTERRUPTED`, que é a parada sem pedido
de ninguém: posse perdida no meio do trabalho, ou execução não retomável recuperada de um Worker que
morreu (§3).

> **ADR:** [0007 - Resultados derivados duráveis](../adr/0007-resultados-derivados-duraveis.md)

---

## 6. O que roda de forma assíncrona na App

Exatamente três operações, e nenhuma delas é processamento da biblioteca:

| Runner | Por que não é do Worker |
| --- | --- |
| `UpdateInstallAsyncRunner` | encerra a própria aplicação para o instalador rodar |
| `ExternalToolInstallAsyncRunner` | instala o ffmpeg que o Worker usa - dependência circular se fosse dele |
| `CatalogBackupAsyncRunner` | `pg_dump`/`pg_restore` no cluster que a App supervisiona; o restore derruba as conexões do Worker |

Um quarto `@Async` na App exige decisão arquitetural nova.

> **ADR:** [0008 - As três operações assíncronas da App](../adr/0008-operacoes-assincronas-da-app.md)

---

## 7. O que o build protege

Estas propriedades não são convenção: são teste, e quebram o build.

| Teste | O que ele impede |
| --- | --- |
| `MutationBoundaryArchitectureTest` | um controller alcançar um port de mutação; uma classe nova deter a capacidade sem ser trabalho do Worker; qualquer exceção temporária à regra; um handler que alcança `LibraryFileMutations` declarar-se sem lock de caminho |
| `HeavyWorkloadArchitectureTest` | um `@Async` fora dos três; uma tela alcançar um serviço pesado; um agendador executar em vez de enfileirar |
| `ExecutionLivenessIntegrationTest` | vivacidade deixar de ser respondida pelo lease entre conexões distintas |
| `ExecutionQueueIntegrationTest` | o claim concorrente, a deduplicação e os `UPDATE` condicionais regredirem |
| `ExecutionQueueDedupIntegrationTest` | o claim tomar um pedido que espera enquanto o idêntico roda - o que o índice recusa e o loop repetiria |
| `ExecutionEnqueueRaceIntegrationTest` | dois pedidos idênticos simultâneos, em transações reais, deixarem de virar uma execução só que ambos recebem; as políticas de admissão (1 + 1, pedido periódico) divergirem |
| `FingerprintBacklogEndToEndIntegrationTest` | um tipo ter teste, histórico e build verde sem nunca ter atravessado o dispatcher |
| `SimilarityCancellationIntegrationTest` | um cancelamento publicar resultado parcial, aposentar a resposta vigente ou terminar como erro |
| `EligibilityAnnouncementArchitectureTest` | uma terceira classe construir `EligibilityChanged`; um segundo consumidor do evento; uma classe chamada uma vez por arquivo deter o anunciador e pedir um reagrupamento por item |
| `OperationLockServiceIntegrationTest`, `OwnershipLossIntegrationTest` | os advisory locks e a reconfirmação de posse regredirem |

---

## 8. Onde mexer, ao adicionar um workload

1. Um `ExecutionType` novo.
2. Um payload `record` com `schemaVersion`, em `application/dto`.
3. Um *launcher* na App: valida, escolhe a `dedup_key`, declara os caminhos e enfileira - ou recusa
   com a mensagem pronta, se o pedido não puder nomear o recurso de que precisa.
4. Um `ExecutionJobHandler`: decodifica o payload (recusando esquema desconhecido), reporta progresso
   na linha, honra o sinal de parada onde houver ponto seguro para isso (§5) e fecha com status e
   mensagem. Se o trabalho é uma consulta e não uma pasta, responde `requiresPathLock()` - e não pode
   respondê-lo se alcança `LibraryFileMutations`.
5. Um *reader* para a tela, que lê da linha - nunca de um campo em memória.
6. Se o resultado não couber em contadores, uma tabela pendurada na execução e uma migration.
7. Chaves de mensagem em **todos** os bundles.

Por padrão o workload é do Worker. Ficar na App exige decisão registrada em ADR.

## 9. Como App e Worker se encontram na instalação

A imagem instalada tem **dois launchers nativos** sobre um único jar e um único runtime:
`Nimbus File Manager.exe` é a App e `Nimbus File Manager Worker.exe` é o Worker, este último
sem atalho e sem entrada no menu - invisível como aplicativo, visível como processo. Cada um
tem seu `.cfg`, e é dele que o Worker tira o profile `worker`, o modo headless, a ausência de
migrations e o próprio heap.

O supervisor descobre esse launcher por **existência de arquivo**: a raiz da imagem é o pai de
`java.home`, e o Worker está lá ou não está. Fora de uma instalação - IDE, suíte - não está, e
o caminho de desenvolvimento continua sendo `java -cp`. Não se pergunta de onde a classe foi
carregada: dentro do jar empacotado essa pergunta devolve uma URI de arquivo aninhado, e tratá-la
como caminho derruba a aplicação instalada antes de qualquer tela.

Duas coisas atravessam por argumento, e só duas. O **workspace efetivo** vai da App para o
Worker em todo start e todo restart, porque nem environment nem system property sobrevivem à
fronteira: o Windows dá ao processo elevado um environment novo, e uma JVM filha não herda
system properties. O **pid da App** vai junto, para o Worker não sobreviver a quem o
supervisiona. A conexão do banco **não** viaja: o Worker lê o `cluster.properties` do mesmo
workspace, que é a única fonte de verdade, e recusa-se a iniciar se ele não estiver lá - sem
cair no `localhost:5432` que costuma ser o PostgreSQL de outra coisa.

## 10. Limite conhecido: caracteres do caminho fora da codificação nativa

O workspace efetivo viaja entre os processos do Nimbus pela linha de comando: a App
o encaminha ao reinício elevado (jornal USN) e o passa a todo Worker que inicia ou
reinicia. Isso mantém uma fonte de verdade só, sem variável de ambiente que a
elevação apaga nem arquivo paralelo.

O limite está abaixo dessa camada. O launcher do Java no Windows decodifica a linha
de comando que recebeu usando a codificação nativa da máquina (`sun.jnu.encoding`,
Cp1252 numa instalação pt-BR), e o que não couber ali vira `?` **antes de `main`
existir**. Chamando `java.exe` diretamente, sem PowerShell, sem `Start-Process` e
sem elevação, o mesmo argumento se perde igual.

Na prática: acentuação do português, espaços, `&`, parênteses, apóstrofo, aspas e
barra invertida final atravessam intactos - isso é exercitado de ponta a ponta em
`WindowsCommandLineTest`. Um caminho com caracteres fora da codificação nativa, como
ideogramas numa máquina pt-BR, não atravessa.

Não é limitação do catálogo nem do filesystem do Nimbus: o produto lê e grava esses
arquivos normalmente. É limitação do transporte por linha de comando entre processos.
**O produto não pede que ninguém mude a code page do Windows** (a opção "Beta: Use
Unicode UTF-8") para contornar isso - seria alterar o locale da máquina inteira por
causa de um caminho. O limite é registrado em `WindowsCommandLineTest`: se um JDK
futuro deixar de perder esses caracteres, esse teste falha, e a restrição sai com
prova.