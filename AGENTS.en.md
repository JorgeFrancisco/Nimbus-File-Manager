# Code Rules - Nimbus File Manager

> **English translation of `AGENTS.md`.** The pt-BR original is normative: where the two
> disagree, `AGENTS.md` wins. This file exists for contributors who do not read Portuguese.
> It is deliberately not referenced by `CLAUDE.md` - the agent reads the original, so the
> instruction context never carries the same rule twice.
>
> Kept in step by `AgentsTranslationTest`, which fails the build when `AGENTS.md` changes
> and this file has not been retranslated. Update both in the same commit, and refresh the
> marker below with the hash the test reports.

<!-- agents-sha256: 797e8497828ebe985f2479c6d7324139f9e0f3f56e4adf11a945baf7c80fe2d2 -->

> **Permanent reference document of the project.**

This document defines the permanent development policies of Nimbus File Manager. Its purpose is to keep architectural consistency, quality and predictability, and to make review - by humans and by AI - easier.

It holds only **permanent** rules, derived from the real code rather than from personal preference. Information that changes often (metrics, coverage, version, features, stack) belongs in the README, never here.

## Document hierarchy

On conflict, this order prevails:

1. `editor/.editorconfig` - mechanical editing rules.
2. The Eclipse formatter (`.settings/org.eclipse.jdt.core.prefs`) - Java formatting.
3. This document and those in `rules/` - permanent development policies.
4. ADRs - specific architectural decisions, in `docs/adr/` (one file per decision, e.g. `docs/adr/0001-title.md`).
5. README - the current state of the project (metrics, coverage, features, stack, requirements).

A **new rule that conflicts with the current code** has to be decided explicitly before it enters - either the code adjusts to the rule, or the rule records the exception.

`AGENTS.en.md` and `rules/en/` are the **translation** of that document and of those in `rules/`, not documents of their own: they do not enter the hierarchy above, and where they diverge the original prevails. They exist for those who do not read Portuguese, and for that reason they are **not** included by `CLAUDE.md` - the agent reads the original, and the instruction context never carries the same rule twice. Original and translation change in the same commit; what enforces that is `AgentsTranslationTest`, which breaks the build when a file changes without its translation following.

---

# Principles

- Clarity before cleverness.
- Simple code beats complex code.
- Safety before performance; performance before micro-optimisation.
- Testability is part of the design.
- Avoid duplicated logic.
- Comments explain the **why**; the code explains the **how**.
- Every rule is born of a recurring problem, derived from the real code - not from personal preference.

---

# Rules by area

The rules of this project are **this file and those in `rules/`**. Here is what applies to any task; each file in `rules/` carries the detail of one area. A reference to "`AGENTS.md`" in another project document means the whole set.

**Read the area's file before touching that area.** The detail is not repeated here, and a rule that was not read cannot be followed:

| Before... | Read |
| --- | --- |
| writing or formatting code (Java, HTML, CSS, JS, SQL); touching imports, names, visibility, parameters or constants; changing code by script; **finishing any task** (mechanical verification) | [`rules/estilo-de-codigo.md`](rules/en/estilo-de-codigo.md) |
| creating or moving a class, package, port or repository; writing a migration or configuration; touching a user's file or an external binary | [`rules/arquitetura.md`](rules/en/arquitetura.md) |
| touching a template, JS or CSS; creating displayed text or a message; creating a screen preference or a setting; refusing a user's action | [`rules/front-back-e-i18n.md`](rules/en/front-back-e-i18n.md) |
| writing or changing a test or a repository query; reading, comparing or recording coverage | [`rules/testes.md`](rules/en/testes.md) |
| running Sonar or SpotBugs, or handling one of their findings | [`rules/qualidade-estatica.md`](rules/en/qualidade-estatica.md) |
| changing the version or the README | [`rules/versionamento-e-readme.md`](rules/en/versionamento-e-readme.md) |

When in doubt, read every one that may apply: they are short next to the cost of breaking a rule.

## What every task meets

The summary of what is checked on finishing. It does not replace the area's file, which says how.

- Java code within 120 columns and comments within 80 from the comment itself; CRLF, no final newline and no trailing spaces - measured across the whole project.
- Imports as Eclipse organises them; the smallest possible visibility; `_` for an unused binding; no nested types; at most 7 parameters; data constants in a `<Domain>Constants` holder.
- Dependency `infrastructure → application → domain`; data access only through a repository; a user's file only moves through `SecureFileMove`; a migration that changes the shape of data carries the data.
- The back end decides and hands it over ready: the front end does not translate the domain, does not decide permissions and does not compare displayed text. No text shown to the user outside the bundles, and every key in every language.
- Every change comes with a test; every repository query has integration proof against PostgreSQL; no coverage metric below the README floor.
- Sonar with zero open issues and `-Pspotbugs verify` green.
- The version changed once per task, by its impact on the user.
- Commit only on explicit request.

## Size of this file

This file stays below the limit Codex reads from an `AGENTS.md` by default (`project_doc_max_bytes`); whatever goes past it is dropped without warning, and the rules at the end would stop applying to the agent without anyone noticing. `AgentsTranslationTest` checks it. A new rule for an area goes in that area's file; only what applies to every task goes here.

---

# Technical debt and cleanliness

- **No dead code.** Do not leave methods, classes, fields, variables, imports, CSS, JavaScript, resources or dependencies unused. Unreferenced code is removed, not commented out.
- **Remove the obsolete when replacing.** When one implementation replaces another, the old one goes in the same step - no "old feature" living alongside the new.
- **No duplicated logic between classes.** The same rule/conversion/validation/handling lives in a single place. **Reuse the existing implementation before creating a new one.**
- **A new class only with a responsibility of its own.** Do not create artificial abstractions just to save a few lines; consolidate only when it really is a single, cohesive responsibility (see [Single responsibility](rules/en/arquitetura.md#single-responsibility)).
- **Comments and Javadoc in English, up to date and correct.** The comment explains the *why*; keep it in step with the code. Remove or fix orphaned, outdated or incorrect comments/Javadoc. Every new comment/Javadoc is born in English.
- **A comment never repeats volatile information.** A comment or Javadoc **never reproduces a value or fact that lives somewhere else and can change without anyone rereading the comment**: a configuration default ("the 90-day default"), a limit/window editable in Settings, a count of items or classes, a coverage percentage, a dependency version, a generated file name, a list of existing screens/domains. The value lives in a single place (a constant, an `AppSetting`, `@ConfigurationProperties`, the README) and the text refers to it **by name** - "the default documented in the constant", "the window configured in Settings" - instead of reproducing it. *Reason:* a comment that repeats the value becomes a silent lie on the first change, and whoever made the change has no way of knowing the comment needed updating; the reference by name stays true forever.

  Out of scope is the case where the number **is** the subject of that passage and is declared right there: the CRF of a quality profile, the expected value of an assertion, an example derived from a formula documented just above (`for n = 5: 10%, 30%, …`). In those cases the value sits in the code next to it, changes with it, and the comment explains the choice, not the number.

- **History lives in the docs, not in the code.** A comment, a Javadoc and the README describe the **current** behaviour and its reason. The account of how it used to be ("this used to do X", "that is how…", "there is no longer Y") lives in the ADRs, in `docs/` and in the git history. When the reason for a guard is a failure that has already happened, the comment describes it as a **risk** ("without this guard, X happens"), not as an **account**. *Reason:* the account ages with every refactoring - the "before" loses its referent and turns into noise the reader cannot check -, while the risk stays true as long as the code stays the same. For the same reason, an item already implemented leaves the backlog; dated documents (audits) mark the item as resolved instead of rewriting it.

---

# Observability

Log levels:

- **ERROR** - only failures that require investigation.
- **WARN** - unexpected but recoverable behaviour.
- **INFO** - relevant lifecycle events.
- **DEBUG** - technical detail.
- **TRACE** - deep investigation.

**Never log stack traces (not even at ERROR) for expected situations** - for example, failures caused by a shutdown in progress are DEBUG, not ERROR.

---

# Performance

- Do not optimise prematurely; measure before optimising.
- Avoid unnecessary O(n²) and repeated queries.
- Prefer incremental and streaming processing where applicable.

---

# Git

- **Never commit without an explicit request** from the developer. Implementing, reviewing, testing and versioning are done freely; the commit is always a requested action.

---

# Evolution of this document

New rules only enter when they solve a recurring problem, remove ambiguity or represent a permanent architectural decision. Avoid temporary rules or ones specific to a single implementation. A rule that conflicts with existing code is decided explicitly before it enters.