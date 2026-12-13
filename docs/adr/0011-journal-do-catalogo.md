# ADR 0011 — O catálogo é um journal com uma porta só

## Status

Aceita.

## Contexto

A V30 separou o catálogo em três tabelas — `catalog_file` (identidade, conteúdo, lifecycle),
`catalog_file_location` (último lugar conhecido) e `catalog_file_event` (fatos) — e prometeu que os
fatos seriam imutáveis e que haveria uma porta única de escrita. Vinte e oito migrations depois, a
promessa não se cumpriu, e o modelo ficou difícil de entender por quem o mantém:

- **Uma função por fato, nascida em migrations diferentes.** `move_catalog_file`,
  `rename_catalog_file`, `relocate_catalog_file`, `relocate_catalog_folder_contents`,
  `mark_catalog_files_missing`, `mark_catalog_files_deleted`, `record_catalog_files_present`,
  `apply_content_change`, `learn_content_digest`, sobre um `apply_location_change` interno — reescritas
  27 vezes entre a V30 e a V49. Cada uma decide sozinha o que valida, o que trava e o que grava.
- **O vocabulário não é fechado.** `event_type` é texto livre, sem CHECK. Os tipos existentes são os
  que alguma função por acaso escreve.
- **O journal não começa.** Não há evento de inserção: a história de um arquivo começa no primeiro
  movimento, se houver um. No banco real: 146.218 arquivos e **um** evento.
- **O journal morre com o arquivo.** A FK de `catalog_file_event` é `ON DELETE CASCADE`; o purge apaga
  justamente a história que explicaria para onde o arquivo foi.
- **A imutabilidade é convenção.** Nada no banco impede `UPDATE` ou `DELETE` num fato.
- **Há escritores pela porta dos fundos.** O Inventory sobrescreve `sha256`/tamanho/data direto pelo
  mapper (o P0 da auditoria de 2026-08-17); quarentena, restauração e undo mudam o lifecycle pela
  entidade JPA e não registram fato algum; o reaparecimento unitário grava o fato fora da transação que
  promoveu o arquivo.

A causa comum é que "porta única" ficou sendo uma intenção dos chamadores, não uma propriedade do
banco. Cada escritor novo podia escolher, e alguns escolheram o atalho.

## Decisão

### 1. Uma tabela de fatos, `catalog_event`, que sobrevive ao arquivo

Substitui `catalog_file_event`. Cada linha é um fato sobre um arquivo, **autossuficiente**: carrega o
que precisa para ser lida sozinha, sem FK para nada que possa ser apagado.

| Coluna | Significado |
| --- | --- |
| `id` | Ordem global de gravação. |
| `catalog_event_public_id` | Identidade do fato, escolhida pelo chamador antes de agir — é a chave de idempotência de uma retentativa. Única. |
| `catalog_file_id` | O arquivo. **Sem FK**: o fato continua existindo depois do purge. Ids vêm de sequence e nunca se repetem. |
| `seq` | Posição do fato na vida do arquivo: 1, 2, 3… Única por arquivo. O fato 1 é sempre `CATALOGUED`. |
| `event_type` | Do vocabulário fechado abaixo, imposto por CHECK. |
| `path_before`, `path_after`, `path_flavor` | Onde o arquivo estava e onde ficou, conforme o tipo. |
| `content_revision`, `sha256`, `size_bytes`, `modified_at` | O conteúdo depois do fato, quando o fato é sobre conteúdo. |
| `occurred_at`, `recorded_at` | Quando aconteceu e quando o catálogo soube. |
| `source`, `evidence_kind`, identidade de filesystem | Quem observou e com que prova — a proveniência que a V39/V40 já tinham acertado. |

A imutabilidade passa a ser do banco: um trigger recusa `UPDATE`, `DELETE` e `TRUNCATE` em
`catalog_event`.

Não há coluna de execução. A execução que causou um fato já está ligada a ele pelo `movement`, que
reserva o `catalog_event_public_id` antes de agir; uma segunda ligação seria uma coluna que nenhum
escritor preencheria de forma consistente.

### 2. Vocabulário fechado

| Fato | De | Para | O que muda na projeção |
| --- | --- | --- | --- |
| `CATALOGUED` | — | `ACTIVE` | Nasce a location; revisão 1 do conteúdo. |
| `RENAMED` | `ACTIVE`/`MISSING` | o mesmo | Path, mesma pasta. |
| `MOVED` | `ACTIVE`/`MISSING` | o mesmo | Path, outra pasta (com ou sem novo nome). |
| `CONTENT_CHANGED` | qualquer | o mesmo | Digest novo, revisão + 1. |
| `MISSING` | `ACTIVE` | `MISSING` | Nada além do lifecycle: o último path é o que se sabe. |
| `REAPPEARED` | `MISSING`/`DELETED` | `ACTIVE` | Lifecycle; o path é o de antes, porque foi achado onde o catálogo o tinha. |
| `QUARANTINED` | `ACTIVE`/`MISSING` | `DELETED` | Path para dentro da quarentena e lifecycle, num fato só. |
| `RESTORED` | `DELETED`/`MISSING` | `ACTIVE` | Uma operação do Nimbus pôs o arquivo de volta: path e lifecycle, num fato só. |
| `DELETED` | `ACTIVE`/`MISSING` | `DELETED` | Lifecycle; o path fica como último conhecido. |
| `PURGED` | qualquer | — | A projeção some; o journal fica. Último fato possível. |

Um `RENAMED` ou `MOVED` a partir de `MISSING` é o arquivo perdido que a identidade do filesystem ou o
conteúdo reencontraram em outro lugar: o fato é a mudança de lugar, e o lifecycle não muda com ele —
como já não mudava antes deste ADR.

Não existe `BASELINED`: o banco é recriado (seção 6), então todo arquivo nasce por um `CATALOGUED`
de verdade, e o "histórico completo" de qualquer arquivo começa no seq 1 sem exceção.

Aprender o primeiro digest de um arquivo que ainda não tinha um **não** é fato: nada aconteceu com o
arquivo, o catálogo só ficou sabendo de algo que já era verdade. Continua sendo uma escrita da porta
sem evento, como o `learn_content_digest` de hoje.

### 3. Uma porta, e o banco é quem a impõe

Os verbos continuam um por fato — mover, renomear, relocar uma pasta, marcar ausente, remover,
mudar o conteúdo, e os que faltavam: catalogar, pôr em quarentena, restaurar, purgar. Cada verbo
decide o que só ele sabe decidir: as travas do lugar de destino (os advisory locks de pasta e de path
que a V31 e a V34 introduziram, sempre pasta antes de path), a checagem de que o destino está livre,
o CAS de revisão e digest do conteúdo. Juntar tudo numa função com um `CASE` por tipo trocaria um
tipo de confusão por outro.

O que deixa de ser de cada verbo é **gravar o fato**. Uma função interna, `append_catalog_events`,
recebe um lote de rascunhos (`catalog_event_draft`) e é o único `INSERT` em `catalog_event` que
existe; todo verbo passa por ela. Na mesma transação do verbo, ela:

1. trava as linhas dos arquivos em ordem de id, para dois lotes nunca se esperarem em ordem trocada;
2. confere a transição de lifecycle contra a tabela da seção 2 (`catalog_event_follows`) — o
   vocabulário e as transições moram num lugar só — e recusa com `NB009` um arquivo que ainda não foi
   catalogado, um já catalogado que pede `CATALOGUED` de novo, ou uma transição que não existe;
3. numera cada fato com o próximo `seq` do seu arquivo.

A idempotência fica com o verbo, porque só ele sabe o que é "o mesmo pedido": os verbos de lugar
procuram o `catalog_event_public_id` **antes** de olhar o estado atual — uma retentativa descreve o
mundo de antes do seu próprio sucesso, e julgada pelo mundo de agora pareceria desatualizada — e os
verbos de lote filtram os arquivos que já estão no estado pedido. A unicidade do
`catalog_event_public_id` é a rede embaixo dos dois.

Os verbos em lote (ausência e remoção de muitos arquivos, relocação de pasta, purge) continuam
set-based e chamam a mesma gravação para o conjunto, sem uma ida ao banco por arquivo.

A porta deixa de ser uma intenção porque **as tabelas da projeção passam a recusar quem não for
ela**: triggers em `catalog_file` e `catalog_file_location` rejeitam mudança de lifecycle, de path e
de conteúdo, e o `DELETE` de arquivo, a menos que a própria porta tenha marcado a transação
(`set_config(..., true)`, local à transação). E um constraint trigger **adiado para o commit**
recusa um `catalog_file` que termine a transação sem o seu `CATALOGUED` — a inserção também passa a
ser fato, sem que a porta precise conhecer as dezenas de colunas de identidade que a entidade JPA
grava.

O resultado é o que a V30 queria e não tinha como garantir: um escritor novo que tente o atalho
**falha no primeiro teste**, em vez de funcionar em silêncio.

No Java, os verbos só são chamados pelos escritores JDBC que já existem para isso
(`CatalogLocationWriter`, `CatalogLifecycleWriter`, `ContentChangeWriter`), mais os verbos novos
(`catalogue`, `quarantine`, `restore`, `reappear`, `purge`), e as colunas de lifecycle, revisão e path
ficam somente-leitura no mapeamento JPA. O `sha256` continua gravável pela entidade só porque aprender
o primeiro digest não é fato; sobrescrever um digest que já existe é recusado pelo banco.

Essas colunas também não têm setter nas entidades. Somente-leitura no mapeamento quer dizer que o
Hibernate deixa a coluna fora do `UPDATE`: com o setter, um `setLifecycleStatus` seguido de `save`
compilaria, mudaria o objeto em memória e não gravaria nada, sem erro e sem fato — e a releitura na
mesma sessão ainda devolveria o valor novo do cache. Sem o setter, o atalho não compila. Os testes que
precisam de uma entidade em outro estado usam `CatalogFiles.heldAs`, que só alinha a cópia em memória
com o que uma porta gravou.

A porta de lifecycle deixou de incrementar o `version` otimista. Ele subia para impedir que uma
entidade lida antes da mudança gravasse o lifecycle antigo por cima; agora a entidade não grava o
lifecycle e o banco recusa quem tentar, então o incremento só faria falhar um save legítimo da mesma
linha na mesma transação — que é o que o Inventory faz ao reencontrar um arquivo.

O purge é a única porta que remove linhas que a sessão JPA pode estar segurando. Ele grava o que está
pendente antes e esvazia a sessão depois, o mesmo contrato do `@Modifying(clearAutomatically = true)`
das consultas de `DELETE` que ele substitui.

Nenhum código de produção lê o journal hoje, então não há entidade JPA para `catalog_event`: ela seria
código sem uso. As provas o leem por SQL.

### 4. Movement é a intenção; o fato é o journal

`movement` continua sendo a operação física (o pedido, o estado, o undo) e continua apontando para o
fato que reservou (`catalog_event_public_id`). Não vira FK porque a operação é preparada **antes** de
o fato existir — é a reserva da identidade que torna a retentativa idempotente.

### 5. Versões de conteúdo são fatos, não uma tabela

A proposta inicial previa uma tabela `content_version`. Ela não entra: cada revisão do conteúdo já é
um fato do journal (`CATALOGUED` é a revisão 1, cada `CONTENT_CHANGED` a seguinte), com digest,
tamanho e data. Uma tabela à parte guardaria a mesma coisa duas vezes — e duas fontes para a mesma
resposta é exatamente o tipo de confusão que este ADR existe para remover. Os derivados continuam
presos a `content_revision`, que a porta incrementa.

### 6. O banco é recriado

Mesma decisão da V30, tomada de novo e de forma explícita: a migration desta mudança **não** carrega
os dados do catálogo. Ela **se recusa a rodar** num banco com arquivos catalogados, com uma mensagem
dizendo que o banco precisa ser recriado — em vez de apagar o catálogo em silêncio, que seria o pior
jeito de descumprir a regra de *Persistência* do `AGENTS.md`.

Num banco recriado, o inventário cataloga tudo de novo e cada arquivo ganha o seu `CATALOGUED`.

### 7. A prova

Além da prova de cada fato e de cada recusa, um teste de integração **refaz a projeção a partir do
journal** — dobra os fatos de cada arquivo em ordem de `seq` — e afirma que o resultado é igual ao que
está em `catalog_file` e `catalog_file_location`. É o que impede que a projeção e o journal divirjam
sem ninguém notar.

Não é event sourcing: a projeção continua sendo a leitura de todas as telas. O journal é a história e
a prova, e o replay é o teste de que as duas contam a mesma coisa.

## Consequências

- Instalações existentes precisam recriar o banco e reinventariar; fingerprints e metadados são
  recalculados.
- Toda mudança de lugar, lifecycle ou conteúdo de um arquivo passa a ter uma linha que diz o quê,
  quando, quem viu e com que prova — inclusive inserção e purge.
- As funções de hoje são recriadas sobre `catalog_event` e `append_catalog_events`, com as mesmas
  assinaturas onde o comportamento não muda, para que os escritores Java e as provas que já existem
  continuem valendo; `catalog_file_event` sai, e `record_catalog_files_present` passa a se chamar
  `reappear_catalog_files`, porque decide sozinho quais arquivos de fato reaparecem.
- Um digest diferente encontrado pelo Inventory num arquivo já catalogado não é mais gravado pelo
  mapper: o arquivo vai para a verificação de conteúdo, que é quem registra o `CONTENT_CHANGED`.
- O rebuild de metadados deixa de apagar o digest de um arquivo compactado com extensão de mídia: o
  digest continua verdadeiro, e apagá-lo seria mudar o conteúdo sem fato.
- O caminho que hoje contorna a porta (mapper do Inventory, lifecycle por entidade na quarentena,
  restauração e undo) deixa de compilar contra o mapeamento ou de passar pelos triggers, e é
  reescrito para dizer o fato.
- Ficam fora deste ADR: tabela `library`, restrições de `execution` e separação de roles de banco.
  A auditoria as recomenda, mas são decisões independentes desta.