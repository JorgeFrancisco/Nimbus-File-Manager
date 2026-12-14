# Regras de Código - Nimbus File Manager

> **Documento de referência permanente do projeto.**

Este documento define as políticas permanentes de desenvolvimento do Nimbus File Manager. Seu objetivo é manter consistência arquitetural, qualidade, previsibilidade e facilitar revisões humanas e por IA.

Contém apenas regras **permanentes**, derivadas do código real e não de preferência pessoal. Informações que mudam com frequência (métricas, cobertura, versão, funcionalidades, stack) pertencem ao README, nunca a este documento.

## Hierarquia dos documentos

Em caso de conflito, prevalece nesta ordem:

1. `editor/.editorconfig` - regras mecânicas de edição.
2. Formatter do Eclipse (`.settings/org.eclipse.jdt.core.prefs`) - formatação Java.
3. Este documento e os de `rules/` - políticas permanentes de desenvolvimento.
4. ADRs - decisões arquiteturais específicas, em `docs/adr/` (um arquivo por decisão, ex.: `docs/adr/0001-titulo.md`).
5. README - estado atual do projeto (métricas, cobertura, funcionalidades, stack, requisitos).

Uma **regra nova que conflite com o código atual** deve ser decidida explicitamente antes de entrar - ou o código se ajusta à regra, ou a regra registra a exceção.

`AGENTS.en.md` e `rules/en/` são a **tradução** deste documento e dos de `rules/`, não documentos à parte: não entram na hierarquia acima, e onde divergirem prevalece o original. Existem para quem não lê português e por isso **não** são incluídos pelo `CLAUDE.md` - o agente lê o original, e o contexto de instrução nunca carrega a mesma regra duas vezes. Original e tradução mudam no mesmo commit; quem cobra isso é o `AgentsTranslationTest`, que quebra o build quando um arquivo muda sem a tradução acompanhar.

---

# Princípios

- Clareza antes de esperteza.
- Código simples vence código complexo.
- Segurança antes de performance; performance antes de micro-otimizações.
- Testabilidade faz parte do design.
- Evitar duplicação de lógica.
- Comentários explicam o **porquê**; o código explica o **como**.
- Toda regra nasce de um problema recorrente, derivada do código real - não de preferência pessoal.

---

# Regras por área

As regras deste projeto são **este arquivo e os de `rules/`**. Aqui fica o que vale em qualquer tarefa; cada arquivo de `rules/` traz o detalhe de uma área. Uma referência a "`AGENTS.md`" em outro documento do projeto se refere ao conjunto.

**Ler o arquivo da área antes de mexer nela.** O detalhe não se repete aqui, e regra que não foi lida não tem como ser cumprida:

| Antes de... | Ler |
| --- | --- |
| escrever ou formatar código (Java, HTML, CSS, JS, SQL); mexer em imports, nomes, visibilidade, parâmetros ou constantes; alterar código por script; **encerrar qualquer tarefa** (verificação mecânica) | [`rules/estilo-de-codigo.md`](rules/estilo-de-codigo.md) |
| criar ou mover classe, pacote, port ou repositório; escrever migration ou configuração; mexer em arquivo do usuário ou em binário externo | [`rules/arquitetura.md`](rules/arquitetura.md) |
| mexer em template, JS ou CSS; criar texto exibido ou mensagem; criar preferência de tela ou setting; recusar uma ação do usuário | [`rules/front-back-e-i18n.md`](rules/front-back-e-i18n.md) |
| escrever ou mudar teste ou query de repositório; ler, comparar ou registrar cobertura | [`rules/testes.md`](rules/testes.md) |
| rodar o Sonar ou o SpotBugs, ou tratar um achado deles | [`rules/qualidade-estatica.md`](rules/qualidade-estatica.md) |
| mudar a versão ou o README | [`rules/versionamento-e-readme.md`](rules/versionamento-e-readme.md) |

Na dúvida, ler todos os que podem se aplicar: são curtos perto do custo de violar uma regra.

## O que toda tarefa cumpre

O resumo do que se confere ao terminar. Não substitui o arquivo da área, que diz como.

- Código Java em 120 colunas e comentário em 80 a partir do próprio comentário; CRLF, sem newline final e sem espaço à direita - medidos no projeto inteiro.
- Imports como o Eclipse organiza; menor visibilidade possível; `_` em binding não usado; sem tipo aninhado; no máximo 7 parâmetros; constante de dados num holder `<Domínio>Constants`.
- Dependência `infrastructure → application → domain`; acesso a dados só por repositório; arquivo do usuário só se move por `SecureFileMove`; migration que muda a forma de um dado transporta o dado.
- O back-end decide e entrega pronto: o front não traduz domínio, não decide permissão e não compara texto exibido. Nenhum texto ao usuário fora dos bundles, e cada chave em todos os idiomas.
- Toda mudança vem com teste; toda query de repositório tem prova de integração contra o PostgreSQL; nenhuma métrica de cobertura abaixo do piso do README.
- Sonar com zero issues abertas e `-Pspotbugs verify` verde.
- Versão alterada uma vez por tarefa, pelo impacto para o usuário.
- Commit só com pedido explícito.

## Tamanho deste arquivo

Este arquivo fica abaixo do limite que o Codex lê por padrão de um `AGENTS.md` (`project_doc_max_bytes`); o que passa dele é descartado sem aviso, e as regras do fim deixariam de valer para o agente sem que ninguém notasse. Quem confere é o `AgentsTranslationTest`. Regra nova de uma área entra no arquivo da área; aqui entra só o que vale para toda tarefa.

---

# Dívida técnica e limpeza

- **Sem código morto.** Não deixar métodos, classes, campos, variáveis, imports, CSS, JavaScript, recursos ou dependências sem uso. Código não referenciado é removido, não comentado.
- **Remover o obsoleto ao substituir.** Quando uma implementação substitui outra, a antiga sai no mesmo passo - nada de "recurso antigo" convivendo com o novo.
- **Sem lógica duplicada entre classes.** A mesma regra/conversão/validação/tratamento vive num único lugar. **Reutilizar a implementação existente antes de criar uma nova.**
- **Classe nova só com responsabilidade própria.** Não criar abstrações artificiais só para poupar poucas linhas; consolidar apenas quando for de fato uma responsabilidade única e coesa (ver [Responsabilidade única](rules/arquitetura.md#responsabilidade-única)).
- **Comentários e Javadocs em inglês, atualizados e corretos.** O comentário explica o *porquê*; mantê-lo em dia com o código. Remover ou corrigir comentários/Javadocs órfãos, desatualizados ou incorretos. Todo comentário/Javadoc novo nasce em inglês.
- **Comentário não repete informação volátil.** Comentário e Javadoc **nunca reproduzem um valor ou fato que vive em outro lugar e pode mudar sem que ninguém releia o comentário**: default de configuração ("o padrão de 90 dias"), limite/janela editável em Settings, número de itens ou classes, percentual de cobertura, versão de dependência, nome de arquivo gerado, lista de telas/domínios existentes. O valor mora num único lugar (constante, `AppSetting`, `@ConfigurationProperties`, README) e o texto se refere a ele **pelo nome** - "o default documentado na constante", "a janela configurada em Settings" - em vez de reproduzi-lo. *Motivo:* um comentário que repete o valor vira mentira silenciosa na primeira alteração, e quem alterou não tem como saber que precisava atualizar o comentário; a referência pelo nome continua verdadeira para sempre.

  Fica de fora o caso em que o número **é** o assunto daquele trecho e está declarado ali: o CRF de um perfil de qualidade, o valor esperado de uma asserção, um exemplo derivado de uma fórmula documentada logo acima (`para n = 5: 10%, 30%, …`). Nesses casos o valor está no código ao lado, muda junto e o comentário explica a escolha, não o número.

- **Histórico mora no doc, não no código.** Comentário, Javadoc e README descrevem o comportamento **atual** e o porquê dele. O relato de como era antes ("isto antes fazia X", "foi assim que…", "não existe mais Y") vive nos ADRs, em `docs/` e no histórico do git. Quando o porquê de uma guarda é uma falha que já aconteceu, o comentário a descreve como **risco** ("sem esta guarda, X acontece"), não como **relato**. *Motivo:* o relato envelhece a cada refatoração - o "antes" deixa de ter referente e vira ruído que o leitor não tem como conferir -, enquanto o risco continua verdadeiro enquanto o código continuar igual. Pela mesma razão, item já implementado sai do backlog; documentos datados (auditorias) marcam o item como resolvido em vez de reescrevê-lo.

---

# Observabilidade

Níveis de log:

- **ERROR** - somente falhas que exigem investigação.
- **WARN** - comportamento inesperado, porém recuperável.
- **INFO** - eventos relevantes do ciclo de vida.
- **DEBUG** - detalhes técnicos.
- **TRACE** - investigação profunda.

**Nunca registrar stack traces (nem ERROR) para situações esperadas** - por exemplo, falhas provocadas por um shutdown em andamento são DEBUG, não ERROR.

---

# Performance

- Não otimizar prematuramente; medir antes de otimizar.
- Evitar O(n²) desnecessário e consultas repetidas.
- Preferir processamento incremental e streaming quando aplicável.

---

# Git

- **Nunca commitar sem pedido explícito** do desenvolvedor. Implementar, revisar, testar e versionar são feitos livremente; o commit é sempre uma ação solicitada.

---

# Evolução deste documento

Novas regras só entram quando resolvem um problema recorrente, eliminam ambiguidade ou representam decisão arquitetural permanente. Evitar regras temporárias ou específicas de uma única implementação. Regra que conflite com o código existente é decidida explicitamente antes de entrar.