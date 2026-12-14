> **English translation of [`rules/arquitetura.md`](../arquitetura.md).** The pt-BR original is normative: where the two
> disagree, the original wins. Kept in step by `AgentsTranslationTest`: update both in the same commit, and
> refresh the marker below with the hash the test reports.

<!-- agents-sha256: 3b1d6f73500450e7a554325396ecbc6c9ab3a31e25abaf9cbfeaf8600f61a236 -->

# Architecture

The code is **grouped by domain** (`catalog`, `inventory`, `organization`, `duplicate`, `metadata`, `geolocation`, `media`, `execution`, `security`, `timeline`, `settings`, `thumbnail`, `processing`, `quarantine`, `conversion`, `map`, `telemetry`, `statistics`, `preferences`, `notification`, `time`) and, **inside each domain**, separated into **hexagonal layers** (ports & adapters). The bootstrap (`NimbusFileManagerApplication`) sits at the root of the package.

## Layers per domain

Each domain `<d>` is organised into three layers:

- **`<d>/domain`** - the business core. `domain/model` (`@Entity` entities + value objects), `domain/enums` (domain enums) and `domain/repository` (Spring Data interfaces = **ports**, with `domain/repository/projection` for the projections those ports return).
- **`<d>/application`** - use cases and orchestration. Services, coordinators, runners and rule helpers (`resolver`, `rule`, `batch`, `watch`, `explorer`, `fingerprint`…), plus **`application/dto`** (every data DTO/record of the domain - request, response, view, raw).
- **`<d>/infrastructure`** - adapters. `infrastructure/rest` (REST controllers), `infrastructure/web` (MVC controllers + view-models), `infrastructure/persistence` (custom JDBC repositories - concrete adapters with no Spring Data interface) and `infrastructure/config` when the domain has its own `@Configuration`/`@ConfigurationProperties`. External glue (ProcessRunners, FFM/native, HTTP adapters, mail providers) lives in `infrastructure`.

**Direction of dependency (inviolable):** `infrastructure → application → domain`. The `domain` knows nothing of the delivery framework or of adapters; the `application` knows nothing of `infrastructure`. That is why the projections returned by a port live in `domain/repository/projection` (never in `infrastructure`).

## Shared kernel (`shared`)

**Cross-cutting** model and adapters (used by ≥3 domains, or with no single owner) live in `shared`, with the same layer structure: `shared/domain/model` (e.g. `CatalogFile`, `Execution` and family, `Movement`, `Photo`, `Video`, `MediaMetadata`, `StatusMessage`), `shared/domain/enums` (e.g. `FileType`, `LifecycleStatus`, `ExecutionStatus`), `shared/domain/repository` (ports over kernel entities, e.g. `CatalogFileRepository`, `ExecutionRepository`), `shared/application/dto` (generic DTOs such as `PagedResponse`, `SizeResponse`) and `shared/infrastructure` (global advices/handlers, bootstrap config). General utilities (`util`, `i18n`, `concurrent`) live in `shared`. **Domains depend on `shared`, never the other way round.** An entity/enum with a single owner stays in the owner's `domain`; it only moves up to `shared` when it really is cross-cutting.

## Controllers (`infrastructure/rest` · `infrastructure/web`)

- They receive requests, validate input and orchestrate calls; they **never** implement business rules.
- Global cross-cutting advices/handlers (`RestExceptionHandler`, `AppViewModelAdvice`) live in `shared/infrastructure`. Since there is no longer a single `api`/`web` package, the `basePackages` of those advices/handlers **list explicitly** the `*.infrastructure.rest` (REST) or `*.infrastructure.web` (MVC) packages. When creating a domain with a new controller, **include its package in that list** - otherwise the advice/handler stops firing for it.

## Services (`application`)

- They concentrate business rules and coordinate transactions; they know nothing of the delivery layer.

## Repositories (`domain/repository` · `infrastructure/persistence`)

- Data access exclusively; no business rules (see Persistence).

## Entities (`domain/model`)

- They represent persistence; avoid complex logic. Excluded from coverage via `**/domain/model/**`.

## DTOs (`application/dto`)

- Data transport; no behaviour.
- **Every DTO without logic** (a record/class that is purely data) **lives in the `application/dto` package of its domain** (generic ones in `shared/application/dto`). It stays outside the coverage measurement (JaCoCo excludes `**/dto/**`), avoiding charging coverage for generated accessors/records. A Parameter Object extracted because of rule S107 is also born in that package.

## Configuration (`infrastructure/config`)

- **Functional configuration, grouped or belonging to a Nimbus File Manager namespace** (`nimbus-file-manager.*`) must use `@ConfigurationProperties` - a typed class/record, registered in `@EnableConfigurationProperties`, injected by constructor (e.g. `NimbusFileManagerProperties`, `BoundaryDatasetProperties`, `InventoryWatchProperties`). A dedicated class when the namespace is its own; a component of the aggregate when it fits an existing record. Typed binding centralises defaults, validates at start-up and preserves testability (the test builds the properties with no Spring context). Spring wiring (bootstrap config) and the aggregate properties live in `shared/infrastructure/config`.
- **`@Value` is only acceptable** for isolated infrastructure values or native Spring properties, **when a dedicated class would bring no real gain in cohesion or testability**.

---

# Hexagonal architecture and abstractions

Hexagonal architecture is to be applied **pragmatically, not ceremonially**.

- **Domain isolation.** No class in `**/domain/**` depends on `**/application/**`, `**/infrastructure/**`, a framework, a technology or an external system. The dependency always points inwards (`infrastructure → application → domain`); domains depend on `shared`, never the reverse. What a repository port **returns or receives is a domain contract**: projections, filters and query value objects live in `<domain>/domain/repository/projection`, never in `application/dto`. *Verifiable:* no `import` of `.application.`/`.infrastructure.` inside `src/main/java/**/domain/**` (the build must keep that at zero). **The rule is about production code.** A **co-located integration test** in a `domain` package may import the `application` service it exercises - precisely the service that writes through the repository under test (e.g. `DuplicateExclusionRepositoryIntegrationTest`, `MovementSummaryQueryIntegrationTest`). That is **not** a dependency inversion: the published artefact still has an isolated `domain`.
- **Ports and adapters at the real boundaries.** Adapters for external I/O (ffmpeg/exiftool/mediainfo, HTTP, filesystem, mail, native glue) live **only** in `infrastructure`. Domain support that unavoidably crosses the framework boundary (e.g. `ClockHolder`, the static bridge for the `@PrePersist`/`@PreUpdate` callbacks of entities, which receive no injection) lives in the domain (`shared/domain`), not in `application`.
- **Abstraction only where it pays.** Create a port/interface when it isolates a real boundary - an external system, a technology that may change, or a concrete testability gain. Do **not** create abstraction as ritual: an interface with a single implementer that merely wraps the framework, with no variation point and no test value, is ceremony - avoid it.
- **Conscious pragmatic exceptions.** JPA entities (`@Entity`) **are** the domain model and Spring Data repositories (`extends JpaRepository`) **are** the ports - they live in the `domain` even while carrying technology annotations. We do not separate a POJO model from the JPA entities, nor create an adapter just to wrap Spring Data: the mapping boilerplate does not pay for itself in an application (unlike a complex domain library). It is an explicit decision - the isolation of the first item applies to dependencies **between project classes**; JPA/Spring inside the `domain` is the accepted pragmatic boundary.
- **Narrow exception: a custom JDBC repository read by `application`.** The rule above sends the custom JDBC repository (a concrete `@Repository` class over `NamedParameterJdbcTemplate`, with no Spring Data interface) to `<domain>/infrastructure/persistence`; the direction rule forbids `application` from knowing `infrastructure`. Together, the two can only be satisfied by creating a single-implementer interface that merely wraps the `JdbcTemplate` - precisely the ceremony the previous item refuses. **It is settled: `application` may import a custom JDBC repository of this project**, just as it already consumes the Spring Data ports that live in the `domain`. It is the same concept - a persistence boundary - implemented directly instead of behind an interface, and it is what the code does in every existing case.
  The exception is **persistence only**, and does **not** open `application` to `infrastructure` in general. **Still invisible** to `application`, among others: `infrastructure/rest` and `infrastructure/web` controllers, REST/HTTP clients, ProcessRunners, filesystem and native glue (FFM/kernel32), external-service adapters, and any framework detail that is not a persistence boundary. For those the direction `infrastructure → application → domain` holds undiminished, and the port remains the way through.

---

# Single responsibility

Each class must have one predominant responsibility. When distinct responsibilities appear, prefer extracting methods, components or new classes. Avoid classes that concentrate persistence, cache, integration, logging and rules all at once.

**The name reflects the responsibility, not the feature:**

- **The class name reflects the real, broadest responsibility - never one specific feature it happens to serve.** A general/shared class used by several screens does not take the prefix of one of them. E.g. the endpoint that delivers media detail/content to the lightbox (used by timeline, map, files, duplicates, quarantine) is `MediaContent*`, **not** `TimelineMedia*` - a feature prefix makes it look like it belongs to that feature. If a feature name has stopped describing what the class does (because it grew to serve others), **rename it**.
- **Shared/cross-feature logic does not live inside a feature class.** Utilities consumed by more than one feature (e.g. media streaming - range/content-type/safe name) live in a neutral class of their own responsibility (e.g. `MediaContentService`), **not** hidden inside a feature service (e.g. `TimelineService`) just because they appeared there first. A feature class never accumulates general utilities other features also use - that is cross-feature coupling in disguise.

---

# Persistence

- **A migration that changes the shape of data carries the data with it.** Creating a column is additive and demands nothing; but **renaming, changing the type, splitting, merging, moving to another table or removing** a column or table obliges the migration to **transport the existing data** in the same file - `UPDATE`/`INSERT ... SELECT` before the `DROP`, never the DDL alone. *Reason:* the application is installed by people whose database is already populated - years of catalogue, perceptual hashes that cost hours, resolved locations. A migration that only touches the structure passes cleanly on an empty test database and erases the work of whoever uses the product, with no error and no warning. The empty database is the rare case; the populated one is the normal one.
  This also applies to travelling through an old backup: it is the migration that knows how yesterday's data becomes today's, and without that transport no restore across versions is possible.
- **Never `@Lob` on a `String`:** `TEXT` columns mapped with `@Lob` are read as a Large Object and break outside a transaction (a 500 error in auto-commit). Leave `String` without `@Lob`.
- **Data access only through the repository layer:** services and components do **not** touch `JdbcTemplate`/`NamedParameterJdbcTemplate` or the `EntityManager` directly. This applies to bulk operations too: the native query goes in as `@Modifying(nativeQuery = true)` on a Spring Data repository, or as a method of a custom `@Repository` over `NamedParameterJdbcTemplate` when the set-based/streaming pattern justifies avoiding the JPA session. The component keeps only the orchestration (parsing, progress, transaction).
- **A repository lives in the right layer of its domain:** the **Spring Data interfaces** (`extends JpaRepository`/`Repository`) are **ports** and live in `<domain>/domain/repository` (with `domain/repository/projection` for the projections they return). The **custom JDBC repositories** (`@Repository` on a concrete class, with no Spring Data interface) are **adapters** and live in `<domain>/infrastructure/persistence`. **There is no central repository package.** A **cross-feature** repository (used by more than one domain) lives in the domain that **owns the entity** it manages - ports over kernel entities live in `shared/domain/repository`. The scan covers the whole application (`@EnableJpaRepositories(basePackageClasses = NimbusFileManagerApplication.class)`), so there is no need to register each subpackage.
- **Path-prefix matching with `LIKE` (Windows/PostgreSQL/HQL):** when filtering "descendants of a folder" with `LIKE`, in PostgreSQL the `\` is the **default `LIKE` escape** and file names contain `_`/`%` (wildcards) - a naive pattern `like concat(:folder, :sep, '%')` **fails for Windows paths** (it only matches by accident at a drive root, `D:\`). Build the pattern with `PathUtils.descendantLikePattern(folder, separator)` (which guarantees a trailing separator and escapes `\ % _`) and use `like :pattern escape '\'` - in **HQL** the backslash of a bound parameter is treated as **literal**, so the explicit `escape '\'` is mandatory (unlike native SQL). **Validate through Hibernate** (a Testcontainers integration test inserting paths with backslashes as data - it runs on the Linux CI, since they are just strings); never rely on a raw JDBC probe alone, which uses the native `LIKE` and masks HQL's behaviour, nor on tests that use only `/` (they do not cover Windows).

---

# A clean clone runs

The whole project assumes that whoever arrived **has just cloned it**, on a machine where nothing was prepared by hand: no ffmpeg, no PostgreSQL, no tools folder, no workspace, no environment variable. In that state, **the suite runs and the application starts** - downloading whatever is missing during the run itself. It is the same promise as the installer: copy and open.

What that requires:

- **No manual prerequisites.** If a feature needs an external binary, the application is what fetches it (as ffmpeg and the embedded PostgreSQL already do), not a README step someone has to remember to run.
- **Every folder is created on demand**, at first use. No execution path assumes a pre-existing directory.
- **A test that depends on an external binary skips itself** (`@EnabledIf`) instead of failing. Failing because of a missing external dependency turns "I just cloned it" into a red build, and teaches people to ignore red. The CI installs what it needs and, there, those tests really run.
- **No path depends on an artefact that exists only on the developer's machine.** If a test passes locally because a folder was downloaded months ago, it is not testing what it appears to - that is how the binary lookup came to be broken in the packaged application without anyone noticing.
- **Writes go to the workspace**, never inside the installation: an installed program may live in a read-only folder, and a downloaded artefact is user data, not part of the program.

*Reason:* the product is being distributed. "It works here" is a statement about one person's machine; "it works on a clean clone" is a statement about the product - and it is the only one that matters to whoever installs it.

---

# File handling

- **Physical files only:** never follow a symlink, junction or `.lnk` shortcut. Use `PhysicalFilePolicy.isProcessable`; never `FileVisitOption.FOLLOW_LINKS`.
- **Centralised safe move:** every movement of a **user's** file goes through `SecureFileMove` (SHA-256 baseline + byte-by-byte verification + rollback) - this covers organization, dedup and undos. Never `Files.move` directly on a user file.
- **Legitimate exception:** internal/regenerable artefacts that are **not** user media may use `Files.move` directly - for example moving the temporary file of a dataset download to its destination, or a generated thumbnail to the cache. The strong guarantee (hash + rollback) exists for the user's irreplaceable data, not for artefacts the system regenerates.