> Parte das regras do projeto. O índice, a hierarquia dos documentos e o que vale em qualquer tarefa estão no
> [`AGENTS.md`](../AGENTS.md).

# Internacionalização

- Nenhum texto exibido ao usuário pode ficar hardcoded: nos templates via `#{chave}`, no backend via `message(chave, args...)`. Todo texto vive nos bundles (`messages.properties` pt-BR padrão + `messages_en.properties`).
- Backend **sem fallback no código** - a chave existe só nos bundles; chave ausente lança `NoSuchMessageException`.
- Front **sem texto reserva** - todo elemento com `th:text`/`th:utext` fica **vazio** no template, todo `th:title`/`th:placeholder`/`th:alt`/`th:aria-label`/`th:value`/`th:label` vem **sem** o atributo simples ao lado, e o catálogo de `fragments/i18n-messages.html` traz `""` depois de cada `/*[[#{chave}]]*/`. O texto que o Thymeleaf substitui na renderização nunca aparece para ninguém, mas é uma segunda cópia da mensagem que envelhece sozinha: o bundle muda e o template continua dizendo o texto antigo para quem o lê. O mesmo vale para valores de exemplo em `th:text="${…}"`. Quem trava é o `TemplateFallbackTextTest`.
- Toda nova chave existe em **todos os idiomas suportados**. A paridade é travada no build por testes dedicados (chaves `backend.*` usadas no código e paridade pt×en) - o build quebra se faltar.

---

# Responsabilidades Front-end × Back-end

O **back-end é a única fonte de verdade do domínio**; o front-end (templates Thymeleaf, JS, CSS) é responsável **apenas por apresentação, interação e renderização**.

**Back-end** decide e entrega pronto: regras de negócio, validações, permissões, cálculos, estados do domínio, classificações, decisões, parâmetros de negócio, mensagens de negócio e **toda a internacionalização**. Nenhum texto de negócio fica hardcoded em `Controller`, `Service`, `Exception`, `Validator`, DTO, `enum` ou qualquer classe Java - resolve-se via `MessageSource` (ver Internacionalização), com o texto vivendo em `messages.properties`/`messages_en.properties`.

**Front-end** faz **só**: renderizar telas, exibir informações, interação do usuário, estado exclusivamente visual, layout, navegação e componentes. Não conhece regra de negócio nem traduz domínio - apenas exibe os textos já resolvidos que a API ou o template entregam.

**Proibido no front:**
- **Tradução de domínio** - `switch`/`if`/ternário/`Map`/objeto/`enum`/array que traduza status, tipo, categoria, motivo, mensagem ou descrição. A tradução vive nos bundles do back-end; a API/o `MessageSource` entrega o texto pronto.
- **Regra de negócio** - decisão por status, cálculo, classificação, bloqueio, filtro de negócio, ordenação por regra, validação de domínio, ou combinação de campos para inferir um estado.
- **Decisão de permissão** - o front nunca decide "pode editar/excluir/desfazer/mover/baixar/executar". O back-end informa explicitamente via campos (`canEdit`, `canDelete`, `canUndo`, `canMove`, `canDownload`, …).
- **Comparação por texto traduzido** - nunca `if (status === "Processado")` nem `if (message === "Arquivo já existe")`. Comparar sempre por **código/enum/flag/identificador técnico**, jamais pelo texto exibido.
- **Duplicação de domínio** - listas de status/categorias/tipos/motivos não se replicam no front; a API as fornece.

Contratos devem **entregar a decisão pronta** em vez de campos crus para o front decidir - ex.: preferir `{"status":"PROCESSING","canDelete":false,"canRetry":true}` a `{"status":"PROCESSING","owner":true,"locked":false}` deixando o front combinar.

**Pode permanecer no front:** texto exclusivamente visual sem conceito de domínio (nome de botão, placeholder, tooltip de componente, label fixo de interface) no i18n do front; e CSS, layout, organização visual, componentes, estado visual, animações e comportamento exclusivo da interface.

---

# Interface e preferências

- **Preferência de tela/UI, por usuário:** toda opção que o usuário escolhe numa tela é gravada por usuário (`UserPagePreference`/`UserPagePreferenceService`) e reaplicada ao reabrir a tela. Nunca resetar para o default a cada visita.
- **Configuração global da aplicação:** parâmetros que valem para a instalação inteira (não por usuário) vivem em `AppSetting`/`AppSettingService` (key-value tipado, editável na tela de configurações, semeado com defaults). Ex.: fuso horário da aplicação, provedores, limites.
- Não confundir as duas: o que é escolha pessoal de visualização é `UserPagePreference`; o que é comportamento da aplicação é `AppSetting`.
- **Ação que o sistema não executou avisa o usuário em diálogo, com o motivo.** Toda ação disparada pelo usuário que o sistema recusa, ignora ou cumpre apenas em parte - recurso ocupado por outra operação, item que mudou de estado entre a listagem e o clique, arquivo ausente, permissão insuficiente - termina num **modal** dizendo *por que* e, quando houver, *o que fazer a respeito*. Não basta registrar no log (o usuário não lê log) nem devolver contadores para a tela interpretar: uma linha de status com "0 apagados, 0 erros" é lida como sucesso. O **motivo vem pronto do back-end** - o contrato carrega uma mensagem já localizada e a tela apenas a exibe, como manda [Responsabilidades Front-end × Back-end](#responsabilidades-front-end--back-end). Quando a ação faz o que foi pedido, nada de modal: interromper para confirmar sucesso é ruído.
- **Execução que conta um erro mostra qual foi.** Todo erro que uma execução soma ao seu contador - ou que a faz terminar como "concluída com erros" - tem uma linha correspondente em `execution_error`, gravada por `ExecutionErrorService`, com o arquivo e a causa. A tela de detalhe lista essa tabela; um contador sem a linha vira "1 erro" com a lista vazia, que é um aviso que a pessoa não tem como investigar. O registro acontece **onde a falha é contada**, não num ponto que só às vezes é alcançado; quando a falha não tem mais arquivo a nomear (o item sumiu entre a listagem e a ação), ela é registrada **sem caminho**, nunca omitida. Falha da execução inteira, que já aparece na mensagem do alerta, não soma ao contador sem também gravar a linha.
- **Ações secundárias** usam `.button.secondary` (com borda) de `components.css`, nunca link ad-hoc. Ao criar/alterar UI, validar contraste no tema **claro e escuro** reaproveitando as variáveis de tema.