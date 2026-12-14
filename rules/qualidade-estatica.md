> Parte das regras do projeto. O índice, a hierarquia dos documentos e o que vale em qualquer tarefa estão no
> [`AGENTS.md`](../AGENTS.md).

# Qualidade estática (Sonar)

A análise roda contra um **SonarQube local**. `host.url`, `projectKey` e `projectName` já vivem no `pom.xml`, então a linha de comando é só:

```bash
./mvnw clean verify sonar:sonar
```

O **token de análise nunca entra no repositório**: ele mora no `settings.xml` do Maven de quem roda (`~/.m2/settings.xml`), num profile ativado pela **ausência de uma propriedade** (`<name>!skipSonarToken</name>`), e **não** por `<activeByDefault>` - este o Maven desliga assim que qualquer outro profile é ativado por `-P` (ex.: `-Pspotbugs`), o que derrubaria o token e faria a análise falhar por falta de autorização.

- **Toda tarefa termina com zero issues abertas no Sonar** - as novas e as preexistentes, dentro ou fora do escopo da tarefa. Rodar a análise ao final e conferir o total e a contagem **por regra**.
- Cada issue se resolve de um de dois jeitos: **corrigindo o código**, ou - quando é falso positivo ou caso legítimo (abaixo) - **marcando-a como aceita no Sonar com justificativa**. Não há terceira via: uma issue que "já estava lá" não fica aberta, porque débito que ninguém encerra vira o ruído que ensina a ignorar a análise.
- Qualquer **aumento por regra** - inclusive uma issue nova surgida como **efeito colateral** de outra correção - deve ser **investigado e eliminado antes de encerrar**. Não se entrega tarefa que introduz débito, ainda que trivial.
- Falsos positivos e casos legítimos (padrão idiomático, exigência de biblioteca/spec, hotspot seguro por design) são **marcados como aceitos/revisados no Sonar com justificativa**, nunca "resolvidos" com código artificial.
- **Caso aceito recorrente - `java:S3516` em handler MVC que devolve redirect.** Um handler `@PostMapping` de tela devolve **sempre o mesmo `redirect:`**, porque o que muda entre os caminhos é a *flash attribute* (`success`/`error`), não o destino - a página de origem se rerenderiza com a mensagem. O Sonar lê isso como "método sempre retorna o mesmo valor" e a issue é **aceita**, nunca contornada. **Não refatorar para um único `return`** (extraindo as guardas para um método que devolve a chave da mensagem): isso fecha a issue, mas deixa o handler diferente de todos os irmãos do projeto, e consistência vale mais do que zerar uma regra cujo padrão já foi decidido. Já há vários assim aceitos (`SettingsGeodataWebController`, `OrganizationWebController`, `SettingsWebController`). Ao criar um handler novo desse tipo, **aceitar a issue no Sonar** como as anteriores.
- **Caso aceito recorrente - `java:S2479` em `@Query("""…""")`.** A indentação do text block das queries JPQL deixa whitespace significativo na string, e o Sonar reclama do caractere não escapado. É **idiomático e proposital** (a query fica legível no código), então a issue é **aceita no Sonar**, nunca contornada com concatenação ou escapes artificiais. Já há dezenas assim aceitas nos repositórios. Uma S2479 **nova** nesses arquivos, porém, é sinal de que alguém **reindentou uma linha da query** - nesse caso o certo é reverter a reindentação, não aceitar a issue.

---

# Análise de bytecode (SpotBugs + find-sec-bugs)

O Sonar lê o código-fonte; o SpotBugs lê o **bytecode**. Sozinho ele repetiria quase tudo o que o analisador Java do Sonar já cobre - quem justifica a ferramenta é o plugin **find-sec-bugs**, que traz os detectores de segurança que faltavam: *taint analysis* para path traversal, injeção, criptografia fraca e XXE, sobre uma aplicação que recebe caminhos do usuário, executa processos externos e baixa e verifica arquivos.

Roda em profile próprio, fora do build do dia a dia - que é o executado dezenas de vezes por dia:

```bash
./mvnw -Pspotbugs verify
```

- **Toda tarefa termina com `-Pspotbugs verify` verde.** O goal `check` reprova o build no primeiro achado, como a régua do Sonar reprova por issue nova.
- Um achado se resolve **corrigindo o código** ou **excluindo com justificativa** em `spotbugs-exclude.xml`. Não há terceira via: `@SuppressFBWarnings` espalhado pelas classes tira a decisão do único arquivo onde ela é revisada em conjunto.
- **Exclusão global apenas quando o que o detector reporta é regra deste projeto**, não defeito. Exclusão de caso analisado fica **presa à classe** e nunca é promovida a global.
- Cada `<Match>` carrega **o porquê**, conferido contra o código. Entrada sem justificativa é débito disfarçado de configuração - é assim que uma ferramenta passa a ser ignorada.

## Casos aceitos recorrentes

Os padrões abaixo já estão excluídos, com o motivo registrado no próprio `spotbugs-exclude.xml`. Um achado **novo** de um desses tipos, em situação diferente da descrita lá, é sinal de que a justificativa deixou de valer: revisa-se a exclusão, não se amplia:

- **`EI_EXPOSE_REP` / `EI_EXPOSE_REP2`** - a injeção por construtor com campos `final`, que é regra deste documento, é exatamente o que o detector reporta.
- **`SPRING_ENDPOINT`** - marcação informativa de handler, não defeito.
- **`CRLF_INJECTION_LOGS`** - o log é um arquivo no workspace de quem roda a aplicação, e o que ele registra são caminhos, que são o assunto do produto.
- **`COMMAND_INJECTION`** - todo `ProcessBuilder` daqui recebe `List<String>`, que não passa por shell; não existe linha de comando onde injetar.
- **`NP_NULL_ON_SOME_PATH_FROM_RETURN_VALUE`** - `Path.getFileName()`/`getParent()` só são nulos na raiz de unidade; a guarda seria ramo inalcançável, que este documento já recusa. Desreferência nula continua coberta pelo Sonar.
- **`REC_CATCH_EXCEPTION` e os `THROWS_METHOD_*`** - o `catch (Exception)` é deliberado: uma passagem agendada que deixa exceção escapar mata o próprio timer para sempre.
- **`IMPROPER_UNICODE`** - comparações que já passam por `Locale.ROOT`.