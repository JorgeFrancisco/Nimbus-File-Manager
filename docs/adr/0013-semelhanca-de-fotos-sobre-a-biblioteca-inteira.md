# ADR 0013 - Semelhança de fotos sobre a biblioteca inteira, com relações duráveis

## Status

Aceita.

## Contexto

A análise de semelhança de fotos tinha um teto por execução (`MAX_CANDIDATES = 8000`), introduzido
como proteção de memória, e agrupava chamando `score()` de dentro do laço de agrupamento. As duas
escolhas foram medidas no acervo real e nenhuma se sustentou: o teto truncava a maior parte da
biblioteca sem que a memória fosse o problema, e o custo do agrupamento vinha da estrutura do
algoritmo, não das métricas.

Este registro reúne as medições e as decisões que saíram delas. O que ainda está aberto sobre o
assunto - a calibração do raio e a geração global indexada de candidatos - continua no
[backlog operacional](../backlog-operacional.md), §3.1.

## Decisão

- **Foto não tem teto por execução.** A análise considera a biblioteca elegível inteira. Vídeo seguiu
  o mesmo caminho depois - relações duráveis, cobertura, `REGROUP` e `ADD`, sem teto -, mas os dois
  caminhos continuam independentes; as medições abaixo são de foto.
- **O agrupamento consome relações já aprovadas, duráveis**, em vez de calcular semelhança de dentro
  do laço.
- **Remoção reagrupa (`REGROUP`) e chegada compara só o que é novo (`ADD`)**, com a resposta
  provada equivalente à de um rebuild completo do mesmo conjunto final.
- **A escolha entre ADD e REBUILD é derivada do custo**, não configurada.

## O teto por execução

O que a medição mostrou, e que retirou a razão de ser do teto (`SimilarityProductionPathSpike`,
acervo real de 119.830 fotos, raio 96, SSIM ≥ 95):

| fase | tempo | heap ao final |
| --- | --- | --- |
| carga (hashes + amostras, na forma das linhas de produção) | 5,78 s | 469 MB |
| varredura de Hamming (7,18 bilhões de pares) | 20,50 s | 360 MB |
| SSIM sobre 1.333.420 candidatos + relações | 6,27 s | 362 MB |
| agrupamento (11.481 grupos, 26.390 arquivos agrupados) | 0,06 s | 328 MB |
| **total** | **32,60 s** | **pico observado 469 MB** |

O pico é **11,4% do `-Xmx4g` do Worker**, que é onde este caminho roda. A estrutura de relações
ocupa 0,9 MB. O teto foi introduzido como proteção de memória e a memória nunca foi o problema: o
que ele fazia, na prática, era **truncar 93% do acervo**.

Como a remoção foi feita:

- a query de elegíveis passou a aceitar `LIMIT NULL` - a ausência de limite, na leitura do próprio
  PostgreSQL - em vez de ganhar uma segunda cópia do predicado de exclusão, que é sutil e já custou
  um defeito. Vídeo continua passando seu teto para a mesma query. Provado contra PostgreSQL real em
  `SimilarityCappedSelectionIntegrationTest`;
- `candidateLimit` **saiu do `parametersDigest`** de foto. O digest muda, então toda resposta
  publicada sob o teto vira família própria e deixa de ser lida - o que é o desfecho honesto, porque
  aqueles resultados *eram* sobre 8.000 arquivos. Custa uma análise completa, uma vez;
- o `ACTIVE` antigo **não é apagado nem rebaixado**: ele simplesmente pertence a outra família e não
  é mais encontrado. O `supersedeActive` só age dentro da família nova, na promoção do novo
  `BUILDING`, então a resposta anterior continua servindo a tela até o instante em que a nova é
  publicada;
- as **relações e a cobertura sobrevivem**: são chaveadas por `(algorithm_id, max_distance,
  min_similarity)`, e não pelo digest, exatamente para que exclusão e ajuste de recorte não
  descartassem fatos que não mudaram. Os 8.000 arquivos já cobertos continuam cobertos.

## Agrupamento, relações duráveis e chegada incremental

**Achado de P&D - o custo do agrupamento é estrutural, não das métricas.** Medido sobre a biblioteca
inteira (119.813 fotos, raio 96, SSIM >= 95, chamando o `SimilarityCompleteLinkageGrouper` de
produção):

- o agrupamento faz **~6,37 bilhões** de chamadas a `score()` - 88,8% de todos os pares possíveis -
  porque cada foto sem grupo é comparada contra um representante de cada cluster já formado, e os
  clusters são dezenas de milhares. Custa **351 s**, contra ~24 s para calcular as mesmas relações
  uma única vez;
- a memoização de `score()` teve **zero acertos** durante o agrupamento, com ~68 MB de footprint:
  cada par é perguntado no máximo uma vez, porque o candidato para no primeiro cluster compatível.
  O memo só rende depois, no `worstScore` de cada grupo;
- por parar no primeiro cluster compatível, o algoritmo é **guloso e dependente da ordem** - uma foto
  entra no primeiro grupo aceitável, não no melhor -, e 202.510 pares dentro do raio nunca chegam a
  ser avaliados;
- a latência de cancelamento **não** é problema: 119.813 checkpoints, intervalo médio de 2,9 ms e
  pior caso de 0,06 s.

**Comparação feita, e implementada.** O agrupamento passou a consumir um **grafo esparso de relações
já aprovadas** (`ApprovedRelations`, adjacência comprimida) em vez de chamar `score()` de dentro do
laço; `SimilarityRelationGrouperTest` prende os dois agrupamentos ao mesmo resultado. As relações
aprovadas ficaram **duráveis** (`similarity_relation`, V26), chaveadas por
`(algorithm_id, max_distance, min_similarity)` - e não pelo `parametersDigest`, porque exclusão e
política de seleção decidem *quais arquivos entram*, não se dois arquivos se parecem.

**Incrementalidade - o que existe e o que falta.**

- **REMOVE está implementado.** `SimilarityRunMode.REGROUP` reagrupa a partir das relações
  sobreviventes, sem Hamming e sem SSIM, e publica pelo protocolo de sempre (`BUILDING` invisível →
  promoção curta). Só os arquivos que participam de alguma relação são carregados: quem não tem
  vizinho aprovado só formaria grupo de um e nunca é o motivo de outro candidato ser recusado.
- **O reagrupamento inteiro roda de novo, de propósito.** A colocação é gulosa, então um arquivo pode
  ser a razão de outro ter sido recusado; editar os grupos publicados manteria a recusa para sempre.
  O contraexemplo (A~B, A~C, B≁C: remove B e o certo é `{A, C}`) está preso em
  `SimilarityIncrementalEquivalenceTest` e em `PhotoSimilarityRegroupTest`.
- **A promoção é guardada.** Um regroup só substitui o `ACTIVE` de que ele *derivou*
  (`publishIfStillBasedOn`, `UPDATE` condicional pelo id). Se um rebuild publicou no meio do
  caminho, o regroup é descartado - ele tiraria de circulação uma resposta mais completa.
**Medido no acervo real (119.830 fotos, raio 96, SSIM >= 95).** O spike que produziu esta tabela foi
removido no cleanup de P&D - a decisão que ele sustentava (relações duráveis, writer JDBC, REGROUP)
já está no código e protegida por testes; os números ficam aqui como **histórico de medição**, não
como contrato. Duas execuções, uma com o JaCoCo ligado e outra sem, porque o baseline anterior de
~37 s não
registrava em qual regime foi tirado. As contagens saíram idênticas nas duas - 1.333.420 pares dentro
do raio, 31.747 relações, 11.481 grupos, 26.630 arquivos participando de alguma relação -, o que
confirma que só os tempos variaram.

| fase | com JaCoCo | sem JaCoCo |
| --- | --- | --- |
| análise completa (scan + SSIM + clustering) | 77,4 s | 50,0 s |
| persistir 31.747 relações (32 idas de 1.000) | 5,6 s | 5,0 s |
| escrever o agrupamento como BUILDING | 34,4 s | 43,0 s |
| promover (retirar + publicar) | 0,07 s | 0,05 s |
| REGROUP: ler + indexar + carregar + clusterizar | 4,2 s | 5,1 s |
| REGROUP total | 35,3 s | 38,3 s |

Três leituras, e a terceira é a que muda o próximo passo:

- **A durabilidade saiu barata.** 5 s e 7,5 MB para 31.747 relações. Era o risco da tabela nova e ele
  não se materializou.
- **A incrementalidade entrega o que prometia, no trecho que ela cobre.** O trabalho que o REGROUP
  substitui custa 4-5 s contra 50-77 s de análise, de dez a dezoito vezes menos.
- **O gargalo mudou de lugar: passou a ser escrever o agrupamento** - e foi corrigido logo em
  seguida (abaixo).

Ressalva: as fases ligadas a banco e I/O variaram até 30% entre as duas execuções, com a aplicação
rodando ao lado e disputando CPU. O que é estável e comparável são as contagens e a ordem de
grandeza, não o segundo exato. Medido depois, com a máquina livre, a análise deu 38 s: **os 77 s da
primeira corrida eram contenção, não regressão**, e o baseline de ~37 s se reproduz.

**A materialização do BUILDING, medida e corrigida.** `SimilarityPublisher.build` gastava 31-43 s
para 11.481 grupos e 26.630 membros. A causa saiu do `pg_stat_statements` e das estatísticas do
próprio Hibernate, não de suposição:

| | JPA (antes) | writer JDBC |
| --- | --- | --- |
| relógio de parede | 37,5 s | **3,4 s** |
| inserts de entidade × statements preparados | 38.113 × 38.113 | 2 × 2 |
| tempo dentro do servidor | 3,9 s | 2,0 s |
| **tempo fora do servidor** | **33,6 s** | **1,4 s** |
| linhas e tamanho em disco | 11.481 / 26.630 · 6496 kB | idêntico |

Um insert preparado por insert executado: **não havia lote nenhum**. E não era configuração ausente -
as três entidades usam `GenerationType.IDENTITY`, e o Hibernate precisa da chave gerada antes de
guardar a entidade, então não pode adiar o insert. Definir `hibernate.jdbc.batch_size` não teria
mudado nada. Era também o que fazia obter o id de cada grupo custar uma ida e volta: 11.481 grupos,
11.481 chamadas.

`SimilarityGroupingWriter` faz JDBC em lote, no mesmo molde do `SimilarityRelationWriter`, e
**reserva** os ids dos grupos numa ida só (`nextval` sobre `generate_series`) em vez de recebê-los um
a um. Os membros não reservam nada, porque ninguém aponta para eles. Nada mudou na estratégia global
de ids: as entidades mantêm o mapeamento e a sequence é a que o `BIGSERIAL` criou. A ordem de leitura
da tela vem de `position`, nunca do id, o que é o que torna a reserva segura.

No acervo real o BUILDING caiu de 31-43 s para **2,4-2,5 s**, e com ele o REGROUP inteiro de 35-38 s
para **5,8 s**. Com a persistência nessa ordem de grandeza, **o desenho continua simples**: regroup
gera um BUILDING completo e promove atomicamente. Copy-on-write e versionamento parcial ficam
descartados enquanto o número for este.

**ADD incremental - implementado.** O que faltava era saber, a partir da tabela de relações, *quais
arquivos* um conjunto de relações cobriu: só aprovações são gravadas, então um arquivo analisado que
não casou com nada não aparecia em lugar nenhum. `similarity_relation_coverage` (V27) responde isso
com uma linha por arquivo incorporado, chaveada por `(algorithm_id, max_distance, min_similarity)` -
as mesmas três colunas da tabela de relações, e pelo mesmo motivo.

O que uma linha de cobertura significa: **o arquivo faz parte do universo relacional daquela
configuração** - todo par entre ele e todo outro arquivo coberto já foi avaliado, qualquer que tenha
sido o veredito. Não significa "elegível hoje": a cobertura **sobrevive** a exclusão, quarentena e
deleção lógica, porque nenhuma delas muda o que duas imagens parecem. É isso que torna o retorno de
um arquivo gratuito em vez de uma recomputação.

A regra que isso impõe ao ADD, e o contraexemplo que a justifica:

- os novos `N` são comparados contra o conjunto **coberto** `C` e entre si - `N × C + N × N`, nunca
  `C × C`;
- comparar contra o conjunto **elegível** deixa um buraco que nenhum flag por arquivo registra: se A
  está coberto mas oculto quando B chega, B pula A, os dois terminam cobertos, e o par A-B nunca é
  avaliado por ninguém. `SimilarityCoverageModelTest` prende esse contraexemplo e as nove situações
  que a regra tem de sobreviver;
- `C × C` não é perguntado porque a resposta não pode ter mudado: parecer-se é fato sobre os dois
  arquivos, e nenhum deles foi tocado. Um par cujo veredito poderia ter mudado tem um arquivo
  refingerprintado dentro, e esse arquivo **não** está coberto - `forget` apaga relações e cobertura
  juntas, e ele volta para `N`.

Ordem transacional: **relações primeiro, cobertura depois, na mesma transação**. Conceder cobertura
antes transformaria uma queda em buraco silencioso permanente (o arquivo apareceria incorporado e
nunca mais seria comparado); a ordem inversa é apenas desperdício - o arquivo continua novo e a
repetição faz upsert sobre as mesmas linhas.

Carga em dois passos, e é o que faz o ADD valer a pena: o scan de distância precisa dos hashes de
toda a biblioteca (32 bytes cada, 3,7 MB medidos) e o SSIM precisa das amostras (1 KB cada, 117 MB
para a biblioteca inteira) **apenas dos pares que sobreviveram ao raio** - 16 MB no maior lote
medido. Carregar linhas do jeito do rebuild gastaria o custo de leitura de um rebuild para evitar um
rebuild.

**Gatilho e coalescing.** O `dedup_key` de um ADD nomeia **só a família** (mídia, algoritmo, versão,
`parametersDigest`) e termina em `ADD` - sem o digest de composição que a chave de rebuild carrega.
Essa única diferença é o que impede um backup de celular de publicar uma vez por foto: um rebuild é
sobre um instantâneo, então dois pedidos sobre instantâneos diferentes são trabalhos diferentes; uma
chegada é sobre *o que for novo quando ela começar*, então dois pedidos são o mesmo trabalho.

O coalescing é da fila, não de um timer - a regra 1 + 1 já permite exatamente um pedido esperando
enquanto um roda, então fotos que chegam durante a execução se juntam no único sucessor, e fotos que
chegam enquanto esse sucessor espera são absorvidas por ele. Nada se perde e nada é reagendado. O
`PhotoFingerprintJobHandler` pede um ADD por *threshold já analisado* quando um drain escreveu
fingerprints - os thresholds saem da cobertura, porque o threshold é preferência de tela por usuário
e não há usuário no worker; e não se pede nada antes da primeira análise, porque não existe resposta
para uma chegada trazer em dia.

**Equivalência com o rebuild, provada.** `PhotoSimilarityAddTest` (14 cenários) e
`PhotoSimilarityAddEquivalenceTest` (60 intercalações aleatórias, mais uma chegada por vez) rodam o
caminho de produção - distâncias, SSIM, colocação gulosa, cobertura - sobre um banco simulado em
memória e comparam o resultado com o **rebuild completo do mesmo conjunto final**, calculado pelas
mesmas classes. Nenhuma expectativa escrita à mão: a resposta certa é a que o rebuild dá.

**Defeito encontrado nessa fatia.** `PhotoSimilarityService` é `@Transactional(readOnly = true)` na
classe, e no PostgreSQL isso não é dica - chega na conexão como `SET TRANSACTION READ ONLY` e o
driver recusa todo insert feito por baixo, relações inclusive. Ou seja: **o rebuild nunca conseguiu
gravar relações através do serviço**; as medições anteriores chamavam o writer direto e por isso não
viram. `analyze` e `add` passaram a `NOT_SUPPORTED` - a análise roda fora de transação e o writer
abre a sua, curta, que é onde relações e cobertura ficam atômicas. `SimilarityAddIntegrationTest`
roda contra PostgreSQL real e **sem** `@Transactional`, de propósito: envolver o teste tornaria as
fronteiras dele, e não as do produto.

### Benchmark do ADD no acervo real

`SimilarityAddCostSpike`, opt-in, leitura pura sobre a biblioteca de **119.830 fotos** (raio 96,
SSIM ≥ 95). Rebuild e chegada medidos no mesmo processo, minutos um do outro, porque segundos
absolutos variam com contenção e razão medida em execuções distintas já foi lida como regressão
aqui.

Scan de distância do **rebuild completo**: **23,70 s** para 7.179.554.535 comparações (**3,30 ns**
cada), 1.333.420 candidatos dentro do raio.

| chegadas | comparações | hamming | candidatos | amostras lidas | I/O amostras | SSIM | total comparação | vs rebuild |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | 119.829 | 9 ms | 8 | 9 (0,01 MB) | 71 ms | 9 ms | **88 ms** | 268× |
| 10 | 1.198.245 | 40 ms | 124 | 134 (0,13 MB) | 63 ms | 2 ms | **105 ms** | 226× |
| 100 | 11.977.950 | 60 ms | 1.791 | 1.712 (1,67 MB) | 110 ms | 21 ms | **192 ms** | 124× |
| 1.000 | 119.329.500 | 684 ms | 24.507 | 16.726 (16,3 MB) | 228 ms | 124 ms | **1,04 s** | 23× |

Relações aprovadas: 0, 0, 13 e 475. As fases que **escrevem** não entram nesta tabela e não foram
medidas aqui - medi-las significaria escrever no acervo. São as mesmas para os dois caminhos
(BUILDING 2,4-2,5 s, promoção 0,05-0,07 s) e, no caso das relações do ADD, ordens de grandeza
menores que as 31.747 do rebuild, que custaram 5 s.

Somando o que já estava medido, um ADD de 1.000 fotos custa ~1 s de comparação mais os ~5,8 s do
REGROUP completo (ler relações, carregar participantes, agrupar, BUILDING, promover) - **~7 s contra
os ~50,7 s do rebuild**.

### Crossover

Um rebuild compara `C × (C − 1) / 2`; uma chegada de `N` compara `N × (C − N) + N × N / 2`. Ao mesmo
custo por comparação - e é o mesmo laço, o mesmo layout de memória e os mesmos 3,30 ns -, as duas
fases se igualam em **N ≈ 59.914, metade da biblioteca**. Não há crossover em 1.000 nem perto disso:
a projeção vem das contagens medidas, não de intuição.

No **total** o crossover é ainda mais alto, porque o rebuild paga duas coisas que a chegada não
paga: os 117 MB de amostras de toda a biblioteca e o SSIM dos 1.333.420 candidatos. A política
prática que isso autoriza: **escolher ADD ou REBUILD pelo tamanho de `N`**, com o ponto de virada na
casa das dezenas de milhares - não em centenas, não em milhares.

### `MAX_CANDIDATES = 8000` - removido de FOTO

Os três pré-requisitos foram cumpridos: o pico de heap sobre a biblioteca inteira foi medido (469 MB
contra 4 GB), o efeito no digest foi decidido como comportamento desejado, e a primeira execução
após o upgrade passou a ser tratada como REBUILD por regra derivada. Detalhes em *O teto por execução* acima.

**A regra ADD × REBUILD, derivada e não escolhida.** As duas rotas produzem a mesma resposta, então
a única pergunta é custo, e o custo de ambas é dominado pela varredura de distância:

- uma chegada varre a biblioteca inteira **uma vez por recém-chegado** - `N × T` iterações, para
  `T = N + C`. Note que são *iterações*, não pares: os pares avaliados são `N × C + N × N / 2`, mas
  a varredura visita também os arquivos que pula, e é esse custo que aparece no relógio;
- um rebuild varre cada par uma vez - `T × (T − 1) / 2`.

A chegada é mais barata enquanto `N × T < T² / 2`, ou seja enquanto `N < T / 2` - e como `T = N + C`,
**enquanto os recém-chegados forem menos que os já cobertos**. O empate fica com a chegada, que ainda
soma às relações em vez de apagar e reescrever o conjunto da família.

A medição no acervo confirma a fórmula: 684 ms para 1.000 chegadas contra 23,70 s da varredura de
rebuild sobre as mesmas 119.830 fotos.

**No upgrade** - 8.000 cobertos, 111.830 não - a regra escolhe REBUILD sozinha, que é o certo: um ADD
nessa proporção faria 13,4 bilhões de iterações contra 7,18 bilhões do rebuild. Depois dele a
cobertura nomeia a biblioteca inteira e as chegadas seguintes voltam ao caminho incremental normal.

**Achado empírico - hipótese de P&D, não critério de produção.** Nos pares inspecionados manualmente
na faixa Hamming 97-128, o brilho médio **não** separou desejados de indesejados (a hipótese inicial
de "imagem escura = falso positivo" saiu refutada: os indesejados eram claros). A quantidade de
estrutura da amostra, aproximada pelo desvio-padrão dos 1024 bytes de luminância, mostrou separação
forte nos casos observados. Nada disso é critério de produção, e nenhuma regra foi derivada daí.

## Consequências

- A primeira análise após remover o teto é um REBUILD, porque o `parametersDigest` de foto mudou; a
  partir dela as chegadas seguem o caminho incremental.
- Relações e cobertura são chaveadas por `(algorithm_id, max_distance, min_similarity)` e sobrevivem
  a exclusão, quarentena e deleção lógica.
- Os números das tabelas são **medição**, não contrato: o que os protege no código são os testes
  citados em cada seção.