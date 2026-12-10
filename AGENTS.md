# Agent Context — json-iterator (main)

Context for working on the published line of `json-iterator`. Read this before
nontrivial changes: it records decisions, closed doors, and correctness landmines that
are expensive to rediscover, and that the code alone does not explain.

## Layout

- `json-iterator/` — the library (module `systems.comodal.json_iterator`). The target
  Java version is `javaVersion` in `gradle/sava.properties` — the single source of
  truth, consumed by the `software.sava.build` convention plugin. Change it there, not
  in a build script.
  `JsonIterator` is the public interface; `BaseJsonIterator` holds the scan/parse
  engine, with `BytesJsonIterator` / `CharsJsonIterator` supplying the source-typed
  reads. `FieldMatcher` is the hash-based field/value dispatch surface. The rest of the
  package is the inversion-of-control functional-interface family (`*BufferPredicate`,
  `*BufferFunction`, `Context*`, `FieldIndex*`) that lets consumers parse without
  allocating per field.
- `jmh/` — standalone Gradle build (`includeBuild("..")`, so it always benches local
  sources). `IocBench`, `MigrationBench`, and `SourceBench` over two real documents.
  Its `README.md` holds the FieldMatcher migration decision table and the measurement
  methodology — that table is the justification for the current deprecations, so read
  it before touching the dispatch APIs.
- Releases are automated: conventional commits → release-please (`always-bump-patch`,
  no `v` prefix in tags) → publish. Don't hand-edit versions or `CHANGELOG.md`.

Build and test with `./gradlew check`. Dependencies resolve from GitHub Packages, so a
`savaGithubPackagesUsername` / `savaGithubPackagesPassword` pair is needed in
`~/.gradle/gradle.properties` (see `README.md`). Beyond `check`, the hardening tasks
(sava-build's `hardening` extension in `json-iterator/build.gradle.kts`): PIT mutation
suites `pitestIterator` / `pitestNumbers` / `pitestUtil` (reports under
`json-iterator/build/reports/pitest/<suite>/`) and the Jazzer fuzz targets described under
correctness landmines. The PIT baselines and current family arguments live under
`json-iterator/config/pitest/`. A green ratchet or a legacy unlabeled row is
not proof of completed triage; reconcile each accepted row with its argument.

Gradle verifies every artifact and metadata file either build resolves, settings
plugins included, against `gradle/verification-metadata.xml` and its keyring
`gradle/verification-keyring.keys`. `gradle/verification/version-scoped-keys.txt`
lists the keys sava-build's guard (`verificationPolicy`, under `check`) holds to exact
versions, and the root `gradle.properties` carries the `strict` declaration the guard
requires. sava-build's README, "Verifying sava artifacts", owns the rules and the
update procedure; what it cannot know about this repo:

- **Two builds, one policy.** `jmh/` is a standalone build, so `jmh/gradle/` holds
  relative symlinks to the root's metadata and keyring. Run a dependency or policy
  change through both, without the configuration cache (a reused entry resolves
  nothing): `./gradlew --no-configuration-cache check resolveVerificationTools`, then
  `./gradlew --no-configuration-cache -p jmh check jmhJar`, and after a policy edit
  `./gradlew verificationKeyStatus` too, since strict resolution cannot see a revoked
  key. The release job resolves
  under the same policy; `:aggregation:zipCentralPortalDeployment -Pversion=<any>`
  builds its Central bundle locally, unsigned, when a change might reach that path.
- **Regenerate from the root, then from `-p jmh`.** Only the jmh build meets JMH's
  generators, asm 9.0, the two plugin markers (`feature.jmh`'s and `me.champeau.jmh`'s),
  the jmh plugin's jar and module pins, and jmh-core 1.37 with its chain, admitted by
  checksum entries: jopt-simple 5.0.4, commons-math3 3.6.1 and its parents
  commons-parent 39 and apache 16. The
  root's write run and `check` pass without every one of them, so a trim is proven only
  when `-p jmh check jmhJar` has passed too. The policy covers JMH 1.37 alone: through JMH
  1.36's jmh-core, `-PjmhVersion=1.36` also meets three old releases under keys that must
  not vouch (commons-math3 3.2, commons-parent 28, apache 13), which the policy does not
  trust, so such a run is refused. A write run from there writes through the metadata
  link but replaces the keyring link with a copy: diff it against the root's keyring,
  merge what you reviewed, and re-create the link. A key a trim dropped comes back from
  git history, its rule, list line and keyring block together (`git show <trim commit>
  -- gradle/verification-metadata.xml gradle/verification-keyring.keys
  gradle/verification/version-scoped-keys.txt | git apply -R` reverses everything that
  commit dropped, so keep only that key's rule, list line and block and review the result),
  never from a write run, which consults key servers and writes the key back in shapes
  the guard refuses. For a key that must not vouch, what comes back is its checksum
  entries and its block. A trim older than the conversion took a rule instead, which the
  guard refuses: of JMH 1.36's chain, which c99be45 trimmed, history gives only the
  keyring blocks, and each file is held to what sava-build's README ("Adopting and
  updating", step 2) asks of a release this policy has never trusted.
- **Entries a warm write run never names; keep them through a trim.** The
  `gradle:gradle` rule (the Gradle sources zip IntelliJ fetches, under Gradle Inc.'s
  current signing subkey) and the jmh plugin's `-sources.jar` pin are IDE-only: only an
  IntelliJ sync exercises them, and a command-line `-p jmh check jmhJar` never fetches a
  sources jar. The root window's sync reaches the first whatever its download-sources
  setting, and with it the sources of the Kotlin that Gradle embeds, under the
  `org.jetbrains.kotlin` rule, so that rule stays through a trim although no
  command-line run meets it. The plugin sits on the jmh build's classpath
  alone, since sava-build does not put it on the root's settings classpath, so only a
  sync of `jmh/` opened as its own IntelliJ project reaches the second. The
  `-sources.jar` entries of the modules whose keys must not vouch are met by no
  command-line build either, and by a sync only where the module is on a class path the
  IDE reads: the only runs that ask for them are the scratch builds of sava-build's
  README ("Adopting and updating", step 2), one for each repositories block, and no
  single one asks for all of them. A refusal shows
  in the sync output. No IDE sync is owed after a policy change, and a session does not
  ask for one: one that removes or narrows either entry or the Kotlin rule, moves the
  plugin's pins without its sources jar's, changes the sources entry of a module whose
  key must not vouch, or bumps the wrapper says so in its report
  (sava-build's README, the closing paragraph of
  "Adopting and updating"). The
  `org.ow2:ow2:1.5` POM pin is cold-only: asm 9.0, which only the jmh build resolves,
  names that unsigned parent, and Gradle reads it only while no parsed asm 9.0 metadata
  is cached, so only `-p jmh` from an empty `GRADLE_USER_HOME` exercises it. A trim's
  proof, a write run that changes nothing but what it drafts for keys that must not
  vouch, cannot see a cold-only entry go missing, so
  after a trim re-run both builds from an empty `GRADLE_USER_HOME`.

To build against an unpublished sava-build change, publish sava-build to its local test
repo and point this build (or `jmh/`) at it — the property belongs in
`~/.gradle/gradle.properties` or on the CLI, never in `settings.gradle.kts`:

```sh
(cd ../sava-build; ./gradlew publishSavaBuildTestPublicationToSavaTestRepoRepository)
./gradlew check -PsavaBuildLocalRepo=../sava-build/build/sava-test-repo --dependency-verification lenient
```

While set, every `software.sava.build*` plugin id resolves to the `0.0.0-test` module
from that repo and the pinned versions are ignored (a warning is logged). That module is
unsigned local build output, which the strict policy refuses, so every command run with
the property (all of them, while it sits in `~/.gradle/gradle.properties`) also passes
`--dependency-verification lenient`; that mode never goes in a `gradle.properties`, and
`0.0.0-test` never gets trust in the policy. **The publish
is not automatic** — re-run it after every sava-build edit, or the build silently keeps
the previously published jar. When done, drop the property and bump the pinned versions
(the `plugins {}` block in `settings.gradle.kts` *and* the `feature.jmh` version in
`jmh/build.gradle.kts`) to the released sava-build. The third id in
`jmh/build.gradle.kts`'s plugins block, `id("me.champeau.jmh") version "<version>" apply
false`, follows `jmh-gradle-plugin` in
sava-build's `gradle/libs.versions.toml` instead, and the policy's pins for that plugin
(its jar, module metadata, marker POM and sources jar) move with it.

## Verification & the mutation ratchet

The general process is sava-build's, and the installed plugin is its authority:
`./gradlew :json-iterator:hardeningHelp` lists the task and property surface the
resolved version actually has, and `:json-iterator:hardeningAgentTemplate`
prints the operator rules it carries. **Do not restate either here** — a copy
goes stale at the next bump and the plugin has no way to tell you. What belongs
in this file is what
the plugin cannot know: which suite owns which class, what has been measured,
why a mutant was accepted, and what a green gate still does not prove — the
last of which is inventoried in `HARDENING_NOTES.md`.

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
  `FieldMatcher`; `pitestIterator` mutates everything else. PIT's own `Total`
  line read 18 s for `util` (420 mutants) and 73 to 99 s for `iterator` (2030)
  on 2026-12-02, and 23 s for `numbers` (326) on 2026-11-10, all on PIT 1.30.2;
  Gradle adds its startup on top. Other runs that day took up to 140 s for
  `iterator` and 37 s for `util` on a machine busy with other work. Read a "faster without narrower" run against
  these figures. Whether a
  sava-build bump owes them is
  sava-build's rule, in its README ("Upgrading the plugin") and HARDENING.md
  (Lifecycle) at the new pin: it is decided from the files that changed between
  the two pins, never from release notes, and a bump that cannot be ruled out
  owes the suites once at its gate.
  Adding, removing, renaming or moving a production class — or editing the
  `targetClasses`/`excludedClasses` globs in `json-iterator/build.gradle.kts` —
  additionally owes the cheap whole-population `mutationOwnershipAudit` before
  handoff, not just at certification time; it is the only leg that fails on an
  unowned class, and it is reachable from neither `check` nor `qualityGate`.
- **Certification is owned by the local release checklist, not CI.** CI
  deliberately runs only `check` (sava-build's shared workflow) — the serialized
  PIT suites are too slow for hosted runners. Don't wire the full gate into CI to
  "fix" that; it's a decision. The pre-release ritual is certification plus an
  explicit local `fuzzAll -PmaxFuzzTime=600 -PmaxParallelFuzzTargets=1`
  campaign (§ fuzzing) plus `verificationKeyStatus` from the root plus a
  change-scoped jmh A/B per benchmark discipline.
- **Legacy baseline labels are metadata, not proof of triage.** Rows predating
  label support still print as `unlabeled`. The installed writers preserve notes
  and expose no family-label editor; do not hand-edit rows to relabel them.
  The one exception, also to the block's "Never hand-edit baseline rows", is
  replacing `# untriaged` after review, as `config/pitest/README.md` describes.
  It does not cover unlabeled rows.
  Reconcile each method and semantic branch with its current README argument.
  When an equivalence spans a sweepable domain, verify it empirically and
  retain the sweep domain with the argument.
- **Nothing here memoizes**, so the cache-miss fixture trap does not currently
  apply: `JHex$INIT_DIGITS` and `ValueType$INIT_TYPES` build static tables, not
  caches; fresh helper construction is checked by
  `TestLookupTableInitialization`. Any future memoization needs a cache-miss fixture.
- **Baseline provenance.** These files moved to line-less keys on 2026-08-01
  (parse/re-render, no mutation run, every row identity preserved — counts have
  moved since, so read them from the CSVs). That retired the whole drift
  apparatus, and with it the 2026-07-26 mispaired-shift incident, which is now
  dead by construction rather than by classifier. Expect line-drift advisories on
  runs after a record rewrite: legacy line fields were allowed to lag, and
  promoting them to tags surfaces the lag as re-read prompts, not regressions.
- **Mutation provenance is bound to the recorded toolchain.** All three suites
  carry the paired record — `<suite>-pitest-version` and
  `<suite>-pitest-toolchain.tsv` — and `pitest<Suite>BaselineRebase` is the only
  thing that moves it; `git log -- 'json-iterator/config/pitest/*-pitest-*'` lists the
  transitions, and from 21.8.7 on each one's message records what its review run
  showed (the 1.30.0 transition, 1ea55f2, retained every accepted row with the CSVs
  unchanged; its message says nothing). The sidecars record
  ArcMutate as `absent` on all three — the machine-checked form of the namespace
  decision in `HARDENING_NOTES.md`, so a certificate appearing at this repo's root
  would now be an announced toolchain transition rather than silent population churn.
- **Identical rows are siblings, never hand-dedupe.** These baselines carry such
  rows at `matchPattern` and the `DoubleParser` scan guards. The
  2026-07-23 multiset re-triage is the proof it pays: two "siblings of accepted
  equivalents" were real lenient-literal-skip gaps, killed in `TestSkip` along
  with eight neighbouring rows the exact-offset assertions swept up.
- **Four keys hold accepted survivor siblings alongside audited timeouts** —
  `CharsJsonIterator.skipPastEndQuote/MathMutator`,
  `JIUtil.escapeQuotesChecked/IncrementsMutator`,
  `FieldMatcher.of/MathMutator` and
  `BytesJsonIterator.skipPastMultiByteEndQuote/MathMutator`. Under sava-build
  21.5.20 the first three reported a
  flip on every run in byte-identical populations (casebook: "The flip that
  fired forever"); the per-key count comparison in 21.5.21 silenced them, so
  a warning at any of them is real again. `BaseJsonIterator.skipObject/MathMutator`
  has timeout membership but no accepted survivor: object-string tests can
  kill its mutated result before the minion reaches the endless witness.
  The audited timeout membership remains:
  an empty-key input still provides a genuinely nonterminating witness, even
  when another covering test kills the mutant first. An accepted survivor
  and an audited timeout are separate claims with separate retirement rules.
- **The audited timeout sets here** are `iterator`'s and `util`'s; `numbers`
  has never timed out, so it has no file and the check is inert for that suite.
  Every row carries a reviewed `# cause:` category and only `cause:liveness`
  certifies; causes live in `config/pitest/README.md` §"Timed-out mutants
  (audited set)". Admit a newcomer only with its cause written, and prefer
  removing the cause over leaning on the timeout. **The local test that decides
  a cause here is allocation.** The reversed-cursor mutants
  (`buf[head++]` → `buf[head--]`) all pin the cursor on the byte they just read,
  but that only means *liveness* on the skip paths, where the loop body writes
  nothing; on the parse path the same non-advancing loop appends to `charBuf`
  and doubles it every pass, so it ends by exhausting the heap instead — a
  finite fault racing the ~4 s watchdog (`duration × 1.25 + 4000 ms`), which is
  not liveness however much the loop looks like it. Classify by transcribing the
  loop and running it, never by family resemblance: that is how the 2026-08-15
  pass found `BytesJsonIterator.parseMultiByteString` misfiled as liveness under
  a cause ("the spin races the eventual bounds fault") that named a fault which
  does not exist. `# line` tags are diagnostic metadata; source-line movement
  never warns, fails, or needs re-anchoring, so the residual blind spot is a
  *new* mutant sliding under an audited method+mutator — which is why each cause
  names its line and the key's other mutants.
- **Repair beats classification when the cause is finite.** Two rows were once
  recorded here as non-certifying findings — `parseMultiByteString`
  (`cause:harness`) and `widenToCharBuf` (`cause:resource`) — and both were
  closed on 2026-08-15 by bounding `charBuf` to the document rather than by
  relabelling them. A finite cause is a defect report: `cause:harness` and
  `cause:resource` are holding states while you fix it, never a resting place.
  Note what licensed retiring those line-less keys: a loop bound (every pass
  returns, throws, breaks, or appends, and appends now stop at `tail`), not a
  list of the sites that used to spin — an enumeration had already missed a
  third spinning cursor in the same method.
- **Randomized tests use fixed seeds, and never sleep** (`TestDouble`,
  `TestString`): PIT re-runs the covering tests once per mutant, so a single real
  wait costs minutes across a suite. Per-run exploration is the fuzz targets' job
  — don't reintroduce `new Random().nextLong()` seeding.
- **Determinism rules with no current subject here:** nothing reads a clock
  (`InstantParser` parses input, it never asks for *now*), there are no stubs or
  fakes, and no collection-returning API routes through an unmodifiable copy.
- **Kill rates are bounded by the mutator set.** `BigInteger`/`BigDecimal`
  arithmetic is method calls, invisible to `STRONGER`'s arithmetic mutators.
  Trialed `EXPERIMENTAL_BIG_INTEGER` on 2026-07-21 across all three suites: zero
  fires (1904/326/335 generated, unchanged) — the readers construct Big values
  from parsed chars but do no arithmetic on them. Left off; re-trial if Big
  arithmetic is introduced. Each run re-checks that from the other direction by
  scanning the recompiled constant pools, and is **silent on all three suites**:
  every Big reference in main is a constructor or `BigDecimal.ZERO`. Do *not* add
  a `declineMutator(...)` to memorialize that — a decline is reported stale when
  nothing is left to suppress, so it would add a warning rather than silence one.
  It becomes the right artifact only if Big
  arithmetic lands, the scan fires, and a trial then measures it not worth
  enabling. Fluent calls returning their receiver are expressions, invisible to
  `VoidMethodCallMutator`: trialed `EXPERIMENTAL_NAKED_RECEIVER` on 2026-07-22 —
  fired 16 mutants in `iterator` (four exposed genuinely untested skip-branch
  positions in the `readXOr` defaults, killed by extending `TestNull`), zero in
  `numbers`/`util`. Enabled on `iterator` only. Numbers for both trials in
  `config/pitest/README.md`.
- **PIT minions run on the class path**, even though this repo's tasks run on the
  module path. `TestParserFactoryLoading` is the local instance of the
  probe-and-branch pattern: its test-resources `META-INF/services` registers
  fixture factories the class-path minions see (killing the whole `loadParser`
  pipeline) while the module-path `test` task asserts the no-provider error —
  which is how the former "unreachable in-harness" acceptance for that family was
  disproven on 2026-08-02. Its fixtures are nested inside the `Test*` class
  deliberately; top-level fixtures would join the mutated population. A real
  (main-source) provider would still need the dual declaration — `module-info`
  *and* `META-INF/services`.
- **Ten baseline rows sit in blocks that always exit by throw** (the
  Throw-terminated blocks family in `config/pitest/README.md`), established here
  on 2026-08-02: `TestDouble` had fed quoted `"1e"` through `readDouble()` since
  the parser landed and `DoubleParser.parse:136` read `NO_COVERAGE` in every
  report regardless. Before writing a test purely to flip a `NO_COVERAGE` row,
  check whether its block can complete. What such a row is owed is a test
  asserting the throw's contract, not coverage. These are the structural
  exception described in sava-build's HARDENING.md; their acceptance is a
  coverage-probe limitation, not a claim of behavioural equivalence.
- **"No untriaged debt" is a claim about labels, not arguments.** On 2026-08-01
  seven `NO_COVERAGE` rows in `readNumberOrNumberString`, `skipUntil` and
  `closeObj` turned out to have no argument anywhere in `config/pitest/README.md`
  — they were `unlabeled`, which the label-mention warning exempts, so nothing
  had ever flagged them. They were untested branches on covered public API, not
  equivalents, and were killed rather than argued. **Audit an unlabeled row by
  looking for its argument, not by trusting its label state**: grep the README
  for the class-and-method before believing a row is settled.
- **A mutant is a question, not a specification** (shared rule, adopted with
  sava-build 21.5.23; it governs triage from here on and demands no rewrite of
  past work). Before writing a killing test, state the property the code is
  *externally* meant to hold and an oracle independent of the current
  implementation — the public contract, a reference implementation, a caller
  invariant, a domain rule. If the oracle contradicts what the code does today,
  that is a production bug: prove it with a regression test that fails against
  the *unmutated* code, then fix the source. Never add a passing assertion that
  merely pins current behaviour, which promotes a bug to a specification.
  Report nontrivial behavioural clusters — not individual mutants — as
  `Property: … | Oracle: … | Outcome: missing assertion / production bug /
  accepted equivalent`. This repo has already paid for the rule twice, which is
  why it is worth keeping rather than importing: the 2026-08-02 contract tests
  killed 10 accepted `SURVIVED` siblings whose routing arguments had only ever
  been checked in the equivalent direction, and the 2026-08-01 pass found seven
  `NO_COVERAGE` rows that were untested public API rather than the equivalents
  their label state implied. Both were oracle failures, not assertion failures.
- **Allocation bounds are asserted where allocation is the contract — and only
  there.** `TestAllocation` pins the zero/exact-allocation contracts via
  `ThreadMXBean` counters; new API whose *stated design goal* is allocation
  behaviour gets the same treatment, and that is also how otherwise-"equivalent"
  grow/trim mutants get killed. But the harness is a last resort: it re-runs once
  per mutant, every measured result must go to a `static volatile` sink so escape
  analysis can't delete the allocation under test, and a thin margin (observed:
  mutant at 88 bytes vs a 90-byte bound) is a flaky harness with extra steps. An
  incidental micro-optimization that only an allocation bound could observe is a
  mutant to accept, with "allocation routing only" as the written reason — but
  that acceptance covers **constant-factor sizing only**. A mutant that removes a
  growth, capacity or amortisation guard changes the allocation's *complexity
  class* while leaving output byte-identical, and is a kill rather than an
  equivalent: use a small input, an orders-of-magnitude margin, and the path
  through the mutated code that actually reaches the guard. The 2026-08-05 kill
  of that shape, `widenToCharBuf:200` dropping the doubling headroom across a
  *sequence* of widening reads, needed `testObject` rather than
  `applyCharsAsInt`, because only that overload reaches `widenToCharBuf` at all.
- **All test-source classes here are `Test*`, `*Fuzz*` or in the `factories`
  package today** (the source fixtures `ByteArray`, `ByteArrayInputStream`,
  `CharArray` and `JsonIteratorFactory`), and the `iterator` suite excludes all
  three patterns; keep `systems.comodal.jsoniter.factories.*` when editing its
  exclusions. A shared fake extracted to a top-level `RecordingFoo`/`StubFoo` would
  match none of them and silently join the mutated population. After registering
  or widening a suite, confirm no mutated class lives under `src/test`.
- **Ownership here reads `36 production class(es) owned, 1 explicitly
  declined`.** `PowersOfFive` is the single declined opt-out — it sits inside the
  `iterator` target universe, is excluded there, and carries
  `declineExclusionAudit(glob, reason)` naming what owns its correctness instead
  (see `HARDENING_NOTES.md`). `HARDENING_NOTES.md` is supplemental context and
  waives nothing.
- **No ArcMutate acceleration applies here.** The Sava OSS certificate is scoped
  to `software.sava.*` packages and this library's are
  `systems.comodal.jsoniter.*`, so every run is open-source PIT from scratch —
  see `HARDENING_NOTES.md` §"No ArcMutate acceleration here" before copying a
  certificate in. A suite that got faster without getting narrower is therefore
  always a bug report here; there is no `[history]` exception to appeal to, and
  the rule that a `[history]` report may check the ratchet but can never support
  adding, removing or relabelling an accepted or timeout record has no subject
  here for the same reason.
- **A scoped report is a preview, and the tooling enforces it.**
  `-PmutateOnly=<class-glob>` writes to `json-iterator/build/reports/pitest-scoped/` instead of
  the suite's report directory, prints `ratchet skipped`, and cannot advance a
  baseline row, a timeout classification, or the quiet-run counter — so use it
  freely to iterate on a cluster, then re-run the suite unscoped with
  `-PnoMutationHistory` before any record decision. Reading a *timeout* out of a
  scoped run is the specific trap: the scope changes what else is competing for
  the machine, and timeouts are load-dependent.
- **When a survivor contradicts an oracle you believe, suspect contaminated
  evidence before rewriting the argument.** Compare the same scoped, history-free
  population with and without `-PisolateMutants`; an isolation-only kill means
  state leaked between mutants. This repo's one candidate for that is
  `TestAllocation`'s `static volatile` sinks — required, because escape analysis
  would otherwise delete the allocation under test — so if an allocation-bound
  row ever reads `SURVIVED` against a bound you can reproduce by hand, isolate
  before touching the baseline. Isolated execution is diagnosis, never a record.
- **A per-mutant `RUN_ERROR` fails a whole certification, and one is transient.**
  Witnessed 2026-08-03: a cold certification died in `pitestIteratorVerify` on
  `RUN_ERROR x1`, and the identical re-run certified all three suites. The
  refusal says what to read before running again, including, after the
  plugin's own macOS repeat, both attempts' logs; the first attempt's are under
  `json-iterator/build/reports/pitest-rerun/<suite>/`, and the next full run
  deletes them. Recurrence at one coordinate localizes the observation, not its
  cause, since a stable mutation-unit partition can report an aggregate failure
  at the same coordinate every time: compare a history-free full run against
  `-PmutateOnly=<class> -PnoMutationHistory`, and where they disagree,
  `-PisolateMutants`.
- **Verify by the absence of failures, not the presence of passes.** A green
  `check` can mean the build cache short-circuited rather than that tests ran —
  on 2026-08-03 a post-`clean` `check` came back in 698ms with `:test`
  `FROM-CACHE` and zero `PASSED` lines. Confirm the task actually executed before
  reporting a run as evidence.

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
  strict — `JsonException` (plus `DateTimeException` for instants) is the only
  accepted rejection on any source, so crash-class regressions (bounds faults, stale
  reads past `tail`) surface as findings, not noise. Every finding becomes **two**
  artifacts: the minimized input promoted into the seed corpus
  (`src/test/resources/fuzz/<target>/regression-*`, replayed deterministically inside
  `check` by the plugin-generated `<Harness>SeedReplayTest` classes — provenance in
  the README beside the corpus dirs, never inside one, where a file becomes a seed)
  *and* a named regression unit test asserting the fixed behavior. A crash fixed
  without both is a crash that can return. Fuzz and minimize tasks refuse when a
  committed seed exceeds its target's `maxLen` (libFuzzer would silently truncate
  it, exploring a clip of what the seed pins — raise the cap in
  `json-iterator/build.gradle.kts` or re-minimize the seed deliberately; current
  caps have ~20× headroom over the largest seeds). Corpus dedup is
  `fuzz<Target>Minimize` — committed seeds keep their meaningful names;
  `-PadoptLocalCorpus` opts in the local `build/` corpus, and anything adopted or
  removed updates the provenance README (it folds in *every* local file — thousands
  of hash-named ones against a handful of curated seeds — so adopt for a finding
  worth keeping, not as corpus hygiene). All four targets declare a `seedCorpus`,
  so none is named by `generateFuzzReplayTests`' corpus-less advice and no
  `declineSeedCorpus(...)` is recorded here. A new target owes one or the other:
  a corpus does two independent jobs, and "a mutator reaches this format from
  scratch" answers only the bootstrap one — a target with nowhere to put a
  finding cannot satisfy the two-artifact rule above, whatever its input format
  looks like.
- **A long campaign writes to a file, and a fuzzer that stopped printing may be
  frozen, not finished.** Route `-PmaxFuzzTime=600` output straight to a file —
  never through `tee`, a pager, or a filtering pipe whose consumer can die
  mid-run. libFuzzer writes progress to that pipe, and when the reader goes away
  the next write blocks forever inside native code with the JVM parked
  `RUNNABLE` in `startLibFuzzer`, which by thread state alone is
  indistinguishable from a healthy quiet stretch. Diagnose by **CPU delta**, not
  thread state: a live fuzzing JVM accumulates CPU continuously, a frozen one
  stops cold. And a killed campaign dumps each in-flight input as a
  `crash-<hash>` artifact stamped the kill moment — dump-on-death, not findings.
  Replay them against the harness before treating any as a crash.
- **A finding that can't be fixed yet still gets its regression test — a failing
  one, committed `@Disabled`** with the finding's identifier as the reason,
  asserting the *correct* behavior so it fails while the bug lives. Never assert
  the buggy value to keep the suite green: that makes the bug look intended, and
  is exactly how findings rot. Un-ignore when the fix lands. No open findings
  today — the seven 2026-07-17 crashes are all fixed and seed-pinned.
- **The pre-release campaign is local and explicit, not scheduled.** Run
  `./gradlew --continue :json-iterator:fuzzAll -PmaxFuzzTime=600
  -PmaxParallelFuzzTargets=1`; `fuzzAll` derives its dependencies from the four
  registrations, so it cannot drift from a hand-written task list the way a
  workflow can, and it writes
  `json-iterator/.pitest-history/local-fuzz.tsv` after every selected target succeeds. Both
  that receipt and `json-iterator/.pitest-history/pitest-certification.tsv` survive `clean`;
  they are git-ignored machine-local state, durable against the build rather
  than against the machine. A sibling `.running` marker makes a retained TSV
  historical; only successful publication clears it. Read the installed
  `hardeningHelp` for receipt schemas and refusal-state details. A campaign
  whose seconds and outcome nobody retained is a recollection, not a record,
  and it becomes evidence one of two ways:
  - **Driven by sava-build's `tools/local-fuzz.sh --release --seconds <N>`**
    (the fleet path): the runner finds this repo's `local-fuzz.tsv`, hashes it,
    and copies it into an immutable SHA-bound run bundle under *sava-build's*
    `build/hardening/local-fuzz-runs/run.*/aggregates/`, with the canonical
    receipt an atomic pointer at that bundle. The **sava-build release owner**
    retains that run directory with the release record — outside the Git tree
    it certifies — and `--verify-receipt` rehashes it without rerunning Gradle.
    Nothing here is retained, and nothing needs to be.
  - **Run standalone from this repo**: nothing copies it anywhere. The fuzz
    and certification receipts survive `clean`, but subsequent successful runs
    replace them. The release owner retains the completed receipts with the
    release record before that happens; no standalone runner copies them.

  `--continue` lets independent
  targets finish after one finds a crash; Gradle still exits non-zero.
  **There is no GitHub fuzz workflow** — `.github/workflows/fuzz.yml` was
  deleted on 2026-08-03. Campaigns are locally owned and run on purpose; no
  schedule, no dispatch, nothing to keep a task list in sync with.
- **Three of the four targets are effectively saturated; don't budget hours of
  wall clock.** Re-measured 2026-08-16 at 600s per target, width 1, 339M
  executions total, zero findings: `fuzzJson` 502/2981, `fuzzDouble` 415/896,
  `fuzzInstant` 339/875, `fuzzNumber` 387/864. Every target gained edges over the
  2026-08-05 figures (472/2864, 403/963, 326/832, 374/831) and **that is not
  exploration** — the UTF-8 validation added branches to `BytesJsonIterator`,
  which all four harnesses parse through, so the new edges are new code rather
  than new reach. Read a coverage jump against what changed in main before
  reading it as progress. `fuzzJson` is still the one that explores and still the
  slowest; its exec rate is not comparable across these two campaigns because the
  2026-08-16 one ran on a contended machine. Budget accordingly: more time buys
  almost nothing on instant and number, and new coverage there needs a harness or
  oracle change rather than a longer run — which is exactly what the non-UTF-8
  invariant was. `fuzzNumber` had such a change on 2026-12-02: it now also checks
  `readUnscaledAsLong` against `BigDecimal` and `readBigDecimalDropZeroes`, and its
  `maxLen` went from 64 to 256, past the byte readers' 64-char starting buffer. It
  reached 688/1678 in 300s, so compare later `fuzzNumber` runs with that, not with
  the figures above.
  **Width is deliberately 1.** Those per-target figures were measured with one
  target on the machine at a time, so a campaign that widens `fuzzAll` is not
  comparable against them — libFuzzer's exec rate, and therefore its coverage
  curve, is sensitive to contention. Widen only with a fresh baseline measured
  at the same width.
  The 600s legs remain the pre-release ritual; treat a *longer* run as a decision
  needing a reason.
- **The only *external* oracle is `TestJsonTestSuite`** — nst/JSONTestSuite's 318
  parsing cases, vendored at a fixed commit under `src/test/resources/jsontestsuite/`.
  Everything else that checks parsing here is self-differential (byte source vs char
  source), which by construction cannot see a bug both sources share; this is the one
  thing that holds an outside opinion about what JSON is. Provenance and the argument
  behind every divergence live in the README beside the corpus — **don't restate them
  here, and don't flip a row without writing one**: two tests exist specifically to stop
  that (`test_every_divergence_carries_its_argument` requires a named family on any row
  contradicting the suite, and `test_leniency_is_confined_to_the_argued_families` pins
  the counts so a new leniency cannot arrive by joining an old family). The result to
  know: no RFC-valid document is rejected, and the accepted-but-invalid set is 13 cases
  in exactly two families. It is deliberately a *document*-level driver — this library
  has no whole-document entry point, so the harness supplies the "and then EOF" layer
  and records which of the two rejected. **Read values, don't scan them**: the first
  driver used `readNumberAsString` and credited the library with 26 lenient number
  cases instead of 10, because a token scan hands back `"1+2"` and `"-"` whole and
  only a parse rejects them. A conformance driver that skips or scans measures itself.
  The same trap bit object *keys* independently (external review, 2026-08-17): the
  walk advanced objects with `skipObjField`, which routes keys through the shape-only
  skip path, so an overlong- or surrogate-encoded key went unvalidated. It now uses
  `applyObject`, the decoding read path. **Mutation testing could not have caught
  this**, and the reason is worth keeping: keys and values share `parseMultiByteString`,
  so every UTF-8-validation mutant was already killed by the value-position tests, and
  the strengthened key tests killed **zero** new mutants (detected held at 1834/1950).
  The gap was oracle coverage of an input class through an API, not a surviving mutant —
  the harness is `Test*`, which the ratchet never mutates, so its own thoroughness is
  checked only by an input that exercises the gap (the corpus had none) or by a review
  that reasons about which paths it drives.
  Adding a case here is not free the way a unit
  test is: the class matches `targetTests`, so every case re-runs once per mutant.
  It paid for that on the first run — `y_object_empty_key.json` (`{"":0}`) is the
  only input in the repo that makes `skipObject` **non-terminating** under
  `MathMutator` at the `head = i + 1` string re-entry: two adjacent quotes put
  `skipPastEndQuote` on the *first* one, it returns having consumed only that,
  and `i = head - 1; i++` restores the position (transcribed and run outside the
  codebase: 500,000,000 iterations, `i` and `head` pinned at 2, zero allocation —
  `cause:liveness`). Nothing here had ever run `skip()` across an empty-string
  key, so 1922-mutant PIT runs and a saturated fuzz campaign both missed it.
- **A malformed UTF-8 sequence moves the end of a string, not just its value.**
  The multibyte decoders masked the bytes after a lead with `0x3F` without ever
  checking they were continuation bytes, so `0xC2` sitting before a closing quote
  absorbed the quote and the scan resynchronised on a later one: `["\xC2","]","x"]`
  parsed as **one** element instead of three, on the read path *and* the skip path,
  with no error. Treat continuation validation as a structural bound rather than a
  strictness policy — it is what decides where the cursor lands, which is why both
  paths carry it while only the read path rejects overlongs and UTF-8-encoded
  surrogates. `readString` is now held to the JDK's strict decoder by
  `TestMultiByteScanEdges.test_utf8_acceptance_matches_the_jdk_decoder`, which
  varies **each byte position independently** — a sweep that varies only the second
  byte never reaches the third and fourth continuation checks, which is how five
  mutants survived the first version of that test.
- **`fuzzJson`'s non-UTF-8 space was a blind spot by construction**, and it is where
  the bug above lived through a saturated campaign: the harness could not compare
  sources on input the char source cannot see, so it ran the byte path as
  parses-or-rejects only — and a silent mis-parse is not a crash. It now holds that
  space to RFC 8259 §8.1 instead (JSON text is UTF-8, so the byte source must
  reject), bounded to what the parser actually consumed and decoded. **When a
  harness skips a comparison, write down what is unchecked there** — that note is
  the difference between a known gap and a blind one.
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
- `\/` is legal JSON, and `/` is in the base64 alphabet. Escape handling and base64
  decoding interact.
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
  `c < SPECIAL.length && SPECIAL[c]`. It was 2.9× faster than three comparisons on
  all-lowercase text, where its range check is always false, but 8–9% slower on
  realistic mixed-case text, where that check is an unpredictable branch. This one
  limits the index with `Math.min(c, 0xFF)` instead, and takes half the previous
  version's time on both kinds of text. Any new proposal needs a measurement on a
  realistic alphabet (`mixed_long`), not just `clean_long`. The branchless
  `c < 0x20 | c == '"' | c == '\\'` was no better than the short-circuit form
  (269.8 vs 268.5 ns).
- **The eight-byte version was turned down:** it takes 54% less time than the previous
  version on generated JSON and 61% less with few escapes, but adds 138 lines of code
  to the previous version where this one adds 43 (not counting blank lines, comments
  or imports). It has separate paths for Latin-1, for wider text and for results near
  the array limit, and relies on overlapping writes that only padding keeps safe, on
  `VarHandle` and `MemorySegment`, on the deprecated `String.getBytes(int, int,
  byte[], int)`, and on big-endian code that couldn't be run here. Reconsider it only
  if escaping long strings, especially JSON, becomes a main use.
- **Also turned down, from the 3-fork first stage:** recording the escape positions in
  `long` bit masks was faster on realistic text but 34% slower than the previous
  version on a string made only of quotes, over the 10% limit set beforehand. Counting
  the escapes first and then allocating exactly the right size (the rest of the
  algorithm unchanged) took 51% longer with few escapes and 22% longer on the 2,048
  characters of generated JSON. The four other versions that changed only how the
  buffer is sized or grown were at most 12% faster and at most 10% slower than the
  previous version on realistic text.

**Rejecting unescaped control characters was measured and declined (2026-08-16).**
RFC 8259 §7 requires U+0000–U+001F inside a string to be escaped and this parser
accepts them raw; the conformance corpus records it as `lenient-unescaped-control`.
A full implementation exists and was benchmarked, and the answer was **no** on two
independent grounds. It costs ~4% where it lands: `SourceBench.bytes_reset` twitter
+4.18%, solana +2.39%, `chars_reset` twitter +4.68%, each against a same-session
control with error bars under 1.2% of score, while string-value reads
(`valueDispatchTwitter_applyChars`) and `blockParse_matcher` — the pattern
`jmh/README.md` calls the one real consumers use — were noise. The cost is
irreducible: it concentrates in the per-byte tail loop that short field names spend
their time in, and folding the three tests into one branch each measured
*identically* (4.68% → 4.70% on the one row clean in both pairs), so branch count
was the wrong theory and the price is simply per-character work in a loop whose
body is otherwise two compares. And the benefit is close to nil — the identical
`String` is reachable through the legal `\n` escape, so it stops malformed
documents, not attackers. Don't re-propose it as a security measure; the UTF-8
validation is what carried that value. Re-propose only with a workload where field
names are not the dominant read.

**The dependency-analysis plugin is deliberately not declared (2026-11-20).** sava-build
stopped shipping it in 21.8.8, so `check` has no module-directive scope check unless a
build declares the plugin itself (sava-build's README, "Dependency analysis"). Here that
check could only ever read the `testModuleInfo` block: the main module requires nothing
and the library publishes no dependencies, so the worst it catches is a stale test
`requires`, or a missing one the code reaches through another (`org.junit.jupiter.params`
re-exports the JUnit API), neither of which any consumer sees. Declaring it, even on
demand, kept eleven signing keys trusted for that one run, three of them only at exact old
releases, and made every policy change owe a third run. Those eleven left the policy with
it (the Kotlin rule, which the audit also met, stays for the IDE sync); the newest commit
that `git log -S com.autonomousapps -- gradle/verification-metadata.xml` lists is that
trim. Its diff holds the rules and keyring blocks of the eight that may still vouch; take
them from it by hand, since it no longer reverse-applies to the converted policy. The
three trusted only at exact old releases are keys that must not vouch, whose rules the
guard refuses, so their files come back as checksum entries, held to what sava-build's
README ("Adopting and updating", step 2) asks of a release this policy has never trusted.
Re-declare it only once the main module has `requires` worth checking.

**Library javadoc never names downstream consumers.** This is a core library; its
public docs must not reference consumer projects or their types (a `JupiterPrice`,
a sava RPC parser) — users of this library don't know or care about its other
consumers, and such references rot silently when the consumer changes. Javadoc
examples use generic placeholder types (`Entry::parse`, `Token::address`,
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

**Dispatch API verdicts** live in `jmh/README.md`'s decision table, measured with the
full suite. The headline: `FieldMatcher` wins big on large unions (~40% at 37–52 names)
and on kind/discriminator dispatch (~10% and zero allocation), but the char
`fieldEquals` **chain is deliberately not deprecated** — it is the fastest option below
roughly 8–10 names. Don't "modernize" small enums onto the matcher for performance;
there isn't any.

**Docs carry current state only.** When a surface is removed, delete its
documentation — decision-table rows, migration examples, standing-task mentions —
rather than annotating it as removed; git history is the archive. The exception is a
rationale that still justifies something present (e.g. a PIT acceptance reason for a
baseline entry, or why an API deliberately does not exist).

**Data source: feed `byte[]`.** Measured in `SourceBench`; the table is in
`jmh/README.md`. The rule matters more than it looks, because the cost of feeding a
`String` is a *UTF-8 encode*, not a copy: `parse(String)` routes through
`String.getBytes()`, and any non-ASCII content forces a UTF-16-backed String, which
makes that call 4× more expensive per byte than the compact-String case. Measured
penalty over `byte[]`: **2.49× on the 15%-non-ASCII twitter document**, 1.32× on the
pure-ASCII solana one. So: don't build the String, parse the bytes off the wire.
`parse(String)` is a convenience for tests and the REPL.

Two corollaries that are easy to get backwards:

- **Iterator reuse buys nothing at document scale.** A fresh `parse(byte[])` per
  document ties `reset(byte[])` on a 600 KiB document and costs ~2% on a 4.7 MiB one.
  `reset()` is worth reaching for only at high rates of *small* documents.
- **If you already hold a `String`, feed `toCharArray()`, not `byte[]`** — unless the
  content is known pure ASCII. This is measured, and it is the opposite of the obvious
  advice: on the UTF-16-backed twitter document the char route wins **2.03×** (560 vs
  1139 µs). Each String pays whichever conversion runs against the grain of its own
  backing — a UTF-16 String yields chars for 65 µs and bytes for 691 µs (a transcode);
  a Latin-1 String yields bytes for 1308 µs (a near-memcpy) and chars for 901 µs (an
  inflate), which is why `getBytes()` edges it there by ~7%, within noise. **Never
  repeat "narrow to bytes once" as general advice** — it holds only when the bytes never
  became a String in the first place.
- **There is no incremental parse, and the stream source's cost is GC, not latency.**
  `parse(InputStream)` and `reset(InputStream)` both call `readAllBytes()` and iterate
  the resulting array. `-prof gc` prices it exactly: one full-document copy allocated
  per call (+631,528 B/op on the 631,515 B document; +4,755,968 B/op on the 4,755,919 B
  one). The trap is that this is nearly **invisible in the parse timing** — the latency
  cost is only **+3.1%** (identically on both documents, same-session control) while the
  allocation rate goes 22× and GC time 43×. Judge the stream API by
  `gc.alloc.rate.norm`, not by the score; in a long-running service the collector pays
  what the benchmark doesn't. Those are JMH 1.36 figures. 1.37's gc profiler reads the
  JVM-wide `getTotalThreadAllocatedBytes()`, which counts every thread: the profiler's own,
  which 1.36 left out, and threads that end between its snapshots. Re-measured under 1.37
  (2026-11-04, `jmh/README.md`), the copy is unchanged to within 4 B (+631,528 and
  +4,755,964 B/op), but every absolute figure carries about 10 KB per 1 s iteration spread
  over its ops (+5 B/op on twitter, +46–50 B/op on solana): compare absolute
  `gc.alloc.rate.norm` only within one JMH version.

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

## Benchmark discipline

**Always `-PjmhFork=3` or more, and always run in isolation.** Single-fork results swing
10–20% on JIT inlining luck alone on this codebase — a real 21% win has measured as a
13% loss in one fork. Concurrent builds or a second benchmark run on the same machine
inflate error bars enough to flip close verdicts. Treat any row whose error exceeds ~10%
of its score as contaminated and re-run it alone.

```sh
./gradlew -p jmh jmh -PjmhFork=3 -PjmhIncludes=kindDispatch
```

Each run that writes a row is archived under `jmh/jmh-results/` (outside `jmh/build/`, so
`clean` cannot erase measurement history), and `jmh/build/results/jmh/results.txt` is
re-rendered after each such run as a newest-wins merge across all archived runs, per
benchmark, mode and parameter values, under JMH's parameter columns (`N/A` where a row
has none) — so subset runs converge on a full scoreboard, but rows can be of mixed
vintage, and of mixed harness: the archives through `results-20260816-175731.txt` ran on
JMH 1.36, and later runs on 1.37 (sava-build's default since 21.8.3) unless `-PjmhVersion`
overrides it. Archive stamps are UTC from sava-build 21.8.5, local time before. Delete an
archive file to drop a bad run's rows. Every benchmark cross-checks its variants'
checksums at `@Setup`, and the `jmh` task fails on error at the end of the run: every
benchmark runs, a benchmark that errors (a throwing `@Setup`, a fork that dies) is named
with its parameters and fails the task once the run is over, its rows (a late failure's
short row included) are left out of the archive while the passing benchmarks' rows are
kept and merged, and the run's console output is saved as `jmh/build/results/jmh/output.txt`.
`-PjmhFailOnError=false` turns that failure into a warning; `-PjmhFailFast=true` has JMH
stop at the first error instead, which archives nothing and saves no output.

**Scope the run to the change; don't default to the full suite.** A full-suite
`-PjmhFork=3` run costs hours; a change-scoped `-PjmhIncludes` subset gives
decision-grade rows in minutes (the 2026-07 scan-path A/B ran
`SourceBench.(bytes_reset|chars_reset),IocBench.blockParse` — every touched hot path —
in under five minutes per side). Pick rows by which paths the change touches:
`bytes_reset`/`chars_reset` isolate the two source walks, `blockParse` adds real
`readLong` volume, the dispatch rows only matter for `FieldMatcher`/chain changes.
Reserve the full suite for API-shape verdicts that feed the `jmh/README.md` decision
table.

A same-session control run matters more than a historical baseline: when judging a
change, measure `main` and the change back-to-back on the same machine in the same
session. Comparing against numbers from a prior day has produced wrong verdicts — the
"10–20% InputStream tax" briefly written into `jmh/README.md` was an artifact of
comparing a row against a *different run's* baseline. Pinning that one number down took
**four runs**; the true figure is +3.1%, and the intermediate answers were +19%, +21%,
0%, and +1.4%. Every wrong one came from a row whose error bar was over the 10% rule, or
from a control measured in another session.

"Isolation" includes the machine, not just your own processes. Check `uptime` before
trusting a run: Spotlight indexing and a couple of open JetBrains IDEs have inflated
`bytes_reset` on the solana document by 23% (3899 → 4818 µs) on identical code, with
error bars to match. Note this is invisible without the control row — the absolute
number looked plausible. Contamination also moves between rows run to run (it hit
`stream_reset` in three sessions, then `bytes_reset` in the next), so a row being clean
last time is no reason to trust it this time.

**The criterion is free cores, not load average.** A JMH run here is single-threaded and
forks run one at a time, so it needs *one* core, not an idle machine. This box has 10
(8 performance + 2 efficiency), and a load average is meaningless without that
denominator — worse, during Spotlight indexing load is inflated by I/O wait rather than
CPU (observed 2026-07-25: load 9.0 with roughly 1.6 cores actually busy, so ~8 free).
Read per-process CPU, not just `uptime`:

```sh
uptime
ps -Ao pcpu,comm -r | head -12
```

**A background daemon pegging one core does not invalidate a single-threaded
microbenchmark — measure, then judge by the error bars.** Refusing to run until the
machine is pristine costs more than it saves when eight cores are idle; the 10%-of-score
error rule already catches contamination after the fact, and it catches it *specifically*
rather than by proxy. What actually competes is a workload that wants many cores at once:
your own Gradle build, a test task, a PIT suite, a second benchmark. Keep those off; let
`spotlightknowledged.updater` have its core.

Sharpen the judgment with what the run reports rather than what the machine looked like
beforehand — an error bar over 10% of score, or the same row disagreeing across forks,
is the signal to re-run. The known distortions still stand as priors: open JetBrains IDEs
are the largest lever a human controls (one measured 50% → 8.5% CPU on close), and the
23% `bytes_reset` inflation on record came from IDEs *plus* indexing on a far busier
machine than one hot daemon.

**`spotlightknowledged.updater` does not "finish" — don't wait it out.** It starts at
boot and can sit pegged near 100% indefinitely (observed alive 11d22h *and* hot), so
treating it as a transient burst to be waited through stalls indefinitely. If it does
need clearing, `sudo killall spotlightknowledged.updater` (launchd respawns it) or
suspending indexing around the run with `sudo mdutil -a -i off` … `sudo mdutil -a -i on`
both work — but both need sudo, so they belong to the human, not the agent, and neither
is a precondition for measuring.

Send a long run's output straight to a file — never through `tee` or a filter, for the
same reason a long fuzz campaign doesn't.

**While a run is pending or measuring, make only cheap edits.** Docs, comments, and code
you will compile later are fine; a Gradle build, a test task, or a PIT suite is not — it
lands in whichever row happens to be measuring, and since contamination moves between
rows the damage is not even reproducible.

**A benchmark's input alphabet is part of its design, not a detail.** Where a
candidate's cost depends on a branch, the *distribution* of inputs decides whether
that branch predicts — and a generator written for convenience will quietly pick the
friendly distribution. `EscapeBench` originally built inputs from `'a' + rnd(26)`;
every character landed above the `c < 0x5D` guard of a candidate lookup table, so the
guard was always false, perfectly predicted, and the table never read. That reported a
2.9× win for a change that is 8–9% **slower** on realistic mixed-case text. The tell
was a third variant behaving identically to the shipped code when it should have been
faster — a result that only makes sense if the thing being measured wasn't what the
name said. When a candidate branches on character values, ranges, or lengths, add a
shape whose distribution *straddles* the branch, and one at each extreme: predictable-
true and predictable-false both flatter it, and the realistic middle is where it is
worst.

Do not invent a mechanism to explain a contaminated row. The bogus solana stream tax got
a confident, plausible explanation — a "large-object ZGC allocation path" — that was pure
fiction, and it survived precisely because it sounded like an answer. If the error bar is
over the threshold, there is nothing to explain yet.

Allocation is measurable even when the machine is noisy, and it can be the whole story:
`-prof gc` reports `gc.alloc.rate.norm` (bytes per op), which one JMH 1.36 run read to
±0.009 B/op. It is not proof against contention, though. Each iteration carries a fixed
cost that is spread over its ops, so the figure moves with the op count, and contention
moves the op count. Under 1.36 that cost was the benchmark thread's per-iteration result
objects, a few hundred bytes; 1.37 also counts the profiler's own thread, about 10 KB. On
a loaded machine (2026-11-04), twitter's ~2,000 ops per 1 s iteration still read to
±0.04–0.3 B/op under 1.37, but solana's ~200 read to ±7 B/op. A delta between two rows
cancels the cost only as far as their op counts match: what remains is about 10 KB times
the difference of their per-op times in seconds, which left 4 B on solana's copy, whose
rows differed by 0.4 ms/op. Reach for it whenever an API might be paying in GC rather
than in latency — the stream source ties on score and allocates 22× more.
