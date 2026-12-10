# Agent Context — json-iterator (main)

Context for working on the published line of `json-iterator`. Read this before
nontrivial changes: it records decisions, closed doors, and correctness landmines that
are expensive to rediscover, and that the code alone does not explain.

## Build, release and dependency verification

- Releases are automated: conventional commits → release-please (`always-bump-patch`,
  no `v` prefix in tags) → publish. Don't hand-edit versions or `CHANGELOG.md`.

Build and test with `./gradlew check`. Dependencies resolve from GitHub Packages, so a
`savaGithubPackagesUsername` / `savaGithubPackagesPassword` pair is needed in
`~/.gradle/gradle.properties` (see `README.md`).

Before changing a dependency, a plugin pin or the verification policy, or building
against an unpublished sava-build, read `gradle/verification/README.md`. Its rules:

- Run a dependency or policy change through both builds, the root and `-p jmh`, with
  `--no-configuration-cache` (a reused entry resolves nothing), and after a policy edit
  run `verificationKeyStatus` too.
- After a write run from `-p jmh`, re-create the keyring link.
- A key a trim dropped comes back from git history, never from a write run.
- After a trim re-run both builds from an empty `GRADLE_USER_HOME`.
- No IDE sync is owed after a policy change, and a session does not ask for one; one
  that removes or narrows an IDE-only entry or the Kotlin rule, moves the jmh plugin's
  pins without its sources jar's, changes the sources entry of a module whose key must
  not vouch, or bumps the wrapper says so in its report.
- The `savaBuildLocalRepo` property goes in `~/.gradle/gradle.properties` or on the CLI
  (`-PsavaBuildLocalRepo`), never in `settings.gradle.kts`; every command run with it passes
  `--dependency-verification lenient`, which never goes in a `gradle.properties`, and
  `0.0.0-test` never gets trust in the policy.
- A sava-build bump moves the `plugins {}` block in `settings.gradle.kts` *and* the
  `feature.jmh` version in `jmh/build.gradle.kts`.

## Correctness landmines

Every one of these has bitten this codebase. The silent-wrong-answer bugs cluster in the
per-byte and per-word scanning paths — the published 21.0.12 multibyte corruption,
base64 escape misdecoding, and `handleEscapes` stripping escapes without decoding them
on the chars path. A scan-path change that passes a smoke test can still be badly wrong.

- **The police for any scan-path change** are the position-sweep tests:
  `test_escape_positions_across_vector_widths` and `test_long_utf8_strings`
  (`TestString`), `testDecodeBase64Robustness` (`TestString`), and
  `test_skip_until_tricky_field_names` (`TestObject`). They walk stops across every
  offset in a window rather than testing one happy path. If you touch string scanning,
  escape decoding, base64, or `skipUntil`, these are the tests that will catch you —
  and if you add a new scan path, it needs a sweep of its own.
- **The heavier police are the differential fuzz targets** — `fuzzJson` (byte vs char
  sourced iterators must produce identical event streams or both reject), `fuzzDouble`
  and `fuzzNumber` (JDK bit-equality oracles), `fuzzInstant`. Run the relevant one for
  a few minutes after any scan or parse change:
  `./gradlew :json-iterator:fuzzJson -PmaxFuzzTime=120`. The harness contract is
  strict — `JsonException` (plus `DateTimeException` for instants, and
  `NumberFormatException` from the `BigDecimal` and `BigInteger` readers) is the only
  accepted rejection on any source, so crash-class regressions (bounds faults, stale
  reads past `tail`) surface as findings, not noise. Every finding becomes **two**
  artifacts: the minimized input promoted into the seed corpus
  (`src/test/resources/fuzz/<target>/regression-*`) *and* a named regression unit test
  asserting the fixed behavior. Before registering a target, or promoting, adopting or
  minimizing seeds, read the README beside the corpus dirs and sava-build's HARDENING.md
  ("Fuzzing"); adopt the local corpus for a finding worth keeping, not as corpus hygiene.
- **A long campaign writes to a file, and a fuzzer that stopped printing may be
  frozen, not finished.** Never route fuzz output through `tee`, a pager, or a
  filtering pipe whose consumer can die mid-run: the next libFuzzer write then blocks
  forever with the JVM parked `RUNNABLE` in `startLibFuzzer`. Diagnose by **CPU
  delta**, not thread state. A killed campaign dumps each in-flight input as a
  `crash-<hash>` artifact; replay them against the harness before treating any as a
  crash.
- **A finding that can't be fixed yet still gets its regression test — a failing
  one, committed `@Disabled`** with the finding's identifier as the reason. Never
  assert the buggy value to keep the suite green. Un-ignore when the fix lands.
- **The only *external* oracle is `TestJsonTestSuite`** — nst/JSONTestSuite's 318
  parsing cases, vendored at a fixed commit under `src/test/resources/jsontestsuite/`.
  Everything else that checks parsing here is self-differential (byte source vs char
  source), which by construction cannot see a bug both sources share. Provenance and
  the argument behind every divergence live in the README beside the corpus — **don't
  restate them here, and don't flip a row without writing one**: two tests exist
  specifically to stop that (`test_every_divergence_carries_its_argument` and
  `test_leniency_is_confined_to_the_argued_families`). **Read values, don't scan
  them**: a conformance driver that skips or scans measures itself. Adding a case is
  not free the way a unit test is: the class matches `targetTests`, so every case
  re-runs once per mutant.
- **A malformed UTF-8 sequence moves the end of a string, not just its value.**
  The multibyte decoders once masked the bytes after a lead with `0x3F` without
  checking they were continuation bytes, so `0xC2` sitting before a closing quote
  absorbed the quote and the scan resynchronised on a later one, on the read path
  *and* the skip path, with no error. Treat continuation validation as a structural
  bound rather than a strictness policy — it is what decides where the cursor lands.
  `readString` is held to the JDK's strict decoder by
  `TestMultiByteScanEdges.test_utf8_acceptance_matches_the_jdk_decoder`, which varies
  **each byte position independently**.
- **When a harness skips a comparison, write down what is unchecked there** — that
  note is the difference between a known gap and a blind one. `fuzzJson`'s non-UTF-8
  space was a blind spot by construction: the harness ran the byte path as
  parses-or-rejects only, and a silent mis-parse is not a crash.
- Multibyte lead bytes are **negative** as signed `byte`s, and `0x80` appears
  mid-character in ordinary text — neither is a safe sentinel.
- **Never index a lookup table with a raw source value.** A signed byte is negative on
  multibyte content and a char exceeds any byte-sized table, so `TABLE[c]` faults with
  the wrong exception class instead of rejecting. One fuzzing session found this in
  three separate tables (digit resolution, `VALUE_TYPES`, `JHex`). The safe shapes
  are range-checked arithmetic (`BaseJsonIterator.intDigit`), a guarded accessor
  (`ValueType.of`), and an index limited before the read, as in `JIUtil`'s escape
  tables (`Math.min(c, 0xFF)`, or only after `c < 0x20`) — use one of those, and
  don't add another table without measuring it.
- Surrogate pairs arrive as two separate `\u` escapes and must be validated as a pair.
- `javac` processes `\u` escapes **inside comments** — a `\u` in a comment can break the
  build or, worse, change a string literal's meaning.

## Settled design decisions — don't re-propose without new evidence

**`escapeJson` sizes its output first, with a clamped lookup table, and then
expands the text inside that one buffer (2026-12-01).** It was chosen from 13
versions, compared with the previous one under selection rules that left mutation
results out. They were written before measuring, except for two added after a
pilot: an input is rerun at most once per stage, and a result that is still noisy
after that can't rule a version out. The rules put the eight-byte version below
first; the maintainer chose this one because that one brings more code and more
risk. Time against the previous version, from 10 forks run twice in opposite
orders, with every fork first escaping a mix of text: nothing to escape −51%, one
escape in a 22-character string −48%, 7 escapes in 512 characters −23%, generated
JSON cut off at 2,048 characters −19% and at 65,536 −16%, 2,048 characters cut
from Twitter JSON −5%, 16,384 characters cut from Twitter JSON that was already
escaped −25%, and all of a Twitter document's string values mixed with samples of
the other kinds of text −24% (−16% with only the values that need escaping).
Except where nothing needs escaping and neither version allocates, it
allocates 1% to 56% less on these inputs. Measured on one Apple Silicon Mac with
JDK 27 and ZGC; **x86 was not measured**, and a string made only of control
characters has no reliable result. `EscapeBench.charsNoGuards` is the previous
version and `EscapeBench.current` is this one, so that pair repeats part of the
comparison.

- **Why this table and not the one rejected on 2026-07-25:** that one tested
  `c < SPECIAL.length && SPECIAL[c]` and was 8–9% slower than three comparisons on
  realistic mixed-case text. Any new proposal needs a measurement on a realistic alphabet
  (`mixed_long`), not just `clean_long`.
- **The eight-byte version was turned down** for its size and risk: it adds 138 lines
  of code to the previous version where this one adds 43. Reconsider it only if
  escaping long strings, especially JSON, becomes a main use.
- Their measurements, and those of the other versions turned down, are in
  `jmh/README.md`; read them before proposing another version.

**Rejecting unescaped control characters was measured and declined (2026-08-16).**
RFC 8259 §7 requires U+0000–U+001F inside a string to be escaped and this parser
accepts them raw. It costs ~4% where it lands, the per-byte tail loop that short field
names spend their time in, and the benefit is close to nil: the identical `String` is
reachable through the legal `\n` escape. Don't re-propose it as a security measure;
re-propose only with a workload where field names are not the dominant read, after
reading `lenient-unescaped-control` in
`json-iterator/src/test/resources/jsontestsuite/README.md`.

**The dependency-analysis plugin is deliberately not declared (2026-11-20).** Here its
check could only ever read the `testModuleInfo` block: the main module requires nothing
and the library publishes no dependencies, so the worst it catches is a stale test
`requires`, or a missing one the code reaches through another (`org.junit.jupiter.params`
re-exports the JUnit API), neither of which any consumer sees. Declaring it, even on demand, kept eleven signing
keys trusted for that one run and made every policy change owe a third run. Re-declare
it only once the main module has `requires` worth checking;
`gradle/verification/README.md` says how to restore its keys.

**Library javadoc never names downstream consumers.** This is a core library; its
public docs must not reference consumer projects or their types (a `JupiterPrice`,
a sava RPC parser) — users of this library don't know or care about its other
consumers, and such references rot silently when the consumer changes. Javadoc
examples use generic placeholder types (`Entry::parse`,
`KEY_PARSER`). The one place consumer names belong is `jmh/README.md`'s migration
notes, where sava/idl-src-gen are the measured subjects.

**The known consumers are not the only consumers.** This library is published to
Maven Central; unknown users exist. The local repos (sava, idl-src-gen, idl-clients,
…) are a survey sample that informs API priorities — they are not an inventory of
usage. "No local consumer calls this" justifies a deprecation cycle, never an
outright removal or a silent behavior change; and workload assumptions measured from
local consumers (all-`byte[]` input, field-name lengths, dispatch widths) are
defaults to optimize for, not invariants to depend on for correctness.

Removing deprecated surface follows the same doctrine, as a procedure: a
`@Deprecated(forRemoval = true)` marker must ride at least one published release,
and removal is cleared per member by re-running the consumer sweep — grep every
jsoniter-importing `.java` file under `~/src` (skip `forks/`, build output, and dead
code like idl-clients-drift), then weight each hit by its repo's last commit date.
Zero hits or dormant-only hits (repos untouched for a year or more) clear removal;
any actively-committed consumer blocks it until those call sites migrate. Do not
trust a stale survey — the sweep is cheap, repo activity changes, and the hit list
rots faster than this file is edited.

**`FieldMatcher` fields sit directly above the predicate that consumes them**, not at
the top of the class with the other static fields. The matcher's declaration order
defines the `case` indices of the switch that dispatches on it — that coupling is
positional and silent, so the two must be readable (and reviewable) as one unit.
This deliberately overrides the fields-first class layout convention; it applies to
migration examples in these docs and to consumer parsers written from them.

**Dispatch API verdicts** live in `jmh/README.md`'s decision table; read it before
touching the dispatch APIs. The char `fieldEquals` **chain is deliberately not
deprecated** — it is the fastest option below roughly 8–10 names. Don't "modernize"
small enums onto the matcher for performance; there isn't any.

**Docs carry current state only.** When a surface is removed, delete its
documentation — decision-table rows, migration examples, standing-task mentions —
rather than annotating it as removed; git history is the archive. The exception is a
rationale that still justifies something present (e.g. a PIT acceptance reason for a
baseline entry, or why an API deliberately does not exist).

**Data source: feed `byte[]`.** The cost of feeding a `String` is a *UTF-8 encode*,
not a copy: `parse(String)` routes through `String.getBytes()`, so don't build the
String; `parse(String)` is a convenience for tests and the REPL. Before changing a
source path, read `jmh/README.md`'s data source decision table. Easy to get backwards:

- **Iterator reuse buys nothing at document scale.** `reset()` is worth reaching for
  only at high rates of *small* documents.
- **If you already hold a `String`, feed `toCharArray()`, not `byte[]`** — unless the
  content is known pure ASCII. **Never repeat "narrow to bytes once" as general
  advice.**
- **There is no incremental parse, and the stream source's cost is GC, not latency.**
  Judge the stream API by `gc.alloc.rate.norm`, not by the score.

**Three features were reviewed for promotion in 2026-07 and rejected on the merits.**
They exist, fully implemented, on the `vectorize-archive` tag. Don't resurrect them
without consumer demand that didn't exist then:

- *`IndexedJsonIterator`* (simdjson-style structural pre-index) fails **structurally**
  with a scalar backend: scalar stage-1 classification of every byte is slower than the
  plain iterator's SWAR skips (14.3 ms vs 2.3 ms on a 4.7 MiB document), so any
  single-pass workload — which is all of them — loses before reading a value. Only
  parse-once-query-many would win, and no consumer has that shape.
- *`at()`* is a per-call-allocating alias for a `skipUntil` chain.
- *Minify* serves an audience this library doesn't have.

## Closed doors on vectorization

These are **workload-structural** — no wider vector hardware and no future JDK reopens
them. They are conclusions, not open questions:

- **Never vectorize the `char[]`-source paths.** Not because vector code loses there —
  it wins. The path has no users: every surveyed consumer feeds `byte[]`. So the trade
  is complexity and scan-path correctness risk (the silent-corruption bugs above all
  live in exactly this kind of code) bought with speedup that no consumer executes. And
  the door stays shut even if a `char[]` consumer appears: 16-bit lanes hold half as
  many elements, so a vectorized char path is permanently capped near half the byte
  path's throughput. The measured scalar char tax is already 8% (twitter) to 18%
  (solana) — `SourceBench` — and vectorizing cannot close a gap it inherits. Recorded
  so it isn't re-proposed on the assumption it was never tried: the vector base64
  narrowing on the chars path measured a real 3–6% end-to-end win, and was reverted
  anyway.
- **Never vectorize field-name scanning.** Surveyed names average 12.5 bytes and top out
  around 34; a 32-byte SWAR prefix covers essentially all of them before a vector chunk
  would engage.
- **Never vectorize dispatch comparison.** `FieldMatcher.match` is two word loads and a
  mix. Chains win below ~8–10 names and the hash wins above; no regime leaves room for a
  vector compare of ≤34-byte names.

Everything else vector-related is **research, and it does not live on `main`.** The
`vector-lab` branch holds the kernels and benches (its library sources are byte-identical
to main by invariant, and its charter is `VECTOR-LAB.md`, a file that exists only on that
branch — this `AGENTS.md` is common to both); the retired long-lived fork is the
`vectorize-archive` tag. If you want to land a vector optimization here, the process is:
prove the kernel on
`vector-lab`, then cut a **short-lived branch off `main`**, wire it in, and judge it with
the full suite. Kernel wins do not survive integration automatically — the string-scan
hybrid won 18–38% at kernel level on exactly the string lengths this library sees, then
lost 7–16% across the board once integrated, and that branch was deleted.

## Verification & the mutation ratchet

The process is sava-build's, and the installed plugin is its authority:
`./gradlew :json-iterator:hardeningHelp` lists the task and property surface the
resolved version actually has. **Do not restate it here** — a copy goes stale at the
next bump.

The block below is copied from the installed sava-build 21.8.12
`hardeningAgentTemplate`; the version here is the staleness signal, so move it only after
diffing the printed block. Its delimiters support replacement on upgrade; there is no
digest gate. Repository-specific facts and qualifications follow outside the block.

<!-- hardening-template block:start -->
- Work with the module's `test` task; a push needs `check`. Unless it bumps sava-build
  (next bullet) it owes no `pitest<Suite>`, no `qualityGate` and no record upkeep, and an
  already-red suite does not hold it. No suite is owed per commit, amend or review round.
- No CI workflow runs a mutation suite, even to report. The suites are a gate twice, both
  local. At a release: `hardeningCertify` (or `:hardeningCertifyAll`), which must pass
  first unless this repo's notes say only its owner consumes its releases; the owner may
  then release first, and a failure gets a patch release. And every `pitest<Suite>` once
  with `-PnoMutationHistory` before the push of a sava-build bump, unless the reachability
  rule in sava-build's HARDENING.md (Lifecycle) says the bump owes none; a suite that run
  finds red is fixed before the push, whichever change left it red. A change a gate forced
  goes back through review as a delta and owes the gate again for the suites it can reach.
- `pitest<Suite>Verify` answers one way: it keeps its report while only recompiled Java
  sources changed and every recompiled class is byte-identical, which proves that suite is
  owed nothing; a refusal names its cause and proves nothing by itself.
- A scoped mutation run, `pitest<Suite> -PmutateOnly=<class-globs> -PnoMutationHistory`
  over the classes being worked on, is a tool for writing tests: read it for what that
  suite's tests miss in the code just written or fixed. It is expected after writing or
  rewriting logic whose wrong answer is silent, and after a bug fix to see what they miss
  in the fix; elsewhere it is optional. It never holds a push. Before any record decision,
  re-run unscoped with `-PnoMutationHistory`: scoped and `[history]` reports support none.
- An unkilled mutant has three outcomes: kill it with a test that asserts the
  property it breaks, refactor it out of existence, or accept it with a written
  reason in `config/pitest/README.md` and a family label on the row. Refreshes seed
  rows `# untriaged`; triage replaces that label. Never accept a `NO_COVERAGE`
  mutant as equivalent; it is an untested line. A scoped run lists accepted mutants too.
- A mutant is a question, not a specification. State the intended property and an
  oracle independent of the implementation before writing the killing test. If they
  contradict current behaviour, prove the bug with a failing regression test first,
  then fix production; never lock a bug in with a passing assertion.
- Write records only through the installed writer tasks: `BaselineUnion` adds reviewed
  rows, `BaselineRetag` refreshes `# line` metadata, `BaselinePrune` deletes only after
  two matching fresh history-free previews, `BaselineUpdate` is for a first seed or a
  reviewed complete rewrite, and `pitest<Suite>BaselineRebase` follows a PIT,
  PIT-plugin/tool-artifact, ArcMutate-base, or certificate change. Never hand-edit
  baseline rows or provenance stamps.
- Baseline keys are line-less (`class,method,mutator,STATUS`); `# line` tags are review
  metadata that belong to their row: a hand edit is a hand-edited row. Identical rows are
  sibling mutants and the comparison is a multiset: never hand-dedupe.
- `config/pitest/README.md` holds the arguments in force, each updated in place and
  never appended to as a pass report: a family's members, reason, oracle and the
  condition that invalidates it; an audited timeout's cause. The totals the build prints
  are not restated there; the measurements it cannot reconstruct are kept.
- A new `TIMED_OUT` mutant is a reviewer stop, never detection. Record it in
  `config/pitest/<suite>-timeouts.csv` with a cause and argue it in the README; only
  `cause:liveness` certifies. A member whose coordinate has left the population is
  removed by hand after one fresh history-free run with valid committed provenance
  omits it; while provenance is invalid, repair or rebase it first.
- Tests are deterministic: fixed seeds, no sleeps, a clock with a non-zero origin,
  stubs that return distinguishable non-default values, and the subject built inside
  the test body. Exclusions must cover the test source set, not a naming convention.
- Git-ignored scratch sources (`Integ.java` drivers) never sit in a hardened project's
  `main` or `test` source set; keep them in a git-ignored `scratch` source set instead.
- Verify by the absence of failures: trust the exit code and the `.running` sentinel,
  not a summary. `MINION_DIED` and `RUN_ERROR` are not results: re-run once, unless the
  plugin says it did. A suite that got faster without getting narrower is a bug report.
- Fuzz findings become a committed seed input and a named regression test. Run
  `fuzzAll` locally with an explicit `-PmaxFuzzTime` and `-PmaxParallelFuzzTargets`
  before a release. Where one thing has two representations, fuzz the differential.
- `./gradlew :module:hardeningHelp` lists the installed tasks and options and locates
  sava-build's HARDENING.md, which argues every rule above and lists what a release owes.
<!-- hardening-template block:end -->

## Local hardening context

- **Suite choice is reachability, not habit.** `pitestNumbers` mutates
  `DoubleParser`; `pitestUtil` mutates `JHex`/`JIUtil`/`InstantParser`/
  `FieldMatcher`; `pitestIterator` mutates everything else. Read a "faster without
  narrower" run against the timings in `HARDENING_NOTES.md` §"No ArcMutate
  acceleration here".
  Adding, removing, renaming or moving a production class — or editing the
  `targetClasses`/`excludedClasses` globs in `json-iterator/build.gradle.kts` —
  owes the cheap whole-population `mutationOwnershipAudit` before handoff: it is the
  only leg that fails on an unowned class, and it is reachable from neither `check`
  nor `qualityGate`.
- **Certification is owned by the local release checklist, not CI.** CI
  deliberately runs only `check` (sava-build's shared workflow) — the serialized
  PIT suites are too slow for hosted runners. Don't wire the full gate into CI to
  "fix" that; it's a decision. The pre-release ritual is certification plus
  `./gradlew --continue :json-iterator:fuzzAll -PmaxFuzzTime=600
  -PmaxParallelFuzzTargets=1` plus `verificationKeyStatus` from the root plus a
  change-scoped jmh A/B per benchmark discipline. Treat a *longer* fuzz run as a
  decision needing a reason, and widen it only with a fresh baseline measured at the
  same width. `HARDENING_NOTES.md` has the measurements behind the
  budget and the width. Preserve `json-iterator/.pitest-history/local-fuzz.tsv` and
  `json-iterator/.pitest-history/pitest-certification.tsv` with the release record before
  a later successful run replaces them.
- **No ArcMutate acceleration applies here.** The Sava OSS certificate is scoped
  to `software.sava.*` packages and this library's are
  `systems.comodal.jsoniter.*`, so every run is open-source PIT from scratch —
  see `HARDENING_NOTES.md` §"No ArcMutate acceleration here" before copying a
  certificate in.
- **Before triaging a mutant or touching a baseline or timeout record,** read
  `json-iterator/config/pitest/README.md`, which holds the arguments in force, and
  `HARDENING_NOTES.md`, which inventories what a green gate still does not prove. A
  green ratchet or a legacy unlabeled row is not proof of completed triage; reconcile
  each accepted row with its argument.
- **Allocation bounds are asserted where allocation is the contract — and only
  there.** `TestAllocation` pins the zero/exact-allocation contracts via
  `ThreadMXBean` counters; new API whose *stated design goal* is allocation
  behaviour gets the same treatment. Before writing or weakening such a bound, read
  "Reusable buffer bounds and amortisation" in `json-iterator/config/pitest/README.md`.
- **A green `check` can mean the build cache short-circuited rather than that tests
  ran** (`:test` `FROM-CACHE`, zero `PASSED` lines). Confirm the task actually executed
  before reporting a run as evidence.

## Benchmark discipline

**Always `-PjmhFork=3` or more, and always run in isolation.** Treat any row whose error
exceeds ~10% of its score as contaminated and re-run it alone; don't invent a mechanism
to explain it. `jmh/README.md` ("Running") holds the figures behind this and how the
`jmh` task archives, merges and fails a run: read it before trusting a merged
scoreboard or changing how a run is recorded.

**Scope the run to the change; don't default to the full suite.** Before choosing
`-PjmhIncludes` rows, read `jmh/README.md` ("Running") for which rows each hot path needs.

**Measure a same-session control.** When judging a change, measure `main` and the change
back-to-back on the same machine in the same session: contamination moves between rows
from run to run (`jmh/README.md`, "Machine isolation"), so a prior day's row is not a
control.

**The criterion is free cores, not load average.** A JMH run here is single-threaded and
needs *one* core, not an idle machine: measure, then judge by the error bars. What
competes is a workload that wants many cores at once: your own Gradle build, a test task,
a PIT suite, a second benchmark. Keep those off. Before judging whether the machine is
quiet enough, read `jmh/README.md` ("Machine isolation").

**`spotlightknowledged.updater` does not "finish" — don't wait it out.** Clearing it
needs sudo, so it belongs to the human, not the agent, and is no precondition for
measuring.

Send a long run's output straight to a file — never through `tee` or a filter, for the
same reason a long fuzz campaign doesn't.

**While a run is pending or measuring, make only cheap edits.** Docs, comments, and code
you will compile later are fine; a Gradle build, a test task, or a PIT suite is not — it
lands in whichever row happens to be measuring, and since contamination moves between
rows the damage is not even reproducible.

**A benchmark's input alphabet is part of its design, not a detail.** When a candidate
branches on character values, ranges, or lengths, add a shape whose distribution
*straddles* the branch, and one at each extreme: predictable-true and predictable-false
both flatter it. `jmh/README.md` ("Benchmarks") has the case that taught it.

Judge an API that might be paying in GC rather than in latency by `-prof gc`'s
`gc.alloc.rate.norm`, not by the score, and compare absolute figures only within one JMH
version (`jmh/README.md`, "The stream source's cost is GC, not latency").
