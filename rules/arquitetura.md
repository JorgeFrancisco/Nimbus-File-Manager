> Parte das regras do projeto. O índice, a hierarquia dos documentos e o que vale em qualquer tarefa estão no
> [`AGENTS.md`](../AGENTS.md).

# Arquitetura

O código é **agrupado por domínio** (`catalog`, `inventory`, `organization`, `duplicate`, `metadata`, `geolocation`, `media`, `execution`, `security`, `timeline`, `settings`, `thumbnail`, `processing`, `quarantine`, `conversion`, `map`, `telemetry`, `statistics`, `preferences`, `notification`, `time`) e, **dentro de cada domínio**, separado em **camadas hexagonais** (ports & adapters). O bootstrap (`NimbusFileManagerApplication`) fica na raiz do pacote.

## Camadas por domínio

Cada domínio `<d>` se organiza em três camadas:

- **`<d>/domain`** - núcleo de negócio. `domain/model` (entidades `@Entity` + value objects), `domain/enums` (enums do domínio) e `domain/repository` (interfaces Spring Data = **ports**, com `domain/repository/projection` para as projections que os ports retornam).
- **`<d>/application`** - casos de uso e orquestração. Services, coordenadores, runners e helpers de regra (`resolver`, `rule`, `batch`, `watch`, `explorer`, `fingerprint`…), além de **`application/dto`** (todo DTO/record de dados do domínio - request, response, view, raw).
- **`<d>/infrastructure`** - adapters. `infrastructure/rest` (controllers REST), `infrastructure/web` (controllers MVC + view-models), `infrastructure/persistence` (repositórios JDBC custom - adapters concretos sem interface Spring Data) e `infrastructure/config` quando o domínio tem `@Configuration`/`@ConfigurationProperties` próprios. Glue externo (ProcessRunners, FFM/nativo, adaptadores HTTP, provedores de e-mail) mora em `infrastructure`.

**Direção da dependência (inviolável):** `infrastructure → application → domain`. O `domain` não conhece framework de entrega nem adapters; a `application` não conhece `infrastructure`. Por isso as projections retornadas por um port ficam em `domain/repository/projection` (nunca em `infrastructure`).

## Shared kernel (`shared`)

Modelo e adapters **transversais** (usados por ≥3 domínios ou sem dono único) vivem em `shared`, com a mesma estrutura de camadas: `shared/domain/model` (ex.: `CatalogFile`, `Execution` e família, `Movement`, `Photo`, `Video`, `MediaMetadata`, `StatusMessage`), `shared/domain/enums` (ex.: `FileType`, `LifecycleStatus`, `ExecutionStatus`), `shared/domain/repository` (ports sobre entidades do kernel, ex.: `CatalogFileRepository`, `ExecutionRepository`), `shared/application/dto` (DTOs genéricos como `PagedResponse`, `SizeResponse`) e `shared/infrastructure` (advices/handlers globais, config de bootstrap). Utilitários gerais (`util`, `i18n`, `concurrent`) ficam em `shared`. **Domínios dependem de `shared`, nunca o contrário.** Uma entidade/enum de dono único fica no `domain` do dono; só sobe para `shared` quando de fato é cross-cutting.

## Controllers (`infrastructure/rest` · `infrastructure/web`)

- Recebem requisições, validam entrada e orquestram chamadas; **nunca** implementam regra de negócio.
- Advices/handlers globais transversais (`RestExceptionHandler`, `AppViewModelAdvice`) vivem em `shared/infrastructure`. Como não há mais um pacote único `api`/`web`, o `basePackages` desses advices **lista explicitamente** os pacotes `*.infrastructure.rest` (REST) ou `*.infrastructure.web` (MVC). Ao criar um domínio com controller novo, **incluir seu pacote nessa lista** - senão o advice/handler deixa de disparar para ele.

## Services (`application`)

- Concentram regra de negócio e coordenam transações; não conhecem a camada de entrega.

## Repositories (`domain/repository` · `infrastructure/persistence`)

- Acesso a dados exclusivamente; nenhuma regra de negócio (ver Persistência).

## Entities (`domain/model`)

- Representam persistência; evitar lógica complexa. Excluídas da cobertura via `**/domain/model/**`.

## DTOs (`application/dto`)

- Transporte de dados; sem comportamento.
- **Todo DTO sem lógica** (record/classe puramente de dados) **reside no package `application/dto` do seu domínio** (genéricos em `shared/application/dto`). Fica fora da medição de cobertura (o JaCoCo exclui `**/dto/**`), evitando cobrar cobertura de acessores/records gerados. Um Parameter Object extraído por causa da regra S107 também nasce nesse package.

## Configuração (`infrastructure/config`)

- **Configurações funcionais, agrupadas ou pertencentes a um namespace do Nimbus File Manager** (`nimbus-file-manager.*`) devem usar `@ConfigurationProperties` - classe/record tipado, registrado em `@EnableConfigurationProperties`, injetado por construtor (ex.: `NimbusFileManagerProperties`, `BoundaryDatasetProperties`, `InventoryWatchProperties`). Uma classe dedicada quando o namespace é próprio; um componente do agregado quando cabe num record existente. O binding tipado centraliza defaults, valida na inicialização e mantém a testabilidade (o teste constrói a properties sem contexto Spring). O wiring do Spring (config de bootstrap) e as properties do agregado vivem em `shared/infrastructure/config`.
- **`@Value` só é aceitável** para valores isolados de infraestrutura ou propriedades nativas do Spring, **quando uma classe dedicada não trouxer ganho real de coesão ou testabilidade**.

---

# Arquitetura hexagonal e abstrações

A arquitetura hexagonal deve ser aplicada de forma **pragmática, não cerimonial**.

- **Isolamento do domínio.** Nenhuma classe em `**/domain/**` depende de `**/application/**`, `**/infrastructure/**`, framework, tecnologia ou sistema externo. A dependência aponta sempre para dentro (`infrastructure → application → domain`); domínios dependem de `shared`, nunca o contrário. O que um port de repositório **retorna ou recebe é contrato do domínio**: projections, filtros e value objects de consulta vivem em `<domínio>/domain/repository/projection`, nunca em `application/dto`. *Verificável:* nenhum `import` de `.application.`/`.infrastructure.` dentro de `src/main/java/**/domain/**` (o build deve manter isso em zero). **A regra é sobre código de produção.** Um **teste de integração co-localizado** num package `domain` pode importar o service de `application` que ele exercita - é justamente o serviço que escreve pelo repositório sob teste (ex.: `DuplicateExclusionRepositoryIntegrationTest`, `MovementSummaryQueryIntegrationTest`). Isso **não** é inversão de dependência: o artefato publicado continua com o `domain` isolado.
- **Portas e adaptadores nas fronteiras reais.** Adaptadores de I/O externo (ffmpeg/exiftool/mediainfo, HTTP, filesystem, e-mail, glue nativo) ficam **só** em `infrastructure`. Suporte de domínio que atravessa inevitavelmente a fronteira do framework (ex.: `ClockHolder`, ponte estática para os callbacks `@PrePersist`/`@PreUpdate` das entidades, que não recebem injeção) mora no domínio (`shared/domain`), não em `application`.
- **Abstração só onde paga.** Criar uma porta/interface quando ela isola uma fronteira real - um sistema externo, uma tecnologia que pode mudar, ou um ganho concreto de testabilidade. **Não** criar abstração por rito: uma interface com um único implementador que apenas embrulha o framework, sem ponto de variação nem valor de teste, é cerimônia - evitar.
- **Exceções pragmáticas conscientes.** As entidades JPA (`@Entity`) **são** o modelo de domínio e os repositórios Spring Data (`extends JpaRepository`) **são** os ports - vivem no `domain` mesmo carregando anotações de tecnologia. Não se separa um modelo POJO das entidades JPA nem se cria adapter só para embrulhar o Spring Data: o boilerplate de mapeamento não se paga numa aplicação (ao contrário de uma biblioteca de domínio complexo). É decisão explícita - o isolamento do primeiro item vale para dependências **entre classes do projeto**; JPA/Spring dentro do `domain` é a fronteira pragmática aceita.
- **Exceção estreita: repositório JDBC custom lido pela `application`.** A regra acima manda o repositório JDBC custom (classe concreta `@Repository` sobre `NamedParameterJdbcTemplate`, sem interface Spring Data) para `<domínio>/infrastructure/persistence`; a regra de direção proíbe a `application` de conhecer `infrastructure`. Juntas, as duas só se satisfazem criando uma interface de implementador único que apenas embrulha o `JdbcTemplate` - exatamente a cerimônia que o item anterior recusa. **Fica decidido: a `application` pode importar um repositório JDBC custom do próprio projeto**, do mesmo modo que já consome os ports Spring Data que moram no `domain`. É o mesmo conceito - boundary de persistência - implementado direto em vez de atrás de interface, e é o que o código faz em todos os casos existentes.
  A exceção é **só de persistência**, e **não** abre a `application` para `infrastructure` em geral. **Continuam invisíveis** para a `application`, entre outros: controllers `infrastructure/rest` e `infrastructure/web`, clientes REST/HTTP, ProcessRunners, glue de filesystem e nativo (FFM/kernel32), adaptadores de serviço externo, e qualquer detalhe de framework que não seja boundary de persistência. Para esses vale a direção `infrastructure → application → domain` sem atenuação, e a porta continua sendo o caminho.

---

# Responsabilidade única

Cada classe deve ter uma responsabilidade predominante. Quando responsabilidades distintas aparecerem, preferir extrair métodos, componentes ou novas classes. Evitar classes que concentrem persistência, cache, integração, logging e regra ao mesmo tempo.

**Nome reflete a responsabilidade, não a feature:**

- **O nome da classe reflete a responsabilidade real e mais ampla - nunca uma feature específica que ela apenas atende.** Uma classe geral/compartilhada usada por várias telas não leva o prefixo de uma delas. Ex.: o endpoint que entrega detalhe/conteúdo de mídia ao lightbox (usado por timeline, mapa, arquivos, duplicados, quarentena) é `MediaContent*`, **não** `TimelineMedia*` - o prefixo de uma feature confunde com aquela feature. Se um nome de feature deixou de descrever o que a classe faz (ela cresceu para servir outras), **renomear**.
- **Lógica compartilhada/cross-feature não mora dentro de uma classe de uma feature.** Utilidades consumidas por mais de uma feature (ex.: streaming de mídia - range/content-type/nome seguro) vivem numa classe neutra da sua própria responsabilidade (ex.: `MediaContentService`), **não** escondidas num serviço de feature (ex.: `TimelineService`) só porque surgiram ali primeiro. Uma classe de feature nunca acumula utilitários gerais que outras features também usam - isso vira acoplamento cross-feature disfarçado.

---

# Persistência

- **Migration que muda a forma de um dado carrega o dado junto.** Criar coluna é aditivo e não exige nada; mas **renomear, mudar o tipo, dividir, juntar, mover para outra tabela ou remover** uma coluna ou tabela obriga a migration a **transportar os dados existentes** no mesmo arquivo - `UPDATE`/`INSERT ... SELECT` antes do `DROP`, nunca só o DDL. *Motivo:* a aplicação é instalada por pessoas cujo banco já está populado - catálogo de anos, hashes perceptuais que custaram horas, localizações resolvidas. Uma migration que só mexe na estrutura passa limpa num banco vazio de teste e apaga o trabalho de quem usa o produto, sem erro e sem aviso. O banco vazio é o caso raro; o populado é o normal.
  Vale também para a travessia de um backup antigo: é a migration que sabe como o dado de ontem vira o dado de hoje, e sem esse transporte nenhuma restauração através de versões é possível.
- **Nunca `@Lob` em `String`:** colunas `TEXT` mapeadas com `@Lob` são lidas como Large Object e quebram fora de transação (erro 500 em auto-commit). Deixar `String` sem `@Lob`.
- **Acesso a dados só pela camada de repositório:** serviços e componentes **não** acessam `JdbcTemplate`/`NamedParameterJdbcTemplate` nem `EntityManager` diretamente. Vale inclusive para operações em massa: a query nativa entra como `@Modifying(nativeQuery = true)` num repositório Spring Data, ou como método de um repositório custom `@Repository` sobre `NamedParameterJdbcTemplate` quando o padrão set-based/streaming justifica evitar a sessão JPA. O componente fica só com a orquestração (parse, progresso, transação).
- **Repositório mora na camada certa do seu domínio:** as **interfaces Spring Data** (`extends JpaRepository`/`Repository`) são **ports** e residem em `<domínio>/domain/repository` (com `domain/repository/projection` para as projections que retornam). Os **repositórios JDBC custom** (`@Repository` sobre classe concreta, sem interface Spring Data) são **adapters** e residem em `<domínio>/infrastructure/persistence`. **Não existe pacote central de repositórios.** Um repositório **cross-feature** (usado por mais de um domínio) mora no domínio **dono da entidade** que ele gerencia - os ports sobre entidades do kernel ficam em `shared/domain/repository`. O scan cobre a aplicação inteira (`@EnableJpaRepositories(basePackageClasses = NimbusFileManagerApplication.class)`), então não é preciso registrar cada subpacote.
- **Casamento de prefixo de caminho com `LIKE` (Windows/PostgreSQL/HQL):** ao filtrar "descendentes de uma pasta" por `LIKE`, no PostgreSQL o `\` é o **escape padrão do `LIKE`** e nomes de arquivo contêm `_`/`%` (curingas) - um padrão ingênuo `like concat(:pasta, :sep, '%')` **falha para caminhos Windows** (só casa por acidente na raiz de unidade, `D:\`). Construir o padrão com `PathUtils.descendantLikePattern(pasta, separador)` (garante separador final, escapa `\ % _`) e usar `like :pattern escape '\'` - no **HQL** o backslash de um parâmetro bindado é tratado como **literal**, então o `escape '\'` explícito é obrigatório (ao contrário do SQL nativo). **Validar via Hibernate** (teste de integração Testcontainers inserindo caminhos com backslash como dados - roda no CI Linux, pois são só strings); nunca confiar só em probe JDBC cru, que usa o `LIKE` nativo e mascara o comportamento do HQL, nem em testes que usam só `/` (não cobrem Windows).

---

# Clone limpo executa

Todo o projeto pressupõe que quem chegou **acabou de clonar**, numa máquina onde nada foi preparado à mão: sem ffmpeg, sem PostgreSQL, sem pasta de ferramentas, sem workspace, sem variável de ambiente. Nesse estado, **a suíte roda e a aplicação sobe** - baixando na própria execução o que faltar. É a mesma promessa do instalador: copiar e abrir.

O que isso obriga:

- **Nada de pré-requisito manual.** Se um recurso precisa de um binário externo, quem o busca é a aplicação (como já fazem o ffmpeg e o PostgreSQL embarcado), não um passo de README que alguém tem que lembrar de executar.
- **Toda pasta é criada sob demanda**, no primeiro uso. Nenhum caminho de execução pressupõe diretório preexistente.
- **Teste que depende de binário externo se auto-pula** (`@EnabledIf`) em vez de falhar. Falhar por ausência de dependência externa transforma "clonei agora" em build vermelho, e ensina a ignorar vermelho. O CI instala o que precisa e, lá, esses testes rodam de verdade.
- **Nenhum caminho depende de artefato que só existe na máquina de quem desenvolveu.** Se um teste passa localmente porque havia uma pasta baixada meses atrás, ele não está testando o que parece - foi assim que a busca de binários ficou quebrada no empacotado sem ninguém notar.
- **Escrita vai para o workspace**, nunca para dentro da instalação: um programa instalado pode estar numa pasta somente-leitura, e artefato baixado é dado do usuário, não parte do programa.

*Motivo:* o produto está sendo distribuído. "Funciona aqui" é uma afirmação sobre a máquina de uma pessoa; "funciona num clone limpo" é uma afirmação sobre o produto - e é a única que vale para quem instala.

---

# Manipulação de arquivos

- **Somente arquivos físicos:** nunca seguir symlink, junction ou atalho `.lnk`. Usar `PhysicalFilePolicy.isProcessable`; nunca `FileVisitOption.FOLLOW_LINKS`.
- **Move seguro centralizado:** todo movimento de arquivo **do usuário** passa por `SecureFileMove` (baseline SHA-256 + verificação byte-a-byte + rollback) - vale para organização, dedup e undos. Nunca `Files.move` direto num arquivo do usuário.
- **Exceção legítima:** artefatos internos/regeneráveis que **não** são mídia do usuário podem usar `Files.move` direto - por exemplo, mover o arquivo temporário de um download de dataset ao destino, ou um thumbnail gerado para o cache. A garantia forte (hash + rollback) existe para dados insubstituíveis do usuário, não para artefatos que o sistema regenera.