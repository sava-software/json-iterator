# JMH Benchmarks

Benchmarks for the inversion-of-control (IOC) parsing APIs: the char-buffer
`fieldEquals` chains versus the `FieldMatcher` / `matchString` dispatch added
on `feat/new-ioc`.

## Running

This directory is a standalone Gradle build that includes the library build
from `..`, so benchmarks always run against the local sources.

```sh
cd jmh
../gradlew jmh                                    # everything, quick-look defaults (1 fork)
../gradlew jmh -PjmhFork=3 -PjmhIncludes=enumValues,kindDispatch   # decision-grade subset
```

Configuration comes from the shared `software.sava.build.feature.jmh`
convention plugin (pinned to the published sava-build in this build's
`build.gradle.kts` plugins block, kept in step with the root `settings.gradle.kts`;
the JMH Gradle plugin declared beside it follows `jmh-gradle-plugin` in sava-build's
`gradle/libs.versions.toml` instead, and the feature refuses an older one;
`-PsavaBuildLocalRepo` overrides the feature with a local test-repo publish — see the
root's `gradle/verification/README.md`). Every
default it sets is overridable per invocation: `-PjmhFork`, `-PjmhIncludes`,
`-PjmhWarmupIterations`, `-PjmhWarmup`, `-PjmhIterations`,
`-PjmhTimeOnIteration`, `-PjmhFailOnError`, `-PjmhFailFast`, `-PjmhVersion` (the JMH
harness: 1.37 by default, and the only version whose whole dependency graph the root's
verification policy covers), and `-PjmhJvmArgsAppend="<flag> <flag>..."` — the last
replacing the service flag set wholesale (e.g. to A/B the GC). For anything
the extension does not expose (profilers, output formats), build the fat jar
once and drive JMH directly. Each Gradle run that writes a row has its results
table archived under `jmh-results/` (in the project directory, outside `build/`,
so `clean` cannot erase measurement history) and its console output saved as
`build/results/jmh/output.txt`, and `build/results/jmh/results.txt` is then
re-rendered as the merge of all archived runs (newest row wins per benchmark,
mode and parameter values, under JMH's parameter columns) — so subset runs
converge on a full scoreboard. The
archive is the source of truth: delete an archive file to drop a bad run's
rows from the next merge, and mind that rows can be of mixed vintage, and of
mixed harness: the archives through `results-20260816-175731.txt` ran on
JMH 1.36, and later runs on 1.37 unless `-PjmhVersion` overrides it. Archive
stamps (`results-<yyyyMMdd-HHmmss>.txt`) are UTC from sava-build 21.8.5, local
time before.

```sh
../gradlew jmhJar
java -XX:+UseCompactObjectHeaders -Xms2g -Xmx2g -XX:+AlwaysPreTouch \
  -XX:+PerfDisableSharedMem -XX:+UseZGC \
  -jar build/libs/json-iterator-jmh-jmh.jar 'MigrationBench' -f 3 -wi 5 -w 1s -i 6 -r 1s -foe true
```

The Gradle `jmh` task passes this flag set to the forked benchmark JVMs by
default — compact object headers (product since JDK 25), generational ZGC
(what the consuming sava services run), a pinned pre-touched heap, and
`-XX:+PerfDisableSharedMem` — to replicate the long-running-service JVM the
library targets. Direct jar runs must pass the flags themselves as above;
JMH forks inherit the parent JVM's flags, so placing them before `-jar`
covers the forked benchmark JVMs too.

The first argument is a regex over benchmark names (e.g. `'dispatchTwitter'`,
`'blockParse_matcher$'`).

The benchmark toolchain requires JDK 27. Install it locally; automatic JDK downloads
are disabled for this build. Gradle normally detects installed JDKs. If yours is
outside its search locations, configure the path in `~/.gradle/gradle.properties`
so machine-specific locations stay outside this repository:

```properties
org.gradle.java.installations.paths=/absolute/path/to/jdk-27
```

On macOS, the path ends in `Contents/Home` inside the JDK bundle. This selects the
benchmark toolchain; the Gradle daemon may use another supported JDK.

**Always compare with at least `-f 3`, and run in isolation.** Single-fork
results on this codebase swing 10–20% on JIT inlining luck alone — a real 21%
win has measured as a 13% loss in one fork. Concurrent builds or other
benchmark runs on the same machine inflate error bars enough to flip
close verdicts (a ±134 error that was really ±8 in isolation has happened);
treat any row with an error above ~10% of its score as contaminated and
re-run it alone. Every benchmark's `@Setup` cross-checks that all variants of
a workload produce identical checksums, and a disagreement throws. The direct
run above passes `-foe true`, so JMH stops there. The Gradle `jmh` task instead
fails on error at the end of the run: every benchmark runs, a benchmark that
errors (a throwing `@Setup`, a fork that dies) is named with its parameters and
fails the task once the run is over, its rows are left out of the archive while
the passing benchmarks' rows are kept and merged, and the console output is
saved as `build/results/jmh/output.txt`. `-PjmhFailOnError=false` turns that
failure into a warning; `-PjmhFailFast=true` has JMH stop at the first error
instead, which archives nothing and saves no output.

**Scope the run to the change; don't default to the full suite.** A full-suite
`-PjmhFork=3` run costs hours; a change-scoped `-PjmhIncludes` subset gives
decision-grade rows in minutes (the 2026-07 scan-path A/B ran
`SourceBench.(bytes_reset|chars_reset),IocBench.blockParse` — every touched hot path —
in under five minutes per side). Pick rows by which paths the change touches:
`bytes_reset`/`chars_reset` isolate the two source walks, `blockParse` adds real
`readLong` volume, the dispatch rows only matter for `FieldMatcher`/chain changes.
Reserve the full suite for API-shape verdicts that feed the migration decision
table below.

### Machine isolation

"Isolation" includes the machine, not just your own processes. Check `uptime` before
trusting a run: Spotlight indexing and a couple of open JetBrains IDEs have inflated
`bytes_reset` on the solana document by 23% (3899 → 4818 µs) on identical code, with
error bars to match. Note this is invisible without a same-session control row — the absolute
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

## Benchmarks

- **`IocBench`** — primitive comparisons over two real documents (a ~4.7 MiB
  Solana `getBlock` response, gzipped in resources, and a ~600 KiB twitter
  search response): field-name delivery (`fieldWalk*`: char IOC), dispatch at
  94 field names (`dispatchTwitter*`:
  linear char chain vs `FieldMatcher`, byte and char inputs), string-value
  dispatch (`valueDispatch*`: `matchString` vs `applyChars` +
  `FieldMatcher.match`), and a sava-style selective DTO parse (`blockParse*`:
  chain vs matcher vs masked early-out).
- **`MigrationBench`** — end-to-end before/after models of the real parser
  shapes found in `sava` and `idl-src-gen`, including realistic value
  consumption that dilutes pure dispatch wins: `txMetaWalk` (13-field TxMeta
  chain), `enumValues` (3-name Commitment-style enum), and `kindDispatch`
  (30-name Codama `"kind"` discriminator).
- **`SourceBench`** — prices the four data sources `JsonIterator` accepts
  (`byte[]`, `String`, `char[]`, `InputStream`) over one identical field-name
  walk, so each pairwise delta isolates a single cost: iterator allocation, the
  `getBytes()` encode, the char path, and the stream copy.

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

## Data source decision table

Measured 2026-07-13 (`-PjmhFork=3`, 24 samples, same machine and flag set as
below) over the same two documents. **Feed `byte[]`.** The deltas below are all
against `bytes_reset` — one iterator, `reset(byte[])` per document.

The two documents differ in the way that turns out to matter most: twitter is
631 KiB and **15.1% non-ASCII**, so its `String` is UTF-16-backed; solana is
4.7 MiB and **pure ASCII**, so its `String` is Latin-1 compact.

| Source | twitter µs/op | solana µs/op | vs `byte[]` | Verdict |
|---|---|---|---|---|
| `bytes_reset` — reuse one iterator | 450 ± 5 | 3923 ± 77 | — | **The shape to write.** |
| `bytes_parse` — fresh iterator per document | 448 ± 3 | 3917 ± 55 | 1.00× / 1.00× | **Iterator reuse buys nothing** at document scale — allocation amortizes to noise across a 600 KiB+ parse (a dead tie on both documents, across two runs). `reset()` only matters for high rates of *small* documents |
| `string_parse` — `parse(String)` | 1139 ± 34 | 5225 ± 180 | **2.53× / 1.33×** | **Never feed a `String`.** See below |
| `string_toChars` — `parse(str.toCharArray())` | **560 ± 21** | 5600 ± 268 | 1.24× / 1.43× | The *other* road out of a String, and on UTF-16 content it beats `parse(String)` by **2.03×**. See below |
| `chars_reset` — reuse one chars iterator | 495 ± 6 | 4699 ± 302 | 1.10× / 1.20× | The char-path tax: 16-bit words scan half the payload per load. Real, but an order of magnitude smaller than the String tax |
| `stream_reset` — `reset(InputStream)` | 455 ± 0.3 † | 4148 ± 147 † | **1.03× / 1.03×** | Only ~3% in *latency* — but it allocates a full-document copy per call, and that cost lands on the collector, not the clock. See below. There is **no incremental parse** — the stream is read to EOF and the resulting array is iterated |

† The stream rows come from a dedicated same-session control run (`-PjmhFork=5`,
`SourceBench.(stream_reset|bytes_reset)`, 40 samples), whose own `bytes_reset` baseline
was 441 ± 0.5 / 4023 ± 125 — that run's pairing is what the 1.03× is computed from, not
a cross-run comparison against the table above.

### The String tax is an encode, not a copy — and which conversion is expensive depends on the String

`parse(String)` routes through `String.getBytes()`. When the String is
UTF-16-backed — which any non-ASCII content forces — that is a full UTF-8
*encode*, not a memcpy. Subtracting the walk from each row isolates the two
conversions, and they invert between the documents:

| conversion | twitter (UTF-16 String) | solana (Latin-1 String) |
|---|---|---|
| `getBytes()` — `string_parse` − `bytes_parse` | **691 µs** (UTF-8 encode) | 1308 µs (near-memcpy) |
| `toCharArray()` — `string_toChars` − `chars_reset` | **65 µs** (straight copy) | 901 µs (Latin-1 → UTF-16 inflate) |

Each String pays whichever conversion runs against the grain of its own backing.
A UTF-16 String yields chars almost free and must transcode to yield bytes; a
Latin-1 String yields bytes almost free and must inflate to yield chars.

### The stream source's cost is GC, not latency

`parse(InputStream)` and `reset(InputStream)` both call `readAllBytes()` and
iterate the resulting array — there is no incremental parse. The `-prof gc` run
(`SourceBench.(stream_reset|bytes_reset)`, `-f 3`) prices that copy exactly:

| | `bytes_reset` | `stream_reset` | delta | document size |
|---|---|---|---|---|
| twitter alloc/op | 30,336 B | 661,864 B | **+631,528 B** | 631,515 B |
| solana alloc/op | 575,858 B | 5,331,826 B | **+4,755,968 B** | 4,755,919 B |

One full-document copy per call, to within ~50 bytes (±0.009 B/op error).
These figures, like the allocation rates, GC counts and GC times below, are
JMH 1.36's. JMH 1.37's gc profiler reads the JVM-wide
`getTotalThreadAllocatedBytes()`, which counts every thread: the profiler's
own, which 1.36 left out, and threads that end between its snapshots.
Re-measured under 1.37 on 2026-11-04 (`-f 3`, direct jar run, 1 s
iterations):

| | `bytes_reset` | `stream_reset` | delta |
|---|---|---|---|
| twitter alloc/op | 30,341 B (±0.3) | 661,869 B (±0.04) | **+631,528 B** |
| solana alloc/op | 575,908 B (±7.1) | 5,331,872 B (±7.1) | **+4,755,964 B** |

The delta, the copy itself, is unchanged: to the byte on twitter, and to
within 4 B on solana. Each absolute figure rose by about 10 KB per 1 s
iteration spread over that iteration's ops: +5 B on twitter (~2,000 ops per
iteration) and +46–50 B on solana (~200). Under 1.36 the fixed cost was the benchmark
thread's per-iteration result objects, a few hundred bytes. Because that cost is fixed per
iteration, its per-op share moves with the op count, and contention moves the
op count: this run was on a loaded machine, and solana, whose scores erred by
±14–15%, read to ±7 B/op where twitter stayed within ±0.31. A delta cancels
the cost only as far as its two rows' op counts match. What remains is about
10 KB times the difference of their per-op times in seconds, which is solana's
4 B here, since its rows differed by 0.4 ms/op. So compare absolute
`gc.alloc.rate.norm` only within one JMH version, and expect 1.37 figures to
sit a little higher the fewer ops an iteration runs.

The trap is that **this barely shows up in the parse timing.** A same-session control
run puts the latency cost at just **+3.1%, identically on both documents** (455 vs 441 µs
on twitter; 4148 vs 4023 µs on solana) — while twitter's allocation rate goes from 62 to
1367 MB/s (22×), its GC count from 6 to 162, and its GC time from 5 ms to 213 ms (43×).
The stream source doesn't pay for the copy in latency; it hands the bill to the
collector. In the long-running service this library targets, that is the cost that
matters, and it is exactly the cost a benchmark score hides.

Getting that 3% took four runs, and the three before it were wrong in instructive ways —
they variously showed the tax at +19%, +21%, and 0%, always in rows whose error bars were
over the contamination threshold. Two of those bogus figures reached these docs before
being caught: the "10–20% InputStream tax" briefly written here was an artifact of
comparing a row against a *different run's* baseline. If a row's error exceeds ~10% of its score, it is not a number; and a
mechanism invented to explain such a row (a "large-object ZGC path" was the story here)
will sound perfectly plausible and be entirely fictional.

If you have an `InputStream`, read it yourself and keep the array; feeding the
stream to the iterator on every document buys nothing and allocates a copy of it.

Two rules follow:

1. **Don't create the `String` at all.** Parse the bytes as they came off the
   wire. `parse(String)` is a convenience for tests and the REPL, not a hot path.
2. **If you are already holding a `String`, feed `toCharArray()` — unless you
   know the content is pure ASCII.** On UTF-16 content the char path wins 2.03×
   (560 vs 1139 µs) because the 65 µs copy plus the char path's 10% scanning tax
   is nowhere near the 691 µs encode. On pure-ASCII content `getBytes()` is
   better by ~7% (5225 vs 5600 µs, overlapping intervals — call it a wash), since
   there the inflate is the expensive direction. **Do not repeat "narrow to bytes
   once" as general advice**: it holds only when the bytes never became a String.

## Migration decision table

Measured 2026-07-12 on an Apple Silicon macOS box: one isolated full-suite
run (`../gradlew jmh -PjmhFork=3`, 24 samples per benchmark), JDK 27 EA (the
library targets 25), under the default service flag set above (ZGC, compact
headers, pinned pre-touched heap); treat the ratios as the signal, not the
absolute numbers. "Before" is the pattern as it exists in sava / idl-src-gen
today; "after" is the FieldMatcher migration. Two history notes: these
numbers postdate the `FieldMatcher` hash moving to `VarHandle` word loads
(the earlier byte-at-a-time hash lost several comparisons), and the earlier
G1 baseline produced the same dispatch verdicts but larger margins on the
small-win rows — the big wins are GC-robust, the ~3–5% wins are not.

| Pattern (survey → benchmark) | Before µs/op | After µs/op | Verdict |
|---|---|---|---|
| Large value union, 37–52 branches (`IxError`, `TransactionError`) → `dispatchTwitter` | 1074 ± 20 (linear char chain) | 646 ± 22 (matcher) | **Migrate — biggest win (~40%; ~33–45% across GC/runs)** |
| Kind dispatch, 30 names (`TypeNode`/`ValueNode`) → `kindDispatch` | 571 ± 16 (`readString` + String switch) | 512 ± 4 (`matchString`) | **Migrate — ~10% and zero allocation** |
| String-value dispatch plumbing → `valueDispatchTwitter` | 881 ± 19 (`applyChars` + `match`) | 806 ± 23 (`matchString`) | **Prefer `matchString` (~8%)** where the unrecognized text isn't needed; `applyChars` + `match` remains the fallback-preserving form |
| Wide DTO with real value reads, 13 fields (`TxMeta`) → `txMetaWalk` | 2856 ± 49 (char chain) | 2838 ± 80 (matcher) | **Migrate for code shape** — a wash to ~3% depending on GC/run; value consumption dominates |
| Small enum, 3 names (`Commitment`, `RpcEncoding`) → `enumValues` | 468 ± 12 (char chain) | 481 ± 5 (`matchString`) / 748 ± 8 (`applyChars` + `match`) | **Keep the chain — a ~3% edge with overlapping CIs, effectively a tie.** No performance reason to migrate tiny enums, and no penalty if one is migrated for consistency. `applyChars` + `match` stays clearly worst at this size |
| Selective parse early-out → `blockParse_matcherMasked` | 2544 ± 27 (matcher) | 2537 ± 65 (masked) | **Within error this run; ≤3% at best** — worth it only where the wanted set is small and objects are large |

The char `fieldEquals` chain API is deliberately **not** deprecated — it
remains the fastest dispatch for small field/value sets. There is no public
byte-chain surface: end-to-end it tied the char chain and lost to the
matcher, which reuses its zero-copy plumbing internally.

## Migration examples

Concrete before/after shapes for each row of the table and each deprecated
method, modeled on the real call sites in sava and idl-src-gen.

### Value unions — chain in a `CharBufferFunction` → `FieldMatcher.match`

The call site (`ji.applyChars(PARSER)`) is unchanged; only the function body
migrates, which preserves span access for the unknown-value fallback:

```java
// before — sava's TransactionError.PARSER, 37 branches
static final CharBufferFunction<TransactionError> PARSER = (buf, offset, len) -> {
  if (fieldEquals("AccountInUse", buf, offset, len)) {
    return AccountInUse.INSTANCE;
  } else if (fieldEquals("AccountLoadedTwice", buf, offset, len)) {
    return AccountLoadedTwice.INSTANCE;
  } // ... 34 more branches ...
  else {
    return new Unknown(new String(buf, offset, len));
  }
};

// after — one O(1) lookup, variants indexed in declaration order
private static final FieldMatcher ERRORS = FieldMatcher.of("AccountInUse", "AccountLoadedTwice" /* , ... */);
private static final TransactionError[] VARIANTS = {AccountInUse.INSTANCE, AccountLoadedTwice.INSTANCE /* , ... */};

static final CharBufferFunction<TransactionError> PARSER = (buf, offset, len) -> {
  final int i = ERRORS.match(buf, offset, len);
  return i < 0 ? new Unknown(new String(buf, offset, len)) : VARIANTS[i];
};
```

### Kind / discriminator dispatch — `readString()` + String switch → `matchString`

```java
// before — idl-src-gen's Codama node dispatch: allocates a String per node
return switch (ji.skipUntil("kind").readString()) {
  case "numberTypeNode" -> NumberTypeNode.parse(ji);
  case "structTypeNode" -> StructTypeNode.parse(ji);
  // ... ~28 more ...
  default -> throw new IllegalStateException("Unhandled kind.");
};

// after — allocation-free int switch; -1 covers unknown values and JSON null
private static final FieldMatcher KINDS = FieldMatcher.of("numberTypeNode", "structTypeNode" /* , ... */);

ji.skipUntil("kind");
return switch (ji.matchString(KINDS)) {
  case 0 -> NumberTypeNode.parse(ji);
  case 1 -> StructTypeNode.parse(ji);
  default -> throw new IllegalStateException(ji.currentBuffer());
};
```

`matchString` consumes the value, so callers that must report or wrap the
unrecognized text should stay on `applyChars` + `FieldMatcher.match` (previous
example) instead.

### Wide DTO field dispatch — `FieldBufferPredicate` chain → matcher `testObject`

```java
// before — sava's TxMeta-style parser, 13 branches
private static final ContextFieldBufferPredicate<Parser> META_PARSER = (p, buf, offset, len, ji) -> {
  if (fieldEquals("fee", buf, offset, len)) {
    p.fee = ji.readLong();
  } else if (fieldEquals("preBalances", buf, offset, len)) {
    p.preBalances = parseLamportBalances(ji);
  } // ... 11 more ...
  else {
    ji.skip();
  }
  return true;
};
ji.testObject(parser, META_PARSER);

// after — indices follow the matcher's declaration order
private static final FieldMatcher FIELDS = FieldMatcher.of("fee", "preBalances" /* , ... */);

private static final ContextFieldIndexPredicate<Parser> META_PARSER = (p, fieldIndex, ji) -> {
  switch (fieldIndex) {
    case 0 -> p.fee = ji.readLong();
    case 1 -> p.preBalances = parseLamportBalances(ji);
    // ...
    default -> ji.skip(); // unknown fields; strict parsers throw here instead
  }
  return true;
};
ji.testObject(parser, FIELDS, META_PARSER);
```

Aliased names (idl-src-gen accepts `"type"` or `"kind"` for the same field)
need no special support: declare both names and share a multi-label
`case 6, 7 ->`.

### Inherited field sets — `super.test(...)` chains → `FieldMatcher.of(base, ...)`

idl-src-gen splits one object's fields across a class hierarchy
(`BaseParser` ← `BaseDocsParser` ← concrete), each level re-running its own
chain before delegating up. The extending factory preserves base indices, so
the subclass `switch` delegates unhandled indices without remapping:

```java
// BaseParser
static final FieldMatcher BASE_FIELDS = FieldMatcher.of("name", "kind", "idlName", "events");

// concrete parser: base names keep indices 0-3, additions follow
static final FieldMatcher FIELDS = FieldMatcher.of(BASE_FIELDS, "docs", "type", "defaultValue");

(p, fieldIndex, ji) -> switch (fieldIndex) {
  case 4 -> { p.docs = parseDocs(ji); yield true; }
  case 5 -> { p.type = parseType(ji); yield true; }
  case 6 -> { p.defaultValue = parseValue(ji); yield true; }
  default -> BASE_PARSER.test(p, fieldIndex, ji); // 0-3 and unknown (-1)
};
```

### Small enums — keep the chain

Do not migrate 2–3-name value matchers like sava's `Commitment`; the linear
chain is the fastest option below roughly 8–10 names:

```java
// keep as-is — beats both matchString and match() at this size
public static final CharBufferFunction<Commitment> PARSER = (buf, offset, len) -> {
  if (fieldEquals("processed", buf, offset, len)) {
    return PROCESSED;
  } else if (fieldEquals("confirmed", buf, offset, len)) {
    return CONFIRMED;
  } else if (fieldEquals("finalized", buf, offset, len)) {
    return FINALIZED;
  } else {
    return null;
  }
};
```

### Early-out on large objects — index-masked matcher `testObject`

The pattern for stopping a scan once every wanted field is seen (the
`blockParse_matcherMasked` benchmark). Note two sharp edges: `testObject` returns identically on
break-out and normal completion, so record the break-out in the context; and a
break-out leaves the iterator inside the object, so the caller must
`skipRestOfObject()`:

```java
private static final FieldMatcher FIELDS = FieldMatcher.of("fee", "computeUnitsConsumed");

private static final ContextFieldIndexMaskedPredicate<Parser> PARSER = (p, mask, fieldIndex, ji) -> {
  switch (fieldIndex) {
    case 0 -> { p.fee = ji.readLong(); mask |= 1; }
    case 1 -> { p.computeUnits = ji.readLong(); mask |= 2; }
    default -> ji.skip();
  }
  if (mask == 3) {
    p.complete = true;
    return ContextFieldIndexMaskedPredicate.BREAK_OUT;
  }
  return mask;
};

ji.testObject(parser, FIELDS, PARSER);
if (parser.complete) {
  ji.skipRestOfObject();
}
```

## `escapeJson`: the versions turned down

`AGENTS.md` ("Settled design decisions") holds the choice and its own measurements.
Below, "the previous version" is `EscapeBench.charsNoGuards` and "this one" is
`EscapeBench.current`.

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
