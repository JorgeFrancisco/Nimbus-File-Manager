> Parte das regras do projeto. O índice, a hierarquia dos documentos e o que vale em qualquer tarefa estão no
> [`AGENTS.md`](../AGENTS.md).

# Testes

- **Regra base:** toda funcionalidade nova ou alteração vem acompanhada de teste (unitário; e de integração quando envolver banco, HTTP ou processo externo). Nenhuma mudança pode baixar a cobertura.
- Toda lógica condicional nova testa os caminhos **positivo, negativo e limite**.
- Os testes validam **comportamento observável**. Nunca escrever teste apenas para aumentar percentual de cobertura.
- **Caminho de teste que passa por normalização é absoluto e real (`@TempDir`).** Quando o código sob teste chama `toAbsolutePath()`/`normalize()` (ou compara `Path` com o que o serviço devolve), o teste **não** pode montar o caminho com literal de unidade Windows (`Path.of("D:", "library")`, `"D:\\trash"`): no **CI Linux** isso é um caminho *relativo* de um único segmento, que a normalização prefixa com o diretório de trabalho do runner - o teste passa no Windows e quebra no CI. Usar `@TempDir` (parâmetro do método ou do `@BeforeEach`) e derivar tudo dele com `resolve`: sendo absoluto de verdade, a normalização é identidade e a asserção vale nos dois SOs. Literal com letra de unidade só é aceitável quando o caminho **não** passa por normalização - quando ele é apenas repassado (`String`/`Path` opaco) ou casado por `eq(...)` contra o mesmo objeto.

## Exclusões legítimas de cobertura

Classes fora da medição (configuradas no `pom.xml` e espelhadas nas exclusões do Sonar), por não serem unit-testáveis de forma significativa - são cobertas por testes de integração ou verificação manual:

- `NimbusFileManagerApplication` (bootstrap) e `**/infrastructure/config/**` (fiação Spring).
- `**/domain/model/**`, `**/dto/**` e `**/application/constants/**` (dados sem lógica - entidades, DTOs e holders de constantes do domínio).
- `**/repository/**` e `**/*Repository` (contratos de acesso a dados).
- `**/*ProcessRunner` (glue de processo externo: ffmpeg/exiftool/mediainfo).
- `**/GeoBoundariesSource` (adaptador HTTP de download da base geográfica) e `**/windows/**` (glue nativo FFM/kernel32, só-Windows).
- `**/infrastructure/desktop/**` (glue AWT de bandeja: `SystemTray`/`TrayIcon`/`PopupMenu` e o repasse ao `explorer.exe` - não há bandeja no CI headless, onde toda chamada é no-op, e o que ele faz num desktop só se vê num desktop).

Lógica de verdade **nunca** mora nessas classes excluídas - fica no serviço que as usa, que é testado. As metas numéricas de cobertura e o estado atual vivem no README.

**Fora da métrica não é fora da prova.** Os repositórios saem do JaCoCo porque a régua percentual não diz nada sobre eles, e não porque o que declaram valha menos - o que declaram é contrato, e a seção seguinte é como ele se prova.

## Cobertura de queries de repositório

Toda query que a aplicação define num repositório tem prova executável de integração contra o banco real suportado - hoje, PostgreSQL.

O objetivo **não** é um método de teste por método de repositório. É que **todo contrato de acesso a dados que a aplicação declara seja de fato executado e provado contra o PostgreSQL**. Uma classe de integração, um teste parametrizado ou uma matriz podem cobrir vários métodos, desde que se veja com clareza quais contratos ficam cobertos.

O que conta como prova é o caminho inteiro: repositório real → Spring Data/Hibernate → query real → PostgreSQL → resultado ou efeito real → asserção sobre o contrato.

**Não** contam, sozinhos: um teste de serviço com o repositório mockado; `mvn compile`; `mvn test-compile`; o `ApplicationContext` ter subido; reflection conferindo assinatura; e uma query que devolveu lista vazia quando o que se queria provar era a projeção. Todos podem existir e seguir úteis - nenhum substitui a cobertura do repositório.

- **O que a regra alcança:** `@Query` JPQL, query nativa, constructor projection, projection de interface/record/DTO, `@Modifying`, derived query usada pela aplicação, método de repositório JDBC custom, e qualquer query cuja semântica o produto defina - lifecycle, `content_revision`, path/location, identidade de filesystem, posse, corte temporal, e paginação/ordenação quando forem parte do contrato.
- **A prova executa o método real do repositório.** Mockar o repositório, compilar produção ou testes, ou subir o contexto não satisfaz esta regra.
- **Mock de repositório continua correto** em teste unitário de quem o consome - e nunca conta como cobertura de query. As duas camadas respondem a perguntas diferentes: o unitário, o comportamento do consumidor; o de integração, o contrato de persistência.
- **Projection prova com linha.** A cobertura de uma query de projeção devolve ao menos uma linha, para que o Hibernate de fato materialize o record/DTO. Fixture que faz a query voltar vazia não prova compatibilidade de projeção - foi exatamente assim que seis construtores incompatíveis passaram despercebidos.
- **Parâmetro se exercita com valor que decide.** Onde inclusividade, exclusividade, ordenação, paginação, lifecycle, revisão, tempo, caminho ou identidade mudam o resultado, a fronteira é coberta.
- **`@Modifying` prova o estado.** Quando o contrato é a mudança, o teste afirma o que ficou persistido, não só o número de linhas devolvido.
- **Contagem e seleção da mesma população concordam.** Onde há um `count…` e um `find…` sobre o mesmo conjunto, a prova afirma que os dois respondem o mesmo - uma tela não pode contar uma população e trabalhar sobre outra.
- **Derived query não é isenta** por ser o Spring quem a implementa: se a aplicação depende do path da propriedade, do tipo do parâmetro, da ordenação ou do filtro de lifecycle, o método real se executa.
- **A prova é do contrato**, não do funcionamento do Hibernate ou do Spring Data: teste que só reproduz o framework, sem semântica do Nimbus, não se escreve.
- **Mudou o modelo, revisa-se a query e a prova no mesmo trabalho.** Vale para método novo e para alteração de query, assinatura, projeção, **tipo de campo da entidade**, tipo de parâmetro, tipo de retorno ou mapeamento relevante. É a regra que faltava quando `LocalDateTime` virou `Instant` e a projeção antiga continuou compilando: os testes dos consumidores seguiram verdes, e a incompatibilidade só apareceu muito depois, no bootstrap. O mesmo vale para `String path` → `CatalogFileLocation`, `fileKey` → identidade de location, `publicId` → identidade específica, e conteúdo → `contentRevision`.

## Piso de cobertura (catraca)

A cobertura **nunca regride**: o bloco de qualidade do README registra o **piso vigente** das cinco métricas JaCoCo (instrução, branch, linha, método, classe), e nenhuma tarefa pode encerrar abaixo dele. Os números moram no README - este documento fixa só a política, porque o piso muda a cada avanço e métrica não pertence a um documento permanente.

Como operar a catraca:

- **Antes de encerrar**, rodar a suíte completa e comparar as cinco métricas com o piso do README. Ficou abaixo de qualquer uma → a tarefa **não está pronta**; cobrir o que se perdeu antes de entregar.
- **Subiu?** Atualizar o piso no README para os valores novos, no mesmo commit. É isso que faz a catraca andar - piso desatualizado permite regredir de graça.
- **O piso é chão, não meta.** O README também registra a **meta** perseguida; alcançá-la promove a meta a piso e uma nova meta é definida.

### A medição varia entre execuções

Duas execuções seguidas da mesma suíte, sem uma linha alterada, dão números diferentes - observado em até **0,16 ponto** no branch e ~0,03 nas demais. A causa é do próprio projeto: `src/test/resources/junit-platform.properties` roda classes de teste concorrentemente, e quais ramos de código compartilhado são exercitados muda de execução para execução - cache que ora popula ora acerta, caminho de contenção, timeout que ora dispara.

**Teste que se auto-pula é outra coisa, e não entra nessa conta.** Um teste que pula por falta do ffmpeg ou das ferramentas do PostgreSQL não faz a medição variar: faz a medição deixar de valer, e o que fazer está na seção seguinte.

Como operar diante disso:

- Uma métrica **poucos centésimos** abaixo do piso não é, por si só, regressão. Antes de escrever teste atrás do número, **verificar se o código novo tem parte descoberta** (relatório do JaCoCo por classe/método). Se não tiver, é ruído: **remedir** em vez de inventar teste.
- Uma queda que **se repete** entre execuções, ou que aponta para classe/método novo sem cobertura, é regressão de verdade e vale a regra acima.
- **Não baixar o piso** por causa de oscilação, e **não arredondar** a casa decimal: a queda pode ser real, e uma régua mais grossa esconderia justamente o que a catraca existe para pegar.
- Medir sempre com `clean` e com a árvore principal completa; comparar números tirados em condições diferentes produz conclusão errada.

### A medição só vale com o ambiente completo

Uma medição do JaCoCo serve de baseline, de comparação com o piso, de prova de regressão ou de número para o README **apenas quando todo teste de integração dependente de ambiente e aplicável à plataforma atual de fato executou**.

Antes de comparar qualquer percentual, **ler a lista de testes pulados e o motivo de cada um**. São duas naturezas, e só uma é aceitável:

- **Pulo esperado por plataforma** - `@EnabledOnOs`, symlink e permissão POSIX no Windows, glue nativo só-Windows no CI Linux. O teste é inaplicável ali e é exercitado de verdade no outro SO suportado. **Não invalida** a medição.
- **Pulo por pré-requisito ausente** - uma ferramenta ou dado que o próprio produto administra e que deveria estar instalado: ferramentas do PostgreSQL (`pg_dump`, `pg_restore`), ffmpeg/ffprobe, dataset de fronteiras, qualquer binário que a aplicação baixa sob demanda. **Invalida** a medição.

Diante de um pulo da segunda natureza:

1. **não comparar** os percentuais com o piso nem com medição anterior;
2. identificar o pré-requisito que falta;
3. restaurar o ambiente;
4. rodar a suíte completa de novo;
5. só então avaliar regressão.

*Motivo:* o percentual é global, então uma classe inteira que se auto-pula tira do numerador tudo o que ela cobria - sem falhar, sem avisar, e com a suíte terminando mais rápido. Cobertura obtida assim não é melhora nem piora: é a medição de outro conjunto de testes. Foi exatamente o que aconteceu ao apagar o workspace para um teste de instalação limpa - as ferramentas do PostgreSQL sumiram junto, `CatalogBackupIntegrationTest` inteiro passou a pular, e a cobertura caiu sem que uma linha de produção tivesse mudado.

A contrapartida também vale: **suíte mais rápida ou cobertura mais alta obtidas pulando teste de integração em silêncio não são ganho**, e um piso gravado a partir de uma medição dessas passa a exigir menos do que exigia.

### Recalcular o piso

Um recurso grande traz caminhos que **nenhum teste honesto alcança** - `catch` de I/O que exige o sistema operacional negar algo, guarda que só dispara por corrida, `continue`/`break` que o compilador só alcança por uma condição impossível. Como o piso é percentual sobre o projeto inteiro, esse código **derruba a métrica sem que nada tenha regredido**. Nesse caso - e **só** nesse - o piso pode ser regravado abaixo do anterior.

Não é atalho, e a ordem importa:

1. **Colher primeiro o que é honesto, em qualquer ponto do projeto.** A métrica é global, então uma lacuna legítima em código antigo paga a conta de um caminho inalcançável no código novo - e a busca não se limita ao que a tarefa tocou. Recalcular antes dessa varredura é afrouxar a régua com trabalho por fazer.
2. **Classificar o que sobrou, linha a linha.** Alvo alcançável por um teste que afirma comportamento observável não é resíduo, é tarefa. Confirmar no relatório do JaCoCo que a linha é de fato inalcançável antes de aceitá-la: uma linha marcada como perdida pode ser um salto que o compilador roteia por outro caminho, e nesse caso o teste "que faltava" não moveria nada.
3. **Registrar a natureza do resíduo no README** - quantas linhas e de que tipo - e não só os números novos. Piso menor sem essa conta é indistinguível de regressão.
4. **Gravar os valores medidos** em build limpo, no mesmo commit.

Métrica que **subiu** sobe o piso junto, sempre: recalcular não é sinônimo de baixar as cinco.

Continua valendo a regra base - **nunca** se escreve teste artificial para mover percentual. Se a única forma de segurar o piso for instanciar construtor privado por reflection ou exercitar getter, o certo é recalcular e declarar o resíduo.

### Código inalcançável e `@CoverageGenerated`

Código que **nenhum teste honesto alcança** pode sair da medição, anotado com `@CoverageGenerated("motivo")` (em `shared/application`). O nome carrega "Generated" porque esse é o único gancho que o JaCoCo oferece - ele filtra membros anotados com anotação cujo nome simples contenha `Generated` e retenção `CLASS`/`RUNTIME`, o mesmo mecanismo do `lombok.Generated`. Nada ali é gerado.

**Cabe em dois casos, e o motivo vai no argumento:** fiação de framework que existe só para o contêiner construir o objeto (construtor `@Autowired` que apenas repassa para outro que o teste chama direto), e caminho de falha de I/O que exige o sistema operacional negar algo - permissão, volume ilegível, handle que morre no meio de uma varredura.

**Não cabe** em delegação de uma linha, em ramo apenas trabalhoso de montar, nem em nada que uma reestruturação tornaria alcançável. Entre anotar e reestruturar, **reestruture**: perseguir cobertura já encontrou `return` inalcançável e guarda redundante neste projeto, e apagar isso valeu mais que esconder. A anotação também **não alcança bloco** - `catch` e `if` só saem da medição se o método inteiro sair, o que esconderia o caminho coberto junto; nesses casos, ou o caminho vira alcançável, ou fica como resíduo declarado.

A catraca **não** autoriza atalho: continua valendo que teste valida comportamento observável e que **nunca se escreve teste só para mover percentual** (ver a regra base acima). Se a única forma de subir uma métrica for teste artificial - instanciar construtor privado por reflection, exercitar getter, afirmar o óbvio - o certo é **deixar a métrica onde está** e registrar o motivo, não inventar teste. Código legitimamente inalcançável (caminho de erro de I/O dependente de SO, guarda anti-instanciação, override exigido por contrato mas nunca chamado) é resíduo aceito, não dívida.