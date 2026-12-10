# Dependency verification in this repository

What sava-build's guide cannot know about how this repository's two builds resolve under
its dependency verification policy, and how to build against an unpublished sava-build.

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
  commit dropped while those files are unchanged around its hunks, so keep only that
  key's rule, list line and block and review the result; once they have changed, copy
  the three from the diff by hand),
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

## Building against an unpublished sava-build

To build against an unpublished sava-build change, publish sava-build to its local test
repo and point this build (or `jmh/`) at it — the property belongs in
`~/.gradle/gradle.properties` or on the CLI, never in `settings.gradle.kts`:

```sh
(cd ../sava-build; ./gradlew publishSavaBuildTestPublicationToSavaTestRepoRepository)
./gradlew check -PsavaBuildLocalRepo=../sava-build/build/sava-test-repo --dependency-verification lenient
```

For `-p jmh` give the path as an absolute one: a relative value is resolved against each
build's own settings directory, so the jmh build and the root build it includes would
read two different repositories (the comment in `jmh/settings.gradle.kts` says so).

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

## Restoring the dependency-analysis plugin's keys

sava-build stopped shipping the dependency-analysis plugin in 21.8.8, so `check` has no
module-directive scope check unless a build declares the plugin itself (sava-build's
README, "Dependency analysis"); `AGENTS.md` ("Settled design decisions") says why this
repository does not. Declaring it, even on demand, kept eleven signing keys trusted for
that one run, three of them only at exact old releases. Those eleven left the policy
with it (the Kotlin rule, which the audit also met, stays for the IDE sync); the newest
commit that `git log -S com.autonomousapps -- gradle/verification-metadata.xml` lists
is that trim. Its diff holds the rules and keyring blocks of the eight that may still
vouch; take them from it by hand, since it no longer reverse-applies to the converted
policy. The three trusted only at exact old releases are keys that must not vouch,
whose rules the guard refuses, so their files come back as checksum entries, held to
what sava-build's README ("Adopting and updating", step 2) asks of a release this
policy has never trusted.
