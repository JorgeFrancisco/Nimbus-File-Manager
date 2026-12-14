> **English translation of [`rules/testes.md`](../testes.md).** The pt-BR original is normative: where the two
> disagree, the original wins. Kept in step by `AgentsTranslationTest`: update both in the same commit, and
> refresh the marker below with the hash the test reports.

<!-- agents-sha256: 137da107373edb1c215d6b1a0ddd2c54c51796f4165b6890bcd0e98858990224 -->

# Tests

- **Base rule:** every new feature or change comes with a test (unit; and integration when a database, HTTP or an external process is involved). No change may lower coverage.
- Every new conditional exercises the **positive, negative and boundary** paths.
- Tests validate **observable behaviour**. Never write a test purely to raise a coverage percentage.
- **A test path that goes through normalisation is absolute and real (`@TempDir`).** When the code under test calls `toAbsolutePath()`/`normalize()` (or compares a `Path` against what the service returns), the test **may not** build the path from a Windows drive literal (`Path.of("D:", "library")`, `"D:\\trash"`): on the **Linux CI** that is a *relative* single-segment path, which normalisation prefixes with the runner's working directory - the test passes on Windows and breaks on CI. Use `@TempDir` (a method or `@BeforeEach` parameter) and derive everything from it with `resolve`: being genuinely absolute, normalisation is the identity and the assertion holds on both operating systems. A drive-letter literal is only acceptable when the path **does not** go through normalisation - when it is merely passed along (an opaque `String`/`Path`) or matched with `eq(...)` against the same object.

## Legitimate coverage exclusions

Classes outside the measurement (configured in `pom.xml` and mirrored in the Sonar exclusions), because they are not meaningfully unit-testable - they are covered by integration tests or manual verification:

- `NimbusFileManagerApplication` (bootstrap) and `**/infrastructure/config/**` (Spring wiring).
- `**/domain/model/**`, `**/dto/**` and `**/application/constants/**` (data with no logic - entities, DTOs and domain constant holders).
- `**/repository/**` and `**/*Repository` (data-access contracts).
- `**/*ProcessRunner` (external process glue: ffmpeg/exiftool/mediainfo).
- `**/GeoBoundariesSource` (the HTTP adapter that downloads the geographic dataset) and `**/windows/**` (native FFM/kernel32 glue, Windows only).
- `**/infrastructure/desktop/**` (AWT tray glue: `SystemTray`/`TrayIcon`/`PopupMenu` and the hand-off to `explorer.exe` - there is no tray on the headless CI, where every call is a no-op, and what it does on a desktop is only visible on one).

Real logic **never** lives in those excluded classes - it lives in the service that uses them, which is tested. The numeric coverage targets and the current state live in the README.

**Out of the metric is not out of proof.** Repositories leave JaCoCo because a percentage says nothing about them, not because what they declare matters less - what they declare is a contract, and the next section is how it is proved.

## Repository query coverage

Every query the application defines in a repository has executable integration coverage against the real supported database - today, PostgreSQL.

The goal is **not** one test method per repository method. It is that **every data-access contract the application declares is actually executed and proved against PostgreSQL**. One integration class, a parameterised test or a matrix may cover several methods, as long as which contracts end up covered is plain to see.

What counts as proof is the whole path: real repository → Spring Data/Hibernate → real query → PostgreSQL → real result or effect → an assertion about the contract.

What does **not** count on its own: a service test with the repository mocked; `mvn compile`; `mvn test-compile`; the `ApplicationContext` having started; reflection checking a signature; and a query that returned an empty list when the point was to prove the projection. All of those may exist and stay useful - none of them replaces repository coverage.

- **What the rule reaches:** `@Query` JPQL, native queries, constructor projections, interface/record/DTO projections, `@Modifying`, derived queries the application uses, custom JDBC repository methods, and any query whose semantics the product defines - lifecycle, `content_revision`, path/location, filesystem identity, ownership, temporal cutoffs, and pagination/ordering when they are part of the contract.
- **The proof executes the real repository method.** Mocking the repository, compiling production or tests, or starting the context does not satisfy this rule.
- **Repository mocks remain correct** in unit tests of the consumers - and never count as query coverage. The two layers answer different questions: the unit test, the consumer's behaviour; the integration test, the persistence contract.
- **A projection is proved with a row.** Coverage of a projection query returns at least one row, so that Hibernate actually materialises the record/DTO. A fixture that makes the query come back empty proves nothing about projection compatibility - that is exactly how six incompatible constructors went unnoticed.
- **A parameter is exercised with a value that decides.** Where inclusiveness, exclusiveness, ordering, pagination, lifecycle, revision, time, path or identity change the answer, the boundary is covered.
- **`@Modifying` proves the state.** When the change is the contract, the test asserts what was left persisted, not only the row count returned.
- **A count and a selection of one population agree.** Where a `count…` and a `find…` stand for the same set, the proof states that both answer the same thing - a screen cannot count one population and work on another.
- **A derived query is not exempt** because Spring implements it: if the application depends on the property path, the parameter type, the ordering or the lifecycle filter, the real method is executed.
- **The proof is of the contract**, not of how Hibernate or Spring Data work: a test that only reproduces the framework, with no Nimbus semantics of its own, is not written.
- **Change the model and the query and its proof are revised in the same work.** It holds for a new method and for a change to a query, a signature, a projection, an **entity field type**, a parameter type, a return type or a relevant mapping. It is the rule that was missing when `LocalDateTime` became `Instant` and the old projection went on compiling: the consumers' tests stayed green, and the incompatibility only surfaced much later, at bootstrap. The same holds for `String path` → `CatalogFileLocation`, `fileKey` → location identity, `publicId` → a specific identity, and content → `contentRevision`.

## The coverage ratchet

Coverage **never regresses**: the quality block of the README records the **current floor** of the five JaCoCo metrics (instruction, branch, line, method, class), and no task may close below it. The numbers live in the README - this document fixes only the policy, because the floor moves with every advance and a metric does not belong in a permanent document.

How to operate the ratchet:

- **Before closing**, run the full suite and compare the five metrics with the README floor. Below any of them → the task **is not done**; cover what was lost before delivering.
- **Went up?** Update the floor in the README to the new values, in the same commit. That is what makes the ratchet advance - an outdated floor allows regression for free.
- **The floor is a floor, not a target.** The README also records the **goal** being pursued; reaching it promotes the goal to floor and a new goal is set.

### The measurement varies between runs

Two consecutive runs of the same suite, without a line changed, give different numbers - observed at up to **0.16 point** on branch and ~0.03 on the others. The cause is from the project itself: `src/test/resources/junit-platform.properties` runs test classes concurrently, and which branches of shared code get exercised changes from run to run - a cache that now populates and now hits, a contention path, a timeout that now fires.

**A test that skips itself is a different thing, and does not belong in that account.** A test that skips for lack of ffmpeg or of the PostgreSQL tools does not make the measurement vary: it makes the measurement stop being valid, and what to do about it is in the section below.

How to operate in the face of that:

- A metric **a few hundredths** below the floor is not, by itself, a regression. Before writing a test chasing the number, **check whether the new code has an uncovered part** (the JaCoCo report per class/method). If it does not, it is noise: **remeasure** instead of inventing a test.
- A drop that **repeats** between runs, or that points at a new class/method with no coverage, is a real regression and the rule above applies.
- **Do not lower the floor** because of oscillation, and **do not round** the decimal place: the drop may be real, and a coarser ruler would hide exactly what the ratchet exists to catch.
- Always measure with `clean` and with the complete main tree; comparing numbers taken under different conditions produces a wrong conclusion.

### A measurement is only valid with a complete environment

A JaCoCo measurement serves as a baseline, as a comparison against the floor, as proof of regression or as a number for the README **only when every environment-dependent integration test applicable to the current platform actually ran**.

Before comparing any percentage, **read the list of skipped tests and the reason for each**. There are two natures, and only one is acceptable:

- **Skip expected by platform** - `@EnabledOnOs`, symlinks and POSIX permissions on Windows, Windows-only native glue on the Linux CI. The test is inapplicable there and is genuinely exercised on the other supported OS. It **does not invalidate** the measurement.
- **Skip from a missing prerequisite** - a tool or dataset the product itself manages and that should be installed: PostgreSQL tools (`pg_dump`, `pg_restore`), ffmpeg/ffprobe, the boundary dataset, any binary the application downloads on demand. It **invalidates** the measurement.

Faced with a skip of the second nature:

1. **do not compare** the percentages with the floor or with a previous measurement;
2. identify the missing prerequisite;
3. restore the environment;
4. run the complete suite again;
5. only then assess regression.

*Reason:* the percentage is global, so an entire class that skips itself removes from the numerator everything it covered - without failing, without warning, and with the suite finishing faster. Coverage obtained that way is neither an improvement nor a regression: it is the measurement of a different set of tests. That is exactly what happened when the workspace was deleted for a clean-install test - the PostgreSQL tools went with it, the whole `CatalogBackupIntegrationTest` began skipping, and coverage fell without a line of production having changed.

The converse holds too: **a faster suite or higher coverage obtained by silently skipping integration tests is not a gain**, and a floor recorded from such a measurement starts demanding less than it used to.

### Recalculating the floor

A large feature brings paths **no honest test reaches** - an I/O `catch` that requires the operating system to deny something, a guard that only fires on a race, a `continue`/`break` the compiler only reaches through an impossible condition. Since the floor is a percentage over the whole project, that code **drags the metric down without anything having regressed**. In that case - and **only** in that case - the floor may be rewritten below the previous one.

It is not a shortcut, and the order matters:

1. **First harvest what is honest, anywhere in the project.** The metric is global, so a legitimate gap in old code pays for an unreachable path in the new code - and the search is not limited to what the task touched. Recalculating before that sweep is loosening the ruler with work still to do.
2. **Classify what remains, line by line.** A target reachable by a test that asserts observable behaviour is not residue, it is work. Confirm in the JaCoCo report that the line really is unreachable before accepting it: a line marked as missed may be a jump the compiler routes elsewhere, in which case the "missing test" would move nothing.
3. **Record the nature of the residue in the README** - how many lines and of what kind - and not just the new numbers. A lower floor without that accounting is indistinguishable from a regression.
4. **Write down the measured values** from a clean build, in the same commit.

A metric that **went up** raises the floor with it, always: recalculating is not a synonym for lowering all five.

The base rule still holds - an artificial test is **never** written to move a percentage. If the only way to hold the floor is to instantiate a private constructor by reflection or exercise a getter, the right answer is to recalculate and declare the residue.

### Unreachable code and `@CoverageGenerated`

Code that **no honest test reaches** may leave the measurement, annotated with `@CoverageGenerated("reason")` (in `shared/application`). The name carries "Generated" because that is the only hook JaCoCo offers - it filters members annotated with an annotation whose simple name contains `Generated` and whose retention is `CLASS`/`RUNTIME`, the same mechanism as `lombok.Generated`. Nothing there is generated.

**It fits two cases, and the reason goes in the argument:** framework wiring that exists only so the container can build the object (an `@Autowired` constructor that merely forwards to another one the test calls directly), and an I/O failure path that requires the operating system to deny something - permission, an unreadable volume, a handle that dies mid-scan.

**It does not fit** one-line delegation, a branch that is merely laborious to set up, nor anything a restructuring would make reachable. Between annotating and restructuring, **restructure**: chasing coverage has already found an unreachable `return` and a redundant guard in this project, and deleting those was worth more than hiding them. The annotation also **does not reach a block** - a `catch` or an `if` only leaves the measurement if the whole method does, which would hide the covered path along with it; in those cases either the path becomes reachable, or it stays as declared residue.

The ratchet **does not** authorise a shortcut: it still holds that a test validates observable behaviour and that **a test is never written just to move a percentage** (see the base rule above). If the only way to raise a metric is an artificial test - instantiating a private constructor by reflection, exercising a getter, asserting the obvious - the right answer is to **leave the metric where it is** and record why, not to invent a test. Legitimately unreachable code (an OS-dependent I/O error path, an anti-instantiation guard, an override required by a contract but never called) is accepted residue, not debt.