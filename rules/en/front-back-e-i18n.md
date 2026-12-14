> **English translation of [`rules/front-back-e-i18n.md`](../front-back-e-i18n.md).** The pt-BR original is normative: where the two
> disagree, the original wins. Kept in step by `AgentsTranslationTest`: update both in the same commit, and
> refresh the marker below with the hash the test reports.

<!-- agents-sha256: 9dea6c1e03ac24e5c9acdd99337239f1091bef232000274c7197863babe5704c -->

# Internationalisation

- No text shown to the user may be hardcoded: in templates via `#{key}`, in the backend via `message(key, args...)`. Every text lives in the bundles (`messages.properties`, pt-BR default, + `messages_en.properties`).
- The backend has **no fallback in the code** - the key exists only in the bundles; a missing key raises `NoSuchMessageException`.
- The front end has **no placeholder text** - every element with `th:text`/`th:utext` is **empty** in the template, every `th:title`/`th:placeholder`/`th:alt`/`th:aria-label`/`th:value`/`th:label` comes **without** the plain attribute next to it, and the catalog in `fragments/i18n-messages.html` carries `""` after each `/*[[#{key}]]*/`. The text Thymeleaf replaces at render time is never seen by anyone, but it is a second copy of the message that ages on its own: the bundle changes and the template keeps telling whoever reads it the old text. The same applies to sample values in `th:text="${…}"`. `TemplateFallbackTextTest` enforces it.
- Every new key exists in **all supported languages**. Parity is locked in the build by dedicated tests (`backend.*` keys used in the code, and pt×en parity) - the build breaks if one is missing.

---

# Front-end × Back-end responsibilities

The **back-end is the single source of truth of the domain**; the front-end (Thymeleaf templates, JS, CSS) is responsible **only for presentation, interaction and rendering**.

The **back-end** decides and delivers ready: business rules, validations, permissions, calculations, domain states, classifications, decisions, business parameters, business messages and **all internationalisation**. No business text is hardcoded in a `Controller`, `Service`, `Exception`, `Validator`, DTO, `enum` or any Java class - it is resolved through the `MessageSource` (see Internationalisation), with the text living in `messages.properties`/`messages_en.properties`.

The **front-end** does **only**: render screens, display information, user interaction, purely visual state, layout, navigation and components. It knows no business rules and translates no domain - it merely shows the already-resolved texts the API or the template delivers.

**Forbidden on the front:**
- **Domain translation** - a `switch`/`if`/ternary/`Map`/object/`enum`/array that translates a status, type, category, reason, message or description. The translation lives in the back-end bundles; the API/the `MessageSource` delivers the finished text.
- **Business rules** - deciding by status, calculating, classifying, blocking, business filtering, ordering by a rule, domain validation, or combining fields to infer a state.
- **Permission decisions** - the front never decides "can edit/delete/undo/move/download/execute". The back-end says so explicitly through fields (`canEdit`, `canDelete`, `canUndo`, `canMove`, `canDownload`, …).
- **Comparison by translated text** - never `if (status === "Processado")` nor `if (message === "Arquivo já existe")`. Always compare by code/enum/flag/technical identifier, never by the displayed text.
- **Domain duplication** - lists of statuses/categories/types/reasons are not replicated on the front; the API provides them.

Contracts must **deliver the finished decision** instead of raw fields for the front to decide on - e.g. prefer `{"status":"PROCESSING","canDelete":false,"canRetry":true}` over `{"status":"PROCESSING","owner":true,"locked":false}` leaving the front to combine them.

**May stay on the front:** purely visual text with no domain concept (a button label, placeholder, component tooltip, fixed interface label) in the front-end i18n; and CSS, layout, visual organisation, components, visual state, animations and interface-only behaviour.

---

# Interface and preferences

- **Screen/UI preference, per user:** every option the user chooses on a screen is stored per user (`UserPagePreference`/`UserPagePreferenceService`) and reapplied when the screen is reopened. Never reset to the default on each visit.
- **Global application configuration:** parameters that apply to the whole installation (not per user) live in `AppSetting`/`AppSettingService` (typed key-value, editable on the settings screen, seeded with defaults). E.g. the application time zone, providers, limits.
- Do not confuse the two: what is a personal display choice is `UserPagePreference`; what is application behaviour is `AppSetting`.
- **An action the system did not perform tells the user in a dialog, with the reason.** Every user-triggered action the system refuses, ignores or only partly fulfils - a resource busy with another operation, an item that changed state between the listing and the click, a missing file, insufficient permission - ends in a **modal** saying *why* and, where applicable, *what to do about it*. Logging it is not enough (the user does not read logs), and neither is returning counters for the screen to interpret: a status line reading "0 deleted, 0 errors" reads as success. The **reason comes ready from the back-end** - the contract carries an already-localised message and the screen merely displays it, as [Front-end × Back-end responsibilities](#front-end--back-end-responsibilities) requires. When the action does what was asked, no modal: interrupting to confirm success is noise.
- **An execution that counts an error shows which one.** Every error an execution adds to its counter - or that makes it end as "finished with errors" - has a matching row in `execution_error`, written through `ExecutionErrorService`, with the file and the cause. The detail screen lists that table; a counter without the row becomes "1 error" over an empty list, which is a warning the person has no way to look into. The record is made **where the failure is counted**, not at a point that is only sometimes reached; when the failure has no file left to name (the item vanished between the listing and the action), it is recorded **without a path**, never left out. A failure of the whole execution, which already shows in the alert message, does not add to the counter without also writing the row.
- **Secondary actions** use `.button.secondary` (with a border) from `components.css`, never an ad-hoc link. When creating/changing UI, validate contrast in **both light and dark** themes, reusing the theme variables.