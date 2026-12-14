> **English translation of [`rules/versionamento-e-readme.md`](../versionamento-e-readme.md).** The pt-BR original is normative: where the two
> disagree, the original wins. Kept in step by `AgentsTranslationTest`: update both in the same commit, and
> refresh the marker below with the hash the test reports.

<!-- agents-sha256: 84b381932115ed725cac102c83ab0a32d855c628c243b46486f9666d7f8b50fe -->

# Versioning

The version lives in `pom.xml` `<version>`, in the format **`MAJOR.MINOR.PATCH.BUILD`**. Classification considers the **impact on the user**, not the number of files modified:

- **MAJOR** - an incompatible change or a deep architectural one. Increments MAJOR, zeroes MINOR and PATCH, increments BUILD.
- **MINOR** - a new compatible feature. Increments MINOR, zeroes PATCH, increments BUILD.
- **PATCH** - a bug fix or a small improvement. Increments PATCH and BUILD.
- **BUILD** - an ever-increasing historical counter. A refactor, test, internal doc or config with no change in public behaviour raises **only the BUILD**.

When and how to apply it:

- Change the version **once per task**, **only after** the implementation is finished and reviewed, and only if there was a real change in the repository - never for pure analysis or diagnosis.
- Run the applicable tests **first**; if they fail because of the change, **do not** increment. If the environment does not allow running the tests, say so and still increment if the implementation is finished and reviewed.
- On finishing, report: the previous version, the new version, and the reason for the classification.

---

# README

The README represents the **current state** of the project - it is where metrics, coverage, version, features, stack and requirements live. Always update it when features, public architecture, stack, requirements or coverage change.

Coverage: at the end of every build that runs the full suite (`mvn test`/`verify`), update the README quality block with the `QualitySummary` values (test count and JaCoCo metrics). Do not leave the numbers stale - they are the public quality reference and must reflect the last clean local build.

**No date on a recurring metric.** Metric blocks that are redone on every build (coverage, test count, mutation score/PIT) **carry no date** - label them "last run" / "most recent run", never "generated on `<date>`". A date stamped on a recurring metric becomes debt immediately: it ages on the next build and suggests staleness even when the numbers are current. **Exception - dates of a unique historical event** (when something happened, rather than a state that repeats: e.g. the migration squash "on 2026-07-12") **remain**, since they record a one-off fact, not a metric.