# What the ratchet cannot see here

This repo's instance of the inventory sava-build's `HARDENING.md` asks every
consuming repo to keep. The generic edges live there; this file names the
*local* ones, so that a green `hardeningCertify` — every suite freshly
observed and clean against `json-iterator/config/pitest/` — is read as exactly
what it proves and no more. The process contract itself is in `AGENTS.md`
§"Verification & the mutation ratchet"; this is the bound on it.

## The mutator set

`STRONGER` on all three suites, plus `EXPERIMENTAL_NAKED_RECEIVER` on
`iterator` only (trialed 2026-07-22: 16 mutants, four of them genuinely
untested skip-branch positions in the `readXOr` defaults; zero fires in
`numbers`/`util`, so it is not enabled there and dropped fluent calls in
those two suites are invisible).

`EXPERIMENTAL_BIG_INTEGER` is **off**, trialed 2026-07-21 across all three
suites with zero fires (1904/326/335 generated, unchanged). The library
constructs `BigInteger`/`BigDecimal` from parsed characters and never does
arithmetic on them, so there is nothing for those mutators to rewrite. Each
`pitest<Suite>` run re-checks that from the other direction by scanning the
recompiled constant pools for arithmetic calls on those types; it is silent
on all three suites today. Deliberately **no** `declineMutator` record — a
decline is reported stale when nothing is left for it to suppress, so
recording one here would add a warning rather than silence one. Numbers for
both trials are in `json-iterator/config/pitest/README.md`.

PIT 1.30.2 (sava-build 21.8.7) added a JSpecify filter, on by default, that drops
`NULL_RETURNS` mutants from methods under a `@NullMarked` default — on the method, its
class, an enclosing class, or the package's `package-info` — before they run. Nothing
here is annotated, so the filter removes nothing: every `NullReturnValsMutator` mutant
stays in the population and is `KILLED`, and none is an accepted row — so the
unmatched-accepted-row check that would announce a filtered-away acceptance can never
fire here. A `@NullMarked` arriving in any main or test source (the PIT recompile merges
the same-package test sources into one root, and JUnit already makes `org.jspecify`
readable) would silently remove those kills; the only trace would be the population
line, which reads a git-ignored machine-local stash, so a fresh clone sees nothing.
`jspecifyGuardPitest`, ahead of every PIT suite, therefore fails the build when a class
in the recompile (`build/mutation-classes`, the classes the filter reads) carries an
`org.jspecify.annotations` annotation: the whole family, since which of them the filter
reads is PIT's to widen. So adopting JSpecify here starts by deciding the filter, not by
losing kills. A `module-info` `@NullMarked` cannot reach PIT here, because the recompile
strips `module-info`.

## The class path is PIT's world

The tasks run on the module path; PIT minions run on the class path. A
`module-info` `provides` clause is invisible to a minion, and a
test-resources `META-INF/services` is invisible to the module-path `test`
task — so no *single* set of assertions holds in both worlds, but a harness
that probes `ServiceLoader` and branches its assertions passes
deterministically in each. `TestParserFactoryLoading` is the local instance:
class-path minions see its test-resources providers and kill the whole
`loadParser` pipeline; the module-path `test` task asserts the no-provider
error. (This family spent three weeks accepted as "unreachable in-harness"
before that harness was tried — the missing capability named in the
acceptance was larger than what the kill needed.) A real main-source
provider would still need the dual declaration — `module-info` *and*
`META-INF/services`.

## Cached initialization needs a fresh construction oracle

Public lookups read `JHex` and `ValueType` tables initialized before PIT
activates mutants. That can hide broken builders even when public lookup
assertions cover every table entry. `TestLookupTableInitialization` calls
the private builders reflectively inside each test and checks the returned
arrays against independent mappings. These are testable lifecycle gaps,
not equivalent mutations or permanently unkillable initializers. Keep that
fixture aligned if helper signatures or module access change.

## PIT block coverage cannot see throw-terminated blocks

Coverage probes sit at block *ends*, so a `return f(...)` whose call throws
for every input reaching it never registers — the line reads `NO_COVERAGE`
under any test, and its return-value mutants are permanently unexercisable.
`DoubleParser.parse`'s sign and exponent bail-outs are this shape, each executed
by a test asserting the throw's contract. Consequences: a `NO_COVERAGE` row is not
proof no test reaches the line, and the NC→SURVIVED "trap" concern is void
for these blocks — the mutants cannot become `SURVIVED`, because that would
require the block to complete.

## Kills come only from `targetTests`

Every suite targets `systems.comodal.jsoniter.Test*` plus
`systems.comodal.jsoniter.*SeedReplayTest`. Two consequences:

- **The JMH benchmarks kill nothing.** They live in the `jmh` composite build
  (`jmh/`), which is neither mutated nor a source of kills. Code exercised
  only by a benchmark reads as `NO_COVERAGE` no matter how hard the benchmark
  drives it.
- **Test helpers are not mutated but are not covered either.** The
  `systems.comodal.jsoniter.factories.*` test package (plural — distinct from
  the mutated main package `systems.comodal.jsoniter.factory.*`, singular)
  supplies the parameterized byte-array / char-array / stream sources. A bug
  in a factory shows up as every parameterization silently exercising the
  same path, which no mutant can report.

Fuzzing is deliberately explicit and local: `fuzzAll` derives all four
registered targets from the registrations, so it cannot drift from a
hand-written task list. Its receipt lands at
`json-iterator/.pitest-history/local-fuzz.tsv`
— deliberately outside `build/`, so it survives `clean`. It is still git-ignored
machine-local state, so it is durable
against the build, not against the machine. Under sava-build's
`tools/local-fuzz.sh --release` durability stops being anyone's problem here:
the runner hashes this repo's receipt into an immutable run bundle under
sava-build's `build/hardening/local-fuzz-runs/`, retained by the sava-build
release owner outside the tree it certifies. A campaign run standalone from
here is retained by nobody beyond this machine. The certification receipt also
lands outside `build/`, at
`json-iterator/.pitest-history/pitest-certification.tsv`, and survives `clean`. A new attempt
retains the last successful TSV with a sibling `.running` marker that makes
it historical. Failure retains that marker with the refusal reason; success
replaces the TSV and clears the marker. Preserve completed receipts with the
release record before a later successful run replaces them. The installed
`hardeningHelp` owns the receipt schemas and marker-state details. The recorded
release budget is
`-PmaxFuzzTime=500` per target at `-PmaxParallelFuzzTargets=3`, the owner's budget for
every repository (2026-12-11); the baseline measured at that budget is below, and three
of the four targets buy no new coverage past it.
There is no GitHub fuzz workflow: `.github/workflows/fuzz.yml` was deleted on
2026-08-03, so a campaign happens only when someone runs one. Between
campaigns, `check`'s seed replay guards inputs already found — never the code
that changed since.

- **Three of the four targets are effectively saturated; don't budget hours of
  wall clock.** Re-measured 2026-12-13 at 500s per target, width 3, 223M
  executions total, zero findings: `fuzzJson` 502/2996, `fuzzDouble` 415/896,
  `fuzzInstant` 339/875, `fuzzNumber` 688/1679. `fuzzDouble`, `fuzzInstant` and
  `fuzzNumber` ended where they started, and where the 2026-12-03 campaign (600s per
  target, width 1) had ended; `fuzzJson` moved from 2992 features to 2996 with its
  edges flat. On 2026-08-16 (502/2981, 415/896, 339/875, 387/864) every target had
  gained edges over the
  2026-08-05 figures (472/2864, 403/963, 326/832, 374/831) and **that is not
  exploration** — the UTF-8 validation added branches to `BytesJsonIterator`,
  which all four harnesses parse through, so the new edges are new code rather
  than new reach. Read a coverage jump against what changed in main before
  reading it as progress. `fuzzJson` is still the one that explores;
  its exec rate is not comparable across the two August campaigns because the
  2026-08-16 one ran on a contended machine. Budget accordingly: more time buys
  almost nothing on instant and number, and new coverage there needs a harness or
  oracle change rather than a longer run — which is exactly what the non-UTF-8
  invariant was (`JsonFuzz` holds everything the walk consumed to well-formed UTF-8,
  unless a container was skipped at the depth limit;
  `TestMultiByteScanEdges.test_lead_byte_cannot_swallow_the_closing_quote` has the finding
  behind it). On 2026-12-23 `fuzzJson` also began to compare `skip()` between the two
  sources, so its earlier figures are not comparable with later ones.
  `fuzzNumber` had such a change on 2026-12-02: it now also checks
  `readUnscaledAsLong` against `BigDecimal` and `readBigDecimalDropZeroes`, and its
  `maxLen` went from 64 to 256, past the byte readers' 64-char starting buffer. It
  reached 688/1678 in 300s that day, so its August figures are not comparable with
  later ones.
  **The width is 3.** The 2026-12-13 figures were measured with `fuzzDouble`, `fuzzJson`
  and `fuzzInstant` running at once and `fuzzNumber` alone after them, so a campaign
  at another width is not comparable against them — libFuzzer's exec rate, and
  therefore its coverage curve, is sensitive to contention. The three ran at 154k, 40k
  and 235k executions a second, against 158k, 39k and 240k one at a time on 2026-12-03,
  and `fuzzNumber`, alone both times, at 17k against 20k: similar throughput, from two
  campaigns that cannot isolate what sharing the machine costs.
  The 500s legs at width 3 are the pre-release ritual; treat a *longer* run as a
  decision needing a reason.

The fuzz targets contribute in one direction only: each registered target's
class is auto-excluded from every suite's mutant population, while its
generated `<Harness>SeedReplayTest` joins `targetTests` as a killer. So
landing a new seed can flip `NO_COVERAGE` rows to `SURVIVED` — behavior that
was never observed, now observed and undetected. Triage those; don't refresh
them away.

## Excluded classes

Two categories, and only the second is a hole:

- **Partition handoffs.** `iterator` excludes `DoubleParser` (owned by
  `numbers`) and `JHex`/`JIUtil`/`InstantParser`/`FieldMatcher` (owned by
  `util`). Every one of those is mutated by a sibling suite, so the exclusion
  audit subtracts them and they are covered, not skipped.
- **One declined opt-out: `PowersOfFive`.** No suite targets it. Constant
  power-of-five tables produce slow, low-value mutants, and a wrong table
  entry surfaces as a killed `DoubleParser` mutant in `numbers` — recorded
  with `declineExclusionAudit` in `json-iterator/build.gradle.kts` so the
  decision keeps earning itself rather than reading as a forgotten glob.

There are no temporary package gaps: `iterator`'s `systems.comodal.jsoniter.*`
catch-all spans package separators, so the `…jsoniter.factory` sub-package is
mutated rather than skipped, and `PowersOfFive` is the only class no suite
owns.

The audit has three surfaces and only the third can fail a build. It runs
inside each real `pitest<Suite>` execution and, statically, in
`pitest<Suite>Debt` whenever a prior run left recompiled classes behind — both
advisory. Whole-population `mutationOwnershipAudit` **fails**: it enumerates
every compiled production class and throws on an unowned class, a reason-less
decline, or a decline gone stale. It is a mandatory leg of `hardeningCertify`
and reachable from neither `check` nor `qualityGate`, so run it directly when
changing a glob. These notes do not waive it — the `PowersOfFive`
`declineExclusionAudit` is what keeps the population complete, not merely what
silences a warning. Widening a glob without reading its output is how this
list goes stale.

One gap no exclusion shows: PIT makes no mutants in a lambda held in a static field
unless the field's type is one of the JDK's functional interfaces. That still applies to
`DECODE_BASE64`, `READ_BIG_DECIMAL_FUNCTION` and `READ_BIG_INTEGER_FUNCTION` in
`BaseJsonIterator`, which only their tests guard. Logic worth mutating goes in a method
that is not private.

## No ArcMutate acceleration here

The Sava OSS certificate committed at sava-build's root is scoped by Java
package (`packages=software.sava.*`). Every class this repo mutates is
`systems.comodal.jsoniter.*`, so the package leg of the eligibility test
fails — the shared `software.sava` Maven group is not the scope field, and
package scope alone would not be enough anyway. Do not copy
`arcmutate-licence.txt` here: activation is presence-based, with no scope
check in the plugin. The dependency verification policy trusts no key for
`com.arcmutate`, so a copy puts `com.arcmutate:base` on the `pitest`
configuration every suite launches PIT from, and strict resolution refuses it
(`resolveVerificationTools` refused `com.arcmutate:base:1.7.2` and its parent
POM with a dummy licence on 2026-11-02). A lenient run, as every
`-PsavaBuildLocalRepo` command is, only reports that refusal; there the
toolchain sidecars, which record ArcMutate as absent, are what announce it
(below, "Mutation provenance is bound to the recorded toolchain"). A regeneration
run with a licence present would draft that trust back, so a `com.arcmutate`
rule in a policy diff is this decision being overturned, never routine.
Every suite runs on open-source PIT and re-earns each status from scratch —
which is what `hardeningCertify` forces even where history *is* available.
`.pitest-history/` stays in `.gitignore` regardless: the verify's run-to-run
status stash lives there.

A suite that got faster without getting narrower is therefore always a bug
report here. PIT's own `Total` line read 18 s for `util` (420 mutants) and 73
to 99 s for `iterator` (2030) on 2026-12-02, and 23 s for `numbers` (326) on
2026-11-10, all on PIT 1.30.2; Gradle adds its startup on top. Other runs that
day took up to 140 s for `iterator` and 37 s for `util` on a machine busy with
other work. Read a "faster without narrower" run against these figures.

- **Mutation provenance is bound to the recorded toolchain.** All three suites
  carry the paired record — `<suite>-pitest-version` and
  `<suite>-pitest-toolchain.tsv` — and `pitest<Suite>BaselineRebase` is the only
  thing that moves it; `git log -- 'json-iterator/config/pitest/*-pitest-*'` lists the
  transitions, and from 21.8.7 on each one's message records what its review run
  showed (the 1.30.0 transition, 1ea55f2, retained every accepted row with the CSVs
  unchanged; its message says nothing). The sidecars record
  ArcMutate as `absent` on all three — the machine-checked form of the namespace
  decision above, so a certificate appearing at this repo's root
  would now be an announced toolchain transition rather than silent population churn.

## The same-key swap

Baselines are keyed line-lessly (`class,method,mutator,STATUS`), so killing
one mutant and introducing another at the same key in one change leaves the
multiset unchanged and the new mutant inherits the old acceptance. The only
trace is the line-drift advisory. This is a deliberate trade, documented in
`json-iterator/config/pitest/README.md`; it is listed here because it is a
thing a clean run does not
rule out.

## Nothing here is generated or reflective

No annotation processors, no generated sources, no reflective dispatch in
main beyond the `ServiceLoader` path above. If that changes, the new code
carries its correctness on its own tests, not on this ratchet — and this
section is where that gets written down.
