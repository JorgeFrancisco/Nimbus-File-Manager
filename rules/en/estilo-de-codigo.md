> **English translation of [`rules/estilo-de-codigo.md`](../estilo-de-codigo.md).** The pt-BR original is normative: where the two
> disagree, the original wins. Kept in step by `AgentsTranslationTest`: update both in the same commit, and
> refresh the marker below with the hash the test reports.

<!-- agents-sha256: 0891f310cb26a372d26f333150a214f2cd6f3a9b42bf00ab09ea411a23518b6e -->

# Code style

## Scope

The rules apply equally to **production** (`src/main/java`) and **tests** (`src/test/java`). Formatting, vertical spacing, imports and names apply to test classes without exception.

## Mechanical rules (`editor/.editorconfig`)

The editor configuration artefacts live in `editor/` (outside the root, as a versioned reference - because it sits in a subdirectory, the `.editorconfig` is **not applied automatically** to `src/`: it documents the rule, and what makes it binding is this document): `editor/.editorconfig` (mechanical rules, the canonical source) and `editor/eclipsejava.importorder` (the *Organize Imports* order). Summary of `editor/.editorconfig`:

- UTF-8 encoding; CRLF line endings; **no final newline** (`insert_final_newline = false`); trailing spaces removed (except in `.md`).
- Indentation: **tab** in `java`, `xml`, `html`, `css`, `js`; **space** in `sql` (4), `json`/`yml`/`yaml` (2) and `md` (2).
- Maximum width of 120 columns in Java only.

**No final newline - the last byte of the file is the `}`, not `\n`.** The rule is `insert_final_newline = false`, and it applies to the end-of-line **character**, not only to visibly blank lines: a file ending in `}\n` **breaks** the rule just as much as one ending in `}\n\n`. In `git diff` conformity shows up as `\ No newline at end of file` on the last line. Blank lines **between** blocks, those are part of the style (see Vertical spacing).

**Java text blocks (`"""`):** the trailing-space and indentation rules **do not apply inside** a text block. The content between `"""` is significant and governed by Java's own rules (incidental whitespace / `\s`), not by the editor. Automatic trimming or reindentation must **preserve the interior - never rewrite it**. Text blocks are used heavily in the repository queries (`@Query("""…""")`), so a naive line-by-line trim would corrupt the SQL.

**Careful when detecting a text block by scanning:** a delimiter **closes and reopens on the same line** - `""", countQuery = """` (used in `MediaFingerprintRepository` and `MapRepository`). A scan that treats "any `"""` on the line" as the end of the block **inverts the parity** from there on, treating query interiors as code (and code as interior). The correct state **toggles on every occurrence** of `"""`, not once per line. Reindenting a query line by mistake inserts a **literal tab** into the string and raises `java:S2479`.

## Formatter (Eclipse, Ctrl+Shift+F)

Mechanical Java formatting is the **exclusive** responsibility of the Eclipse formatter (Ctrl+Shift+F), configured in the project itself in `.settings/org.eclipse.jdt.core.prefs` (`org.eclipse.jdt.core.formatter.*` keys, versioned with the code) and consistent with `editor/.editorconfig`. Specifics worth knowing while writing:

- **Code at 120 columns**, counted **from column 0** with **tab = 4**.
- **Comments at 80 columns**, counted **from the column where the comment starts** - the `/` of `//`, `/*` or `/**` - and **not** from column 0 (this is Eclipse's `count_line_length_from_starting_position`). See *The 80-column comment limit* below: the two widths use different origins, and confusing them is the most common cause of a wrong scan.
- Continuation: wrapped lines indent **2 levels** (tabs).
- K&R braces: `{` at the end of the line; `} else {` and `} catch` on the same line as the `}`.
- At most **1** consecutive blank line; **1** before each method; **none** between consecutive fields; imports in groups separated by 1 blank line.
- The formatter does not insert a line at the end of the file (matching `editor/.editorconfig`).
- **One annotation per line** (`alignment_for_annotations_on_type=49`: one per line, forced). What decides this is the *alignment* key, not `insert_new_line_after_annotation_on_type` - the latter says what comes after an annotation, the former says how many fit on a line. With the default `0` (do not wrap), Eclipse rejoined `@Slf4j` and `@Service` on every Ctrl+Shift+F even with `insert_new_line_*` set to `insert`, and touching `join_wrapped_lines` does not help (it was tried and had no effect).
- **Annotation arguments are wrapped** (`alignment_for_arguments_in_annotation`). Without that key Eclipse uses its default - *do not wrap* - and an OpenAPI `@Operation(summary = …, description = …)` becomes a 200+ column line on every Ctrl+Shift+F, undoing any hand-made wrapping.

> **Where the formatter is configured:** in the *project scope*, in `.settings/org.eclipse.jdt.core.prefs` - the `org.eclipse.jdt.core.formatter.*` keys Eclipse applies on top of the workspace profile, with the **complete** set written down (via *Properties → Java Code Style → Formatter → Enable project specific settings*), so that no key depends on the machine of whoever opens the project. These files are **versioned by an explicit exception** in `.gitignore` (`.settings/*` ignored, with `!` for `org.eclipse.jdt.core.prefs`, `org.eclipse.jdt.ui.prefs` - the `formatter_settings_version` - and `org.eclipse.core.resources.prefs`, which pins the UTF-8 of the encoding rule); the rest of `.settings/` stays out, being generated by m2e. **A missing key falls back to the workspace profile** - that is how long annotations came to break the 120 columns.
>
> **Careful when rewriting through the dialog:** Eclipse rewrites the whole file from the "Unmanaged profile" and, on that path, resets `comment.count_line_length_from_starting_position` to the default `false` - which would change the comment limit from 80-from-the-comment to 80 absolute and reflow every indented Javadoc in the project. After touching the dialog, **check that it went back to `true`** (that is the regime the code is in: comments at 1 tab reach 84 absolute columns, at 2 tabs 88).
>
> There is no formatting plugin in `pom.xml` (neither `formatter-maven-plugin` nor `spotless`): **nothing in the build fails on formatting**, which makes the manual check (see *Mechanical verification*) mandatory.

### The 80-column comment limit

The 80-column comment limit is measured **from the starting column of the comment itself**, with **tab = 4**. A Javadoc indented by 1 tab can therefore reach **84 absolute columns** without breaking anything - measuring from column 0 produces hundreds of false positives, and was the cause of previous scans getting it wrong.

In character budget, the limit works out to:

| Form | Prefix | Maximum text |
| --- | --- | --- |
| Javadoc/block body (` * text`) | `* ` | **77** characters |
| Line comment (`// text`) | `// ` | **77** characters |
| Single-line Javadoc (`/** text */`) | `/** ` + ` */` | **73** characters |

Reflow rules, all observable in the already-formatted code:

- The paragraph is **reflowed as a whole, greedily** (each line takes as many words as fit) - it is not enough to break the line that overflowed: the break **propagates** to the end of the paragraph.
- These are **paragraph boundaries** (they never join the neighbouring text): the blank `*` line, `<p>`, `<ul>`/`</ul>`/`<ol>`/`</ol>`/`<li>`, and each block tag (`@param`, `@return`, `@throws`, `@see`, …).
- The inline tags `{@link …}`, `{@code …}` and `{@literal …}` are **atomic units**: they fit entirely on the line or move entirely to the next.
- The interior of `<pre>` and `{@snippet}` is **verbatim** - never reflow it.
- A single-line Javadoc that overflows becomes a multi-line block; the reverse path **does not** exist (the formatter never collapses a block into a one-liner).

### The 120-column code limit

Measured in **absolute columns from column 0**, with **tab = 4**. Wrapping uses a continuation indent of **2 tabs**, filling each line to the maximum.

These are **legitimate exceptions** (the formatter does not wrap them; leave them as they are):

- The **interior of text blocks** (`"""…"""`) - already exclusively Java territory, see above.
- `import` / `import static` lines.
- A line whose width comes from **a single indivisible token** - a long `String` literal, an annotation with a long `description`/`example` - where no possible break would bring the line within 120.

Outside those three, a line above 120 is a violation and must be wrapped.

## Mechanical verification

A mechanical rule is not verified by eye - that is exactly where previous scans failed. Before closing any task, **measure**, across the **whole project** and not only the files touched, and reach zero on each item:

1. **Final newline** - no file ends in `\n` (the last byte is the content's). **Non-authored files are out of scope**: `mvnw`, `mvnw.cmd`, `.mvn/wrapper/maven-wrapper.properties` (generated by the Maven Wrapper) and `LICENSE` (verbatim legal text) - the project style does not rewrite third-party files.
2. **Comments** - no comment above 80 columns **measured from the start of the comment**, except the interior of `<pre>`/`{@snippet}` (verbatim by definition).
3. **Java code** - no line above 120 absolute columns outside the three exceptions above.
4. **Trailing spaces** - zero, except in `.md` and inside text blocks.
5. **Line endings** - CRLF.

Items 1, 4 and 5 apply to **every kind of file** (`.java`, `.html`, `.css`, `.js`, `.sql`, `.xml`, `.json`, `.yml`), through the `[*]` section of `editor/.editorconfig`; items 2 and 3 are Java only.

## Vertical spacing

Not expressible in `editor/.editorconfig` nor reliably enforced by a formatter/linter - it is a project convention, checked in review:

- One blank line **between groups of logical steps** inside a method. Strongly related statements (one same step) stay **together**; the blank line separates one group from the next.
- One blank line **before the `return`** when there is a distinct preceding step; **not** when the `return` concludes the same logical group.
- **Kept together** (no blank line between members) are only statements of the **same family/type**: a group of `when(...).thenReturn/thenAnswer`, a group of `verify(...)`, a group of `assertThat(...)`/`Assertions.*`, **variable declarations of the same type** (e.g. two `byte[]`, two `PhotoPerceptualFingerprint`), or **repetitions of the same operation** (e.g. two `service.compute(file)`). **Between groups, one blank line** - each distinct family/type/logical step separates, **including inside the arrange** (creating the file, building the input and constructing the service are separate steps, since they have different types/purposes). Different families of verification also separate from each other - e.g. a group of `assertThat(...)` and a group of `verify(...)` take a blank line between them.
- The rules above apply to **normal blocks** (method body, `if`/`for`/`while`/`try`). **Skip** the interior of **lambdas**, **switch expressions** (`case X ->`) and **multi-line expressions**: there the statement is part of a cohesive construct.
- One blank line **after the `{` that opens the class**, before the first member; there is **no** blank line after the `{` that opens a method. Records and enums follow the same rule when they have a body (including enums that only list constants).
- **No** blank line before the `}` that closes a method or the class.
- One blank line **between members** (methods, constructors, groups of fields).
- **Never** two consecutive blank lines.
- Imports in groups separated by one blank line (statics first), keeping the ordering Eclipse generates.

## Conventions

- Identifiers, comments and Javadoc in **English**. In documentation, the language follows the reader the document addresses: **pt-BR** in the ADRs and in the documents under `docs/`, which record internal decisions and discussion; **English** in the README, the front door of a distributed product. This document is pt-BR and normative, with a translation in `AGENTS.en.md` (see *Document hierarchy* in `AGENTS.md`). A new document picks one language and does not mix.
- **Constructor dependency injection** (`@Autowired` on the constructor), `private final` fields.
- **At most 7 parameters per method or constructor** (Sonar rule S107). When that limit is exceeded, group cohesive data parameters into a *Parameter Object* (`record`/DTO) or reconsider the responsibility of the class/method. For dependency-injection constructors, prefer splitting the class's responsibilities over wrapping dependencies in an object.
  **The limit never decides where code lives.** First decide where the logic belongs; if putting it there exceeds the limit, **restructure the signature**, not the location of the logic. Cohesive data becomes a *Parameter Object*. In an injection constructor, extract a **collaborator with a responsibility of its own** that takes its dependencies with it: for example, `ExecutionHandlers` came out of `ExecutionDispatcher` because finding a type's handler and starting it is one subject. **Forbidden:** moving the logic to another class, another call or another point in the flow just because a parameter still fits there, and creating a "bag of dependencies" with no responsibility only to lower the count. Both meet the number and break the design: the first hides behaviour where nobody looks for it, and often runs it at the wrong moment; the second only moves the problem elsewhere.
- **No nested types.** `class`, `record`, `enum` and `interface` (functional or not) are declared in their **own file (top-level)**, never nested inside another class. A *Parameter Object* extracted to resolve the item above is also born in its own file.
- **Smallest possible visibility.** Every type, method, field and constructor has the **smallest visibility that serves the real usage**: used only in its own class → `private`; only in its own package → package-private (no modifier); `protected` only where there is real inheritance; `public` **only** when there is legitimate cross-package usage (or a framework/override requirement - `@GetMapping`/`@Bean`/`@Override` handlers, `record`/`@Entity` accessors, `@ConfigurationProperties` binding, `@Test`). **Never widen visibility to accommodate a test or a misplaced dependency** - co-locate the test in the target's package (using package-private access) or fix the layer, instead of going `public`. **Do not change the access modifier without real need:** when moving/refactoring/renaming, **preserve the original visibility**; change it only when the legitimate usage actually changed, and then in the direction of **restricting**, not widening. A `public` referenced only within its own package is debt to fix. **Exception: data constants** - see the rule below.
- **Data constants in a `<Domain>Constants` class.** Data constants (`static final` `String`/numeric/`boolean` - preference/setting keys, page identifiers, limits, messages, well-known names) do **not** sit inline in the behaviour class (service, controller, component, advice, helper). Each domain has a `<Domain>Constants` class (general) in a `<domain>/application/constants` package (e.g. `organization/application/constants/OrganizationConstants`), symmetric to `<domain>/application/dto`, with **all contract constants `public`**, referenced by `import static`. A domain **may have more than one holder** in that same `constants` package when the constants form a cohesive, self-describing group - e.g. `ExecutionMessages` (message keys), `WorkspaceFolders` (folder names), `FingerprintAlgorithm` (algorithm ids), `UsnReason` (reason codes) - instead of a grab-bag inside `<Domain>Constants`. **Every constant holder lives in `<domain>/application/constants`.** Exception: **native protocol** constants tied to infrastructure glue (e.g. `WindowsUsnConstants`/`WindowsRdcwConstants`, on the FFM/kernel32 side) stay co-located with the native code in `infrastructure/**/windows`, and do not move up to `application/constants`. This gives constants a single, predictable home, prevents a constant from being "made `public` out of necessity" inside a controller/service (which used to create cross-feature coupling), and keeps behaviour classes focused on behaviour. A consumer in another domain references `SettingsConstants.WATCH_FOLDER`, not the owning behaviour class. **Not domain constants** (and they stay where they are): `LOGGER`/`serialVersionUID`; `@ConfigurationProperties` binding values; `enum`/`record`/`@Entity` constants; bean names/`@Qualifier` of a `@Configuration` (framework contract, in its natural owner); and a **`private` constant no other class reads** - an algorithm parameter declared next to the formula that uses it (`C1`/`C2` of SSIM, the Earth's radius, the sample side), a buffer/batch size, a timeout, a tolerance, the name of the handler's own view or redirect, and the delay/period of a `@Scheduled` on the bean itself. The test is **visibility**: if it is `private` and nobody outside the class (not even the test) references it, it is not a contract, it cannot create cross-feature coupling - which is the problem this rule exists to prevent - and moving it to a holder would only take the value away from the one place that explains it. **A `package-private` or `public` constant read by another production class is still a violation**: it is a contract and its place is the holder. `package-private` read only by the **co-located test** remains the accepted pattern (it is what the visibility rule tells you to do instead of widening to `public`); and if nobody reads it from outside, the right answer is `private`. Cross-cutting constants (used by `shared` infrastructure) go to `shared/application/constants/SharedConstants`.
- **Imports always organised** before finishing the task. Remove every unused import, add the necessary ones, and organise the imports to produce exactly the same result Eclipse (*Organize Imports* / Ctrl+Shift+O) would generate, honouring the project configuration in `editor/eclipsejava.importorder` (groups `java`, `javax`, `org`, `com`, and finally the rest - `br.com.*`, `jakarta.*`, `lombok.*`… - in a single alphabetical group; statics first; groups separated by one blank line). Never leave unused imports, and never use an ordering different from the one Eclipse generates.
- **No fully qualified names inline:** reference types and static members by their simple name with an `import` (e.g. `AtomicBoolean`, not `java.util.concurrent.atomic.AtomicBoolean`; `doThrow(...)` with `import static`, not `org.mockito.Mockito.doThrow(...)`).
- **Test names** in camelCase describing the behaviour verified (e.g. `raisesWhenAKeyIsAbsentFromTheBaseBundle`).
- **Unnamed variable (`_`) for an unused binding.** Every lambda parameter **not referenced** in the body uses the unnamed name `_`, never a real name that is then ignored (`e`, `x`, `ignored`) nor a `_`-prefixed one (`_x`). The same rule applies to the other unused bindings: the `catch` variable, pattern components (`instanceof`/`switch`) and the `for` variable. E.g. `(_, _) -> {}`, `.map(_ -> Optional.empty())`, `catch (IOException _)`. The project uses Java 25, which supports `_` fully, so the parameter becomes self-explanatory (it signals "deliberately unused") and raises no unused-variable warning. When **more than one** unused binding coexists in the same scope, all of them are `_` (the language allows repeating `_`).
- **Javadoc** only to explain the *why* of non-obvious decisions, never to repeat the obvious.

---

# Automated code changes

**Regex is a search tool, not a semantic refactoring one.** `grep`, regex and textual replacement are the right way to **find** candidates, audit occurrences and apply **purely lexical** transformations - the ones whose correctness depends on nothing the compiler has to resolve.

A rewrite of Java is **not** done by regex when its correctness depends on semantic or structural information: the type of the receiver or of the expression, the position and meaning of arguments, overload resolution, a multi-line expression or block, a constructor or builder, a chain of stubbing (`when`/`thenReturn`/`thenAnswer`), a temporal distinction (`Instant` × `LocalDateTime`), an accessor of the same name existing on different types, telling an entity from a DTO, a projection, a `Path` or a result object - or any case where knowing types, the AST, the syntactic structure or the compiler's resolution is what says whether the change is right. The inside of a text block is the same problem from another angle (see *Mechanical rules*).

In those cases, one of these three:

1. **explicit editing** of each affected call site;
2. **compiler-driven transformation** - symbol, location and receiver type, or equivalent information;
3. a **structural/AST-aware tool** that preserves Java semantics.

**An automation that has already produced one wrong edit is not widened, loosened or repeated with a more permissive pattern.** That strategy ends there, and what is left is done by explicit editing or a structural transformation - a more permissive pattern misses by more, not less.

This applies equally to production code and to tests.

## Mandatory validation of a script that changes Java

Every script that modifies Java source is followed, **immediately**, by:

1. inspecting the diff it produced;
2. the smallest adequate proof - `javac`, `test-compile`, or the focused test;
3. checking that no parse errors or control characters appeared, that nothing outside the intended call sites changed, and that no unrelated receivers or types were touched.

**A sudden drop in the error count is not progress until it is shown to be.** Before reading it as one, check how many files were still analysed, whether there is a parse error, what the **first** compiler error is, whether compilation stopped early, and whether the classpath and `target/` are still valid. A smaller number of errors, on its own, does not say the change is right - only that the compiler stopped counting.

---

# Compiler and static-analysis warnings

Before finishing any task, check the files created or modified for compiler and static-analysis warnings.

- Do not introduce new warnings.
- Fix warnings that appeared as a side effect of the task itself, even when not reported by every analysis tool.
- Do not hide warnings with `@SuppressWarnings`, analysis exclusions or changes to the tools' configuration, unless there is a documented technical justification.
- Close resources implementing `AutoCloseable` properly, preferably with try-with-resources.
- Declare `serialVersionUID` in exceptions and other serialisable classes where applicable.
- Use the unnamed variable `_` for every unused lambda parameter, `catch` variable, pattern component or `for` variable (see *Unnamed variable* in Code style → Conventions); besides making the intent explicit, it removes the unused variable/parameter warning.