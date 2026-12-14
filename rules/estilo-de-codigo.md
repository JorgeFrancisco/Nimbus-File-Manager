> Parte das regras do projeto. O índice, a hierarquia dos documentos e o que vale em qualquer tarefa estão no
> [`AGENTS.md`](../AGENTS.md).

# Estilo de código

## Escopo

As regras valem igualmente para **produção** (`src/main/java`) e **testes** (`src/test/java`). Formatação, espaçamento vertical, imports e nomes aplicam-se às classes de teste sem exceção.

## Regras mecânicas (`editor/.editorconfig`)

Os artefatos de configuração do editor vivem na pasta `editor/` (fora da raiz, como referência versionada - por morar num subdiretório, o `.editorconfig` **não é aplicado automaticamente** a `src/`: ele documenta a regra, e quem a torna obrigatória é este documento): `editor/.editorconfig` (regras mecânicas, fonte canônica) e `editor/eclipsejava.importorder` (ordem de *Organize Imports*). Resumo do `editor/.editorconfig`:

- Codificação UTF-8; fim de linha CRLF; **sem newline final** (`insert_final_newline = false`); espaços à direita removidos (exceto em `.md`).
- Indentação: **tab** em `java`, `xml`, `html`, `css`, `js`; **espaço** em `sql` (4), `json`/`yml`/`yaml` (2) e `md` (2).
- Largura máxima de 120 colunas apenas em Java.

**Sem newline final - o último byte do arquivo é a `}`, não `\n`.** A regra é `insert_final_newline = false`, e vale para o **caractere** de fim de linha, não só para linhas em branco visíveis: um arquivo terminado em `}\n` **viola** a regra tanto quanto um terminado em `}\n\n`. Em `git diff` a conformidade aparece como `\ No newline at end of file` na última linha. Linhas em branco **entre** blocos, essas sim, são parte do estilo (ver Espaçamento vertical).

**Text blocks Java (`"""`):** as regras de espaços à direita e indentação **não se aplicam ao interior** de um text block. O conteúdo entre `"""` é significativo e regido pelas regras do próprio Java (whitespace incidental / `\s`), não pelo editor. Trim ou reindentação automática deve **preservar o interior - nunca reescrevê-lo**. São muito usados nas queries dos repositórios (`@Query("""…""")`), então um trim ingênuo linha a linha corromperia o SQL.

**Cuidado ao detectar text block por varredura:** um delimitador **fecha e reabre na mesma linha** - `""", countQuery = """` (usado em `MediaFingerprintRepository` e `MapRepository`). Uma varredura que trate "qualquer `"""` na linha" como fim do bloco **inverte a paridade** dali em diante, passando a tratar interior de query como código (e código como interior). O estado correto **alterna a cada ocorrência** de `"""`, não uma vez por linha. Reindentar uma linha de query por engano insere **tab literal** na string e dispara `java:S2479`.

## Formatter (Eclipse, Ctrl+Shift+F)

A formatação mecânica do Java é responsabilidade **exclusiva** do formatter do Eclipse (Ctrl+Shift+F), configurado no próprio projeto em `.settings/org.eclipse.jdt.core.prefs` (chaves `org.eclipse.jdt.core.formatter.*`, versionadas junto com o código) e consistente com o `editor/.editorconfig`. Especificidades úteis ao escrever:

- **Código em 120 colunas**, contadas **da coluna 0** com **tab = 4**.
- **Comentários em 80 colunas**, contadas **a partir da coluna em que o comentário começa** - o `/` de `//`, `/*` ou `/**` - e **não** da coluna 0 (é o `count_line_length_from_starting_position` do Eclipse). Ver *Limite de 80 dos comentários* abaixo: as duas larguras usam origens diferentes, e confundi-las é a causa mais comum de varredura errada.
- Continuação: linhas quebradas indentam **2 níveis** (tabs).
- Chaves K&R: `{` no fim da linha; `} else {` e `} catch` na mesma linha do `}`.
- No máximo **1** linha em branco consecutiva; **1** antes de cada método; **nenhuma** entre campos consecutivos; imports em grupos separados por 1 linha em branco.
- O formatter não insere linha ao final do arquivo (casa com o `editor/.editorconfig`).
- **Uma anotação por linha** (`alignment_for_annotations_on_type=49`: uma por linha, forçado). Quem decide isso é a
  chave de *alinhamento*, não o `insert_new_line_after_annotation_on_type` - esta diz o que vem depois de uma
  anotação, aquela diz quantas cabem na linha. Com o default `0` (não quebrar), o Eclipse rejuntava `@Slf4j` e
  `@Service` a cada Ctrl+Shift+F mesmo com o `insert_new_line_*` em `insert`, e mexer em `join_wrapped_lines` não
  resolve (foi testado e não teve efeito).
- **Argumentos de anotação são quebrados** (`alignment_for_arguments_in_annotation`). Sem essa chave o Eclipse usa seu default - *não quebrar* - e um `@Operation(summary = …, description = …)` do OpenAPI vira uma linha de 200+ colunas a cada Ctrl+Shift+F, desfazendo qualquer quebra feita à mão.

> **Onde o formatter é configurado:** no *project scope*, em `.settings/org.eclipse.jdt.core.prefs` - as chaves `org.eclipse.jdt.core.formatter.*` que o Eclipse aplica por cima do profile do workspace, com o conjunto **completo** gravado (via *Properties → Java Code Style → Formatter → Enable project specific settings*), para que nenhuma chave dependa da máquina de quem abre o projeto. Esses arquivos são **versionados por exceção explícita** no `.gitignore` (`.settings/*` ignorado, com `!` para `org.eclipse.jdt.core.prefs`, `org.eclipse.jdt.ui.prefs` - o `formatter_settings_version` - e `org.eclipse.core.resources.prefs`, que fixa o UTF-8 da regra de codificação); o resto de `.settings/` continua fora, por ser gerado pelo m2e. **Chave ausente cai para o profile do workspace** - foi assim que anotações longas passaram a violar as 120 colunas.
>
> **Cuidado ao regravar pelo diálogo:** o Eclipse regrava o arquivo inteiro a partir do "Unmanaged profile" e, nesse caminho, devolve `comment.count_line_length_from_starting_position` para o default `false` - o que mudaria o limite dos comentários de 80-a-partir-do-comentário para 80 absolutas e reflowaria todo Javadoc indentado do projeto. Depois de mexer no diálogo, **conferir que ela voltou a `true`** (é o regime em que o código está: comentários com 1 tab chegam a 84 colunas absolutas, com 2 tabs a 88).
>
> Não há plugin de formatação no `pom.xml` (nem `formatter-maven-plugin` nem `spotless`): **nada no build reprova formatação**, o que torna a verificação manual (ver *Verificação mecânica*) obrigatória.

### Limite de 80 dos comentários

O limite de 80 dos comentários é medido **a partir da coluna inicial do próprio comentário**, com **tab = 4**. Um Javadoc indentado por 1 tab pode, portanto, chegar a **84 colunas absolutas** sem violar nada - medir a partir da coluna 0 produz centenas de falsos positivos e foi a causa das varreduras anteriores errarem.

Em orçamento de caracteres, o limite equivale a:

| Forma | Prefixo | Máximo do texto |
| --- | --- | --- |
| Corpo de Javadoc/bloco (` * texto`) | `* ` | **77** caracteres |
| Comentário de linha (`// texto`) | `// ` | **77** caracteres |
| Javadoc de uma linha (`/** texto */`) | `/** ` + ` */` | **73** caracteres |

Regras de reflow, todas observáveis no código já formatado:

- O parágrafo é **refluído por inteiro, de forma gulosa** (cada linha recebe o máximo de palavras que couber) - não basta quebrar a linha que estourou: a quebra **propaga** até o fim do parágrafo.
- São **fronteiras de parágrafo** (nunca se juntam ao texto vizinho): a linha `*` em branco, `<p>`, `<ul>`/`</ul>`/`<ol>`/`</ol>`/`<li>`, e cada tag de bloco (`@param`, `@return`, `@throws`, `@see`, …).
- Tags inline `{@link …}`, `{@code …}` e `{@literal …}` são **unidades atômicas**: cabem inteiras na linha ou descem inteiras para a próxima.
- O interior de `<pre>` e `{@snippet}` é **verbatim** - nunca refluir.
- Um Javadoc de uma linha que estoure vira bloco de várias linhas; o caminho inverso **não** existe (o formatter não recolhe um bloco em one-liner).

### Limite de 120 do código

Medido em **colunas absolutas a partir da coluna 0**, com **tab = 4**. Quebra com indentação de continuação de **2 tabs**, preenchendo cada linha ao máximo.

São **exceções legítimas** (o formatter não as quebra; deixar como estão):

- O **interior de text blocks** (`"""…"""`) - já é território exclusivo do Java, ver acima.
- Linhas de `import` / `import static`.
- Uma linha cuja largura vem de **um único token indivisível** - literal `String` longo, anotação com `description`/`example` extenso - em que nenhuma quebra possível traria a linha para dentro de 120.

Fora dessas três, uma linha acima de 120 é violação e deve ser quebrada.

## Verificação mecânica

Regra mecânica não se verifica "de olho" - as varreduras anteriores falharam justamente aí. Antes de encerrar qualquer tarefa, **medir**, em **todo o projeto** e não só nos arquivos tocados, e chegar a zero em cada item:

1. **Newline final** - nenhum arquivo termina em `\n` (último byte é o do conteúdo). **Ficam de fora os arquivos não autorais**: `mvnw`, `mvnw.cmd`, `.mvn/wrapper/maven-wrapper.properties` (gerados pelo Maven Wrapper) e `LICENSE` (texto legal verbatim) - o estilo do projeto não reescreve arquivo de terceiro.
2. **Comentários** - nenhum comentário acima de 80 colunas **medidas do início do comentário**, exceto o interior de `<pre>`/`{@snippet}` (verbatim por definição).
3. **Código Java** - nenhuma linha acima de 120 colunas absolutas fora das três exceções acima.
4. **Espaços à direita** - zero, exceto em `.md` e no interior de text blocks.
5. **Fim de linha** - CRLF.

Os itens 1, 4 e 5 valem para **todo tipo de arquivo** (`.java`, `.html`, `.css`, `.js`, `.sql`, `.xml`, `.json`, `.yml`), pela seção `[*]` do `editor/.editorconfig`; os itens 2 e 3 são só de Java.

## Espaçamento vertical

Não é expressável no `editor/.editorconfig` nem imposto de forma confiável por formatter/linter - é convenção do projeto, verificada em revisão:

- Uma linha em branco **entre grupos de passos lógicos** dentro de um método. Statements fortemente relacionados (um mesmo passo) ficam **juntos**; a linha em branco separa um grupo do próximo.
- Uma linha em branco **antes do `return`** quando há um passo anterior distinto; **não** quando o `return` conclui o mesmo grupo lógico.
- **Ficam juntos** (sem linha em branco entre membros) apenas statements da **mesma família/tipo**: grupo de `when(...).thenReturn/thenAnswer`, grupo de `verify(...)`, grupo de `assertThat(...)`/`Assertions.*`, **declarações de variáveis do mesmo tipo** (ex.: dois `byte[]`, dois `PhotoPerceptualFingerprint`), ou **repetições da mesma operação** (ex.: dois `service.compute(file)`). **Entre grupos, uma linha em branco** - cada família/tipo/passo lógico distinto separa, **inclusive dentro do arrange** (criar o arquivo, montar o input e construir o serviço são passos separados, pois têm tipos/propósitos diferentes). Famílias diferentes de verificação também se separam entre si - ex.: um grupo de `assertThat(...)` e um grupo de `verify(...)` levam linha em branco entre eles.
- As regras acima valem para **blocos normais** (corpo de método, `if`/`for`/`while`/`try`). **Pular** o interior de **lambdas**, **switch expressions** (`case X ->`) e **expressões multi-linha**: ali o statement faz parte de uma construção coesa.
- Uma linha em branco **após a `{` que abre a classe**, antes do primeiro membro; **não** há linha em branco após a `{` que abre um método. Records e enums seguem a mesma regra quando têm corpo (inclusive enums que só listam constantes).
- **Sem** linha em branco antes da `}` que fecha um método ou a classe.
- Uma linha em branco **entre membros** (métodos, construtores, grupos de campos).
- **Nunca** duas linhas em branco consecutivas.
- Imports em grupos separados por uma linha em branco (estáticos primeiro), mantendo a ordenação gerada pelo Eclipse.

## Convenções

- Identificadores, comentários e Javadoc em **inglês**. Em documentação, o idioma segue o leitor a quem o documento se dirige: **pt-BR** nos ADRs e nos documentos de `docs/`, que registram decisão e discussão internas; **inglês** no README, que é a porta de entrada de um produto distribuído. Este documento é pt-BR e normativo, com tradução em `AGENTS.en.md` (ver *Hierarquia dos documentos* no `AGENTS.md`). Um documento novo escolhe um idioma e não mistura.
- **Injeção de dependência por construtor** (`@Autowired` no construtor), campos `private final`.
- **No máximo 7 parâmetros por método ou construtor** (regra Sonar S107). Ao ultrapassar esse limite, agrupar parâmetros de dados coesos em um *Parameter Object* (`record`/DTO) ou reavaliar a responsabilidade da classe/método. Para construtores de injeção de dependências, priorizar a divisão de responsabilidades da classe em vez de encapsular dependências em um objeto.
  **O limite nunca decide onde o código mora.** Primeiro se decide onde a lógica pertence; se colocá-la ali estoura o limite, **reestrutura-se a assinatura**, e não o lugar da lógica. Dados coesos viram *Parameter Object*. Num construtor de injeção, extrai-se um **colaborador com responsabilidade própria**, que leva consigo as dependências dela: por exemplo, `ExecutionHandlers` saiu do `ExecutionDispatcher` porque achar o handler de um tipo e dar a partida nele é um assunto só. **Proibido:** mover a lógica para outra classe, outra chamada ou outro ponto do fluxo só porque lá ainda cabe um parâmetro, e criar um "saco de dependências" sem responsabilidade apenas para baixar a contagem. Os dois cumprem o número e quebram o design: o primeiro esconde o comportamento onde ninguém o procura, e costuma rodá-lo na hora errada; o segundo só muda o problema de lugar.
- **Sem tipos aninhados.** `class`, `record`, `enum` e `interface` (funcionais ou não) são declarados em **arquivo próprio (top-level)**, nunca aninhados dentro de outra classe. Um *Parameter Object* extraído para resolver o item acima também nasce em arquivo próprio.
- **Menor visibilidade possível.** Todo tipo, método, campo e construtor tem a **menor visibilidade que atende ao uso real**: usado só na própria classe → `private`; só no próprio pacote → package-private (sem modificador); `protected` só quando há herança real; `public` **apenas** quando há uso legítimo cross-package (ou exigência de framework/override - handlers `@GetMapping`/`@Bean`/`@Override`, acessores de `record`/`@Entity`, binding de `@ConfigurationProperties`, `@Test`). **Nunca ampliar visibilidade para acomodar um teste ou uma dependência mal-colocada** - co-localizar o teste no pacote do alvo (usando acesso package-private) ou corrigir a camada, em vez de tornar `public`. **Não alterar o modificador de acesso sem necessidade real:** ao mover/refatorar/renomear, **preservar a visibilidade original**; só mudar quando o uso legítimo de fato mudou, e nesse caso na direção de **restringir**, não ampliar. Um `public` que só é referenciado dentro do próprio pacote é débito a corrigir. **Exceção: constantes de dados** - ver regra abaixo.
- **Constantes de dados numa classe `<Domínio>Constants`.** Constantes de dados (`static final` de `String`/numérico/`boolean` - chaves de preferência/setting, identificadores de página, limites, mensagens, nomes bem-conhecidos) **não** ficam inline na classe de comportamento (service, controller, componente, advice, helper). Cada domínio tem uma classe `<Domínio>Constants` (geral) num package `<domínio>/application/constants` (ex.: `organization/application/constants/OrganizationConstants`), simétrico ao `<domínio>/application/dto`, com **todas as constantes de contrato `public`**, referenciadas por `import static`. Um domínio **pode ter mais de um holder** nesse mesmo package `constants` quando as constantes formam um grupo coeso e auto-descritivo - ex.: `ExecutionMessages` (chaves de mensagem), `WorkspaceFolders` (nomes de pasta), `FingerprintAlgorithm` (ids de algoritmo), `UsnReason` (reason codes) - em vez de um grab-bag no `<Domínio>Constants`. **Todo holder de constantes mora em `<domínio>/application/constants`.** Exceção: constantes de **protocolo nativo** ligadas a glue de infraestrutura (ex.: `WindowsUsnConstants`/`WindowsRdcwConstants`, na FFM/kernel32) ficam co-localizadas com o código nativo em `infrastructure/**/windows`, não sobem para `application/constants`. Isso dá um lar único e previsível às constantes, evita que uma constante seja "tornada `public` por necessidade" dentro de um controller/service (o que gerava acoplamento cross-feature), e mantém as classes de comportamento focadas em comportamento. Um consumidor de outro domínio referencia `SettingsConstants.WATCH_FOLDER`, não a classe de comportamento dona. **Não são constantes de domínio** (e ficam onde estão): `LOGGER`/`serialVersionUID`; valores de binding de `@ConfigurationProperties`; constantes de `enum`/`record`/`@Entity`; nomes de bean/`@Qualifier` de `@Configuration` (contrato do framework, no dono natural); e **constante `private` que nenhuma outra classe lê** - parâmetro de algoritmo declarado junto da fórmula que o usa (`C1`/`C2` do SSIM, raio da Terra, lado da amostra), tamanho de buffer/lote, timeout, tolerância, nome da própria view ou redirect do handler, e atraso/período de um `@Scheduled` do próprio bean. O teste é a **visibilidade**: se é `private` e ninguém fora da classe (nem o teste) a referencia, ela não é contrato, não pode gerar acoplamento cross-feature - que é o problema que esta regra existe para evitar - e mover para um holder só afastaria o valor do único trecho que o explica. **Constante `package-private` ou `public` lida por outra classe de produção continua violação**: ela é contrato e o lugar dela é o holder. `package-private` lida apenas pelo **teste co-localizado** segue sendo o padrão aceito (é o que a regra de visibilidade manda fazer em vez de ampliar para `public`); e se ninguém lê de fora, o certo é `private`. Constantes transversais (usadas por infra do `shared`) vão para `shared/application/constants/SharedConstants`.
- **Imports sempre organizados** antes de concluir a tarefa. Remover todos os imports não utilizados, adicionar os necessários e organizar os imports para produzir exatamente o mesmo resultado que o Eclipse (*Organize Imports* / Ctrl+Shift+O) geraria, respeitando a configuração do projeto em `editor/eclipsejava.importorder` (grupos `java`, `javax`, `org`, `com`, e por fim os demais - `br.com.*`, `jakarta.*`, `lombok.*`… - num único grupo alfabético; estáticos primeiro; grupos separados por uma linha em branco). Nunca deixar imports não usados nem utilizar ordenação diferente da gerada pelo Eclipse.
- **Sem nomes totalmente qualificados inline:** referenciar tipos e membros estáticos pelo nome simples com `import` (ex.: `AtomicBoolean`, não `java.util.concurrent.atomic.AtomicBoolean`; `doThrow(...)` com `import static`, não `org.mockito.Mockito.doThrow(...)`).
- **Nomes de teste** em camelCase descrevendo o comportamento verificado (ex.: `raisesWhenAKeyIsAbsentFromTheBaseBundle`).
- **Variável não nomeada (`_`) para binding não usado.** Todo parâmetro de lambda que **não é referenciado** no corpo usa o nome não nomeado `_`, nunca um nome real que se ignora (`e`, `x`, `ignored`) nem um `_` prefixado (`_x`). A mesma regra vale para os demais bindings não usados: variável de `catch`, componentes de pattern (`instanceof`/`switch`) e variável de `for`. Ex.: `(_, _) -> {}`, `.map(_ -> Optional.empty())`, `catch (IOException _)`. O projeto usa Java 25, que suporta `_` plenamente, então o parâmetro fica autoexplicativo (sinaliza "de propósito não usado") e não gera warning de variável não utilizada. Quando **mais de um** binding não usado coexiste no mesmo escopo, todos são `_` (a linguagem permite repetir `_`).
- **Javadoc** apenas para explicar o *porquê* de decisões não óbvias, nunca para repetir o óbvio.

---

# Alteração automatizada de código

**Regex é ferramenta de busca, não de refatoração semântica.** `grep`, regex e substituição textual são o caminho certo para **localizar** candidatos, auditar ocorrências e aplicar transformações **puramente lexicais** - aquelas cuja correção não depende de nada que o compilador precise resolver.

Uma reescrita de Java **não** se faz por regex quando a correção depender de informação semântica ou estrutural: tipo do receptor ou da expressão, posição e significado dos argumentos, resolução de overload, expressão ou bloco multi-linha, construtor ou builder, encadeamento de stubbing (`when`/`thenReturn`/`thenAnswer`), distinção temporal (`Instant` × `LocalDateTime`), accessor de mesmo nome existente em tipos diferentes, distinção entre entidade, DTO, projection, `Path` e result object - ou qualquer caso em que seja preciso conhecer tipos, AST, estrutura sintática ou a resolução do compilador para saber se a alteração está certa. O interior de um text block é o mesmo problema visto de outro ângulo (ver *Regras mecânicas*).

Nesses casos, uma destas três:

1. **edição explícita** de cada call site afetado;
2. **transformação dirigida pelo compilador** - símbolo, localização e tipo do receptor, ou informação equivalente;
3. **ferramenta estrutural/AST-aware** que preserve a semântica Java.

**Uma automação que já produziu uma edição incorreta não é ampliada, relaxada nem repetida com um padrão mais permissivo.** A estratégia se encerra ali, e o que falta passa a ser feito por edição explícita ou transformação estrutural - um padrão mais permissivo erra mais longe, não menos.

Vale igualmente para produção e para testes.

## Validação obrigatória de script que altera Java

Todo script que modifica fonte Java é seguido, **imediatamente**, por:

1. inspeção do diff que ele produziu;
2. a menor prova adequada - `javac`, `test-compile` ou o teste focado;
3. conferência de que não surgiram parse errors, caracteres de controle, alterações fora dos call sites pretendidos, nem mudanças em receptores ou tipos não relacionados.

**Queda abrupta na contagem de erros não é progresso enquanto não se prova que é.** Antes de lê-la como avanço, conferir quantos arquivos ainda foram analisados, se há parse error, qual é o **primeiro** erro do compilador, se a compilação não abortou cedo e se classpath e `target/` continuam válidos. Um número menor de erros, sozinho, não diz que a alteração ficou certa - diz apenas que o compilador parou de contar.

---

# Warnings de compilação e análise estática

Antes de concluir qualquer tarefa, validar os arquivos criados ou modificados quanto a warnings de compilação e análise estática.

- Não introduzir novos warnings.
- Corrigir warnings surgidos como efeito colateral da própria tarefa, mesmo quando não forem reportados por todas as ferramentas de análise.
- Não ocultar warnings com `@SuppressWarnings`, exclusões de análise ou alteração das configurações das ferramentas, salvo quando houver justificativa técnica documentada.
- Fechar corretamente recursos que implementem `AutoCloseable`, preferencialmente com `try-with-resources`.
- Declarar `serialVersionUID` em exceções e demais classes serializáveis quando aplicável.
- Usar a variável não nomeada `_` para todo parâmetro de lambda, variável de `catch`, componente de pattern ou variável de `for` não utilizado (ver *Variável não nomeada* em Estilo de código → Convenções); além de deixar a intenção explícita, elimina o warning de variável/parâmetro não usado.