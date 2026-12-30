<!--
SPDX-License-Identifier: Apache-2.0

Keyboard Constructor project - additions to FUTO Keyboard.
The upstream FUTO Keyboard code in this repository is licensed under the
FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
and are licensed under Apache-2.0.
-->
# Wave status

Live status of the constructor project. Updated at every wave boundary by the orchestrator.

## Gate P0

| ID | Task | State |
|---|---|---|
| T00 | fork-scaffold (README modification notice, NOTICE license split, .gitignore) | done, committed in `ce76cf5` |
| T01 | build-baseline (submodules, first green build, measured numbers) | **done** - `libs/` populated and verified by blob SHA; `assembleUnstableDebug` green, APK 51 462 859 bytes after wave 1 (see `docs/build/baseline.md`) |
| T02 | worktree-harness (`tools/agent/**`) | done, committed in `ce76cf5` |
| T03 | contracts-freeze (`latin/engine/**`, `docs/parallel/contracts.md`) | done, committed in `ce76cf5` |

## Compile status

The build is green on the integration branch `constructor/main`: `assembleUnstableDebug` produces the
APK (110 227 821 bytes after wave 42 / T104, SHA-256
`10133D92A7B34CD0D50B40EB659C886F93D1A866302992FB87E8D4CA5D46159C`) and compiles the native code for
arm64-v8a, armeabi-v7a, x86 and x86_64: all four ABIs are inside the APK. The unit tests of the whole
repository run green: **1143 tests, 0 failures, 0 errors, 0 skipped** in 85 suites. The last full run
on the merged tree took 6m 37s (`BUILD SUCCESSFUL`, tests and APK in one run, the log
`tmp-dl/t104-logs/build-and-test-4.log`); the inventory holds 193 files.

The tracked sources are now **pristine**: the temporary stubs of `EmojiAction.kt` and
`xlm/ModelPaths.kt` were replaced by local placeholder resources (`java/res/raw/emoji_i18n.bin` and
`java/res/raw/ml4_q6_k.bin`, untracked and excluded locally), so the upstream files are untouched and
the tree stays clean. One local modification remains, `SwipeDecoderDictionary.kt`, because the
community build of the swipe library has no `scoringPath`; it is hidden from git with
`update-index --skip-worktree` and is never committed.

The exact upstream swipe AAR is unreachable from this machine (`gitlab.futo.org` throttles to ~600 B/s and
drops the connection after ~15 KB). The local `libs/` uses a community build of `futo-swipe-release.aar`
without `scoringPath`; the other 8 of 9 files match the upstream pin `87d9a2d` byte for byte by git
blob SHA. This is an environment deviation, not a fork change: the fork still pins the submodule at
`87d9a2d` and pulls the real AAR on its own once the network allows it.

## Wave 1

| ID | Task | Branch | State |
|---|---|---|---|
| T10 | local-dict-engine | `agent/T10` | **merged** - `d6db549` + `8c07651` + `f7bc35d`, 19 unit tests. Review ACCEPT WITH NOTES, every finding fixed |
| T11 | local-lm-engine | `agent/T11` | **merged** - `394bde7` + `5646f4c` + `66673a1`, 22 unit tests. Review ACCEPT WITH NOTES, follow-up merged |
| T12 | provider-http | `agent/T12` | **merged** - `ed0a3d5` + `87efad2`, 26 unit tests. The review found 4 major defects (the provider type "off" was ignored, the cancellation was swallowed, a base url with `/v1` broke, the deadline was not enforced) and the follow-up closed all of them |
| T15 | package-manifest | `agent/T15` | **merged** - `22d9994`, 18 unit tests. Review ACCEPT WITH NOTES, no blockers |

## Wave 2

| ID | Task | Branch | State |
|---|---|---|---|
| T14 | fusion-policy | `agent/T14` | **merged** - `f30fa0a`, 12 unit tests. Merges the candidates of the engines, the score of every source is normalized against the maximum of that source before the merge |
| T16 | package-downloader | `agent/T16` | **merged** - `0bfb2ab`, 17 unit tests. Atomic install, sha256 before the final name, resume with `Range`, registry of the installed packages |
| T17 | policy-plumbing | `agent/T17` | **merged** - `f7c4a33`, 14 unit tests. The five policy options travel through the native option vector (indices 5..9), the native scales the language cost by the weight of the personal statistics and can switch the local language model off. The defaults keep the behaviour of the keyboard as it is |

## Wave 3

| ID | Task | Branch | State |
|---|---|---|---|
| T19 | offline-guard | `agent/T19` | **merged** - `7ca1d9e`, 5 unit tests. One place decides whether a request may leave the device; with the offline mode on the request is refused before the connection is opened |
| T24 | integration-modelpaths | `agent/T24` | **merged** - `dc1af44`, 16 unit tests. The installed packages are linked to the `lmModelsByLanguage` setting, the format `<lang>:<modelName>` does not change |

The priority scenario (**a model package installs and the keyboard gives suggestions with it**) is
covered by the chain T15 -> T16 -> T24. What is still missing for it is the user interface that
installs a package and activates it for a language (T18) and the wiring of the engines into the
suggestion flow (T22).

### Known functional gap in the merged local LM engine

The native language model returns **no candidates at all** for a non-empty typed word when the composed
data carries no pointer coordinates: `org_futo_inputmethod_latin_xlm_LanguageModel.cpp` builds its
spatial mixes from the coordinate arrays, and with an empty buffer it falls through to
`mixes.empty() && !partialWordString.empty()` and returns empty. `SuggestRequest` does not carry
coordinates.

Both local engines therefore have a `composedDataProvider: (SuggestRequest) -> ComposedData?` seam:
the integration layer T22 can inject the real `wordComposer.getComposedDataSnapshot()` with the
coordinates and the gestures **without** a change of the frozen contract. Whether the contract is
extended with the coordinates anyway is still the open decision of the owner.

## Blocker: the token plan of the account

RESOLVED on 2026-12-19: the plan was topped up and the subagents work again. The waves 6 and 7
(T29, T30, T32 and then T31, T33, T34) were written by the agents, not by the orchestrator, and
every one of them came with a report, a real build and a mutation check. The tasks that the
orchestrator had to finish alone (T13G, T25H) are merged and verified as well.

**The ceiling was hit AGAIN on 2026-12-19, at 03:44, in the middle of the wave 8b.** The four
agents (T36, T37, T38, T39) died in the same minute with the error 2067. Nothing was lost: the
runtime restarted every one of them as a continuation, in the SAME worktree and on the SAME
branch, and they went on with the work they had started. Two lessons for the orchestrator:
- a branch that a live agent works on is NOT to be touched, not even to help: the orchestrator
  wrote a second override of toString() into the file of T39 and had to take it back before it
  broke the build of the agent;
- a background build of the orchestrator can be killed by the gradlew --stop of an agent, so the
  numbers of the orchestrator are only reliable when the run is made while the agents are quiet.

The review debt that was written down here is still open: **T14, T16, T17, T19 and T24 were written
without an independent reviewer.** T10, T11, T12 and T15 were reviewed by a verifier agent and every
finding of those reviews is closed.

## Priority scenario

First working scenario (owner decision, 2026-12-17): **a model package installs and the keyboard
gives suggestions with it**. The critical path is `T15 -> T16 -> T24`.

| ID | Task | Branch | State |
|---|---|---|---|
| T15 | package-manifest | `agent/T15` | merged |
| T16 | package-downloader | `agent/T16` | merged |
| T24 | integration-modelpaths | `agent/T24` | merged |

## Wave order (revised)

| Wave | Tasks |
|---|---|
| 0 | T00, T01, T02, T03 (sequential gate) |
| 1 | T10, T11, T12 + T15 |
| 2 | T16, T14, T17 |
| 3 | T24, T22, T19 |
| 4 | T13, T18, T20 |
| 5 | T21, T23, T25 |
| 6 | T28 (text-transform), T30 (asr-provider), T32 (tts-engine) |
| 7 | T29 (transform-ui), T31 (asr-ui), T33 (tts-ui) |
| 8 | T26, T27 (sequential) |

## Decisions

| Date | Decision |
|---|---|
| 2026-12-17 | The bundled llama.cpp backend question is deferred. The task catalog stays BYOK-only, with no server workstream added. The question returns before T15/T16/T18, where the model catalog is designed; at that point a bundled backend is added as its own task stream. |
| 2026-12-17 | Three capabilities are added to the plan as tasks T28-T33: LLM rewriting of the composed text (T28/T29), selectable ASR model for voice input, including a server mode (T30/T31), and speech synthesis with a selectable engine (T32/T33). They are scheduled in waves 6-7, after the priority scenario, so they do not delay it. |
| 2026-12-17 | The model catalog hosting question is deferred as well. T15/T16/T18 are designed to support both a built-in package list and installation from a user-supplied URL, so no infrastructure is required from our side. |
| 2026-12-17 | Keep the current name: repository `android-keyboard`, application id `org.futo.inputmethod.latin`, no public repository is created. The README modification notice and the NOTICE license split satisfy the FUTO Source First requirement to mark modified copies. |
| 2026-12-18 | The provider base URL may be given with or without the `/v1` segment; the engine appends `/v1/chat/completions` only when the base does not already end with `/v1`. Both spellings are accepted, no contract change needed. |
| 2026-12-18 | Plain `http://` is accepted only for loopback hosts (`localhost`, `127.0.0.1`, `::1`), which covers a local Ollama or llama.cpp server. For any other host the request is refused and the API key is never sent in cleartext. |
| 2026-12-18 | A package is identified by `manifest.name + "@" + manifest.version`. The sha256 check must pass before the package is marked installed and before the file gets its final name. |
| 2026-12-18 | The score of the candidates is compared in the fusion layer, not in the engines: the score of every source is normalized against the maximum of that source before the merge. The engines stay independent of each other. |
| 2026-12-18 | The autocorrect threshold keeps the key of the frozen contract: the common value `policy_autocorrect_threshold` and the per language overrides `policy_autocorrect_overrides` as a JSON object. |

| 2026-12-19 | The writes of the settings of the provider run in the scope of the PROCESS and have ONE entry point (`ProviderSettingsWrites.launch`), so a write can never die with the composition of a screen. The scope of the screen is still the right one for the reads. |
| 2026-12-19 | The changes of the settings of the provider are NOT serialized by a lock. A lock was tried and removed: the mutation check showed that no test needs it, and the store writes only the values that really changed, so the order of the writes is already the order of the changes. A claim that is not proven does not go into the code. |
| 2026-12-19 | An installed package is matched by the name of the model and by its language, not by `name@version`: the value of the setting names a MODEL. |
| 2026-12-19 | A word of the network never pushes a local word out of the strip: the room that is left for it is `limit - localSuggestions.size`, so the words of the network are dropped when the strip is full of the local ones. |

## The build hygiene item is closed

`kotlinx-coroutines-core` is used by the new engine code directly, therefore the dependency is declared
EXPLICITLY in `build.gradle` (`implementation 'org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0'`). The
version is the one the tree already resolved through `androidx.lifecycle:lifecycle-runtime-ktx`, therefore the
classpath of the build does not change because of the declaration.

The item was deferred while the root module `kotlinx-coroutines-core` was not in the local Gradle cache
and the link was throttled. The module is fetched from Maven Central now, and the declaration is in the
tree.

## Wave 4

| ID | Task | Branch | State |
|---|---|---|---|
| T22 | integration-facilitator | `agent/T22` | **merged** - `252ff05`, merged as `bedb3df`: the engines are registered and their candidates are merged into the strip; the local path is not touched; the network engine is consulted only when it is allowed and only with a bounded wait |
| T14, T16 | review | - | done - ACCEPT WITH NOTES, the findings are in the section below, the fixes are T14F and T16F |
| T17, T19 | review | - | done - REJECT on both; the findings are in the section below, the fixes are T17F and T19F |
| T19F | offline-guard fix | `agent/T19F` | merged into `constructor/main` as `d1f0683` - the refusal now happens in the transport layer, before the connection is opened |
| T17F | policy fix | `agent/T17F` | merged into `constructor/main` as `b32f254` - the policy parameters reach the native code with the current behaviour as the default |
| T24 | review | - | done - ACCEPT WITH NOTES; the rework `ca0ca87` is merged as `2bfc396`, the follow-up T24F as `3cc2334` |

The Token Plan limit no longer blocks the subagents: the resumed tasks T14 and T17 produced real commits
(`bd47247`, `f7c4a33`), the follow-up of T14 is merged (`96aca46`), and the four reviews of this wave run in
parallel. The usage view of the app shows the consumption per day and no balance, so the refill is visible
only by the fact that the agents run.

### Known debt

- T17 does not apply the policy parameters in the product yet: the threshold still comes from
  `AutocorrectThresholdSetting` and the relative ratio is still the hardcoded 2.5 in `xlm/LanguageModel.kt`.
- The two new settings keys of T17 (`policy_personal_weight`, `policy_enable_local_lm`) live in
  `PolicyParams.kt` and are not in the frozen `ProviderSettings`.
- The review of T14/T16/T17/T19/T24 was still running when this section was written; the findings go into
  the follow-up commits.

### Review of T17 and T19: REJECT (two blockers, both fixed by follow-up tasks)

**T17 [blocker] - the local language model was silently switched off in the merged code.**
`PolicyParams.applyTo()` had no production call site (only the test file called it), so the option
vector that crosses into the native code was all zeros. The native side read
`policyEnableLocalLm() = false` and multiplied the language cost by zero
(`native/jni/src/suggest/core/policy/weighting.cpp:89-91`, applied at `:179`, `:189`, `:196`), so the
statistics of the user stopped influencing the ranking. The intended defaults (personal weight 1.0,
local LM on) never reached the native code. Proven at runtime with jshell on the compiled class: a
product-path vector is `[0,0,0,0,0,0,0,0,0,0]`, the intended one is `[0,0,0,0,0,4000,2500,1,1000,1]`.
Fix: task T17F.

**T17 [major] - the two new settings keys were outside the frozen contract.** `policy_personal_weight`
and `policy_enable_local_lm` were declared in a private object inside `PolicyParams.kt`. Fixed by the
orchestrator: commit `9130f24` adds them to the frozen `ProviderSettings.kt` and to the settings table of
`docs/parallel/contracts.md`.

**T17 [major] - the parameters did not reach the product.** The autocorrect threshold still came from
`lm_autocorrect_threshold` (a different key) and the relative ratio was still the hardcoded 2.5 at
`xlm/LanguageModel.kt:286`. Fix: task T17F.

**T19 [blocker] - the offline guard was a dead class.** `OfflineGuard`, `NetworkPolicy` and
`OfflineOnlyNetworkPolicy` had no production call site; the connection was opened in
`engine/provider/ProviderHttpClient.kt:87` without any policy check. The card rule "one single place
decides whether a request may leave the device" was not met. Fix: task T19F - the refusal moves into the
transport, before the connection is opened.

**T19 [major] - the tests could not detect the defect.** The acceptance test counted the calls of a
lambda inside the guard itself, so it passed even if `OfflineGuard` were deleted; the second test
asserted a string literal against itself. Fix: task T19F rewrites both against the real transport.

**Recognised as correct by the reviewer:** the Java/native index arithmetic (5..9 <-> 0..4 + 5), the
fixed-point conversion (no sign or overflow problem), the guard against a non-positive personal weight,
the degradation of a failing provider to an empty list, and the defaults (`offline_only` false,
`ai_provider_enabled` false, `ai_provider_type` "off").

### Review of T14 and T16: ACCEPT WITH NOTES (one major in T16, fixed by T16F)

**T14 fusion-policy - ACCEPT WITH NOTES.** The deduplication by word with the sum of the normalized
scores, the priority REMOTE > LOCAL_LM > LOCAL_DICTIONARY at an equal score, the limit, the threshold
and the kept `source` match the card and the contracts. The suite runs on a plain JVM, without the
Android jar.

**T16 package-downloader - ACCEPT WITH NOTES.** All three acceptance criteria are met. One **major**
finding has to be closed before the catalog screen (T18) connects the downloader to the interface.

**T16 [major] - two downloads of the same package destroy each other.** There is no mutual exclusion
per package key: two concurrent `download()` calls for the same manifest write into the same `.part`,
both fail (`STORAGE` + `CHECKSUM_MISMATCH`), the installed count is 0 and the downloaded bytes are
deleted. A double tap reports an error although the package was really installed. Fix: task T16F (a
lock per package key; the second call waits and returns the installed package).

**T14 [minor] - the normalization counts the dropped candidates.** The normalized values are computed
over all the candidates of a source, including the ones with an empty word that are dropped right
after, so the best KEPT candidate gets 0.5 instead of 1 and is dropped again when
`minScore > 0.5`. The contract says the best kept candidate gets 1. Fix: task T14F.

**T14 [minor] - the source of the merged candidate and its merged score can disagree.** The source is
picked by the normalized score while the merged score is computed with the weights; with the
non-default weights they diverge. The contract now states that the source is the contributor with the
greatest WEIGHTED contribution (the source priority is the tie-break). Fix: task T14F.

**T14 [minor] - `minScore` was not in the frozen contract.** It is compared with the MERGED score of a
word, not with the score of one candidate. The orchestrator has written this into
`docs/parallel/contracts.md`.

**T16 [minor] - a 206 without `Content-Range` was glued blindly.** The file is corrupted, the sha256
does not match, the partial file is deleted and the progress is lost. A 206 without the header must
restart the download from zero. Fix: task T16F.

**T16 [minor] - the temporary file lay inside the package directory.** The card of T16 requires that
the file does not appear in the directory before the check passed. Fix: task T16F.

**T16 [minor] - the name `..` passed the validation.** It produced `Failed(STORAGE)` and a junk
partial file. There is no escape from the storage, but the failure must be clean. Fix: task T16F.

**T16 [minor] - a transport that returns 0 bytes hung the download** in a loop at 100% CPU. Fix: task
T16F.

**T16 [minor, not reproduced] - the install is not atomic.** The payload was renamed before the
manifest, so a directory without a manifest could be read as an installed package. The manifest must
be written last. Fix: task T16F.

**Recognised as correct by the reviewer:** the sha256 check cannot be bypassed (the hash comes from the
manifest only, it is checked before the final name, the partial file is deleted on a mismatch and an
installed payload is not overwritten), the storage layout `<filesDir>/model-packages/<name@version>/`
and the key `name@version`, the value of `lmModelsByLanguage` (`<lang>:<manifest.name>`, not the
storage key), and the fact that `dictionarypack/MD5Calculator` was read and not copied.

**Environment note.** The Gradle test task hung in the reviewer's worktree: `:testUnstableDebugUnitTest`
started and produced no output and no XML (the daemon waited in the worker lease while other builds
ran in parallel). The reviewer ran the suites directly over the compiled classes with JUnitCore
instead: FusionPolicyTest 14, ModelPackageValidatorTest 18, ModelPackageDownloaderTest 17 - all green.
The same recipe is given to the agents of the follow-up tasks.

### Review of T24: ACCEPT WITH NOTES for both versions, the rework is merged (2bfc396)

The independent review of the model paths returned ACCEPT WITH NOTES for the merged version
(`dc1af44`) and for the rework (`ca0ca87`), with the recommendation to merge the rework: it is an
improvement, not a regression - it removes the crash of the keyboard on a broken setting value, makes
the resolver live, gives the package the precedence over the built-in directory and adds 7 tests.
The orchestrator merged it as `2bfc396` (3 files: `InstalledModelResolver.kt`, `ModelPaths.kt`,
`InstalledModelResolverTest.kt`).

**T24 [major, only in the merged version] - a setting value without a colon crashed the keyboard.**
`ModelPaths.kt:201-203`: `it.split(":", limit = 2)` on a value without a colon gives a list of one
element -> `splits[1]` -> `IndexOutOfBoundsException`. The call is in the path of the suggestions
(`LanguageModelFacilitator.kt:183`) OUTSIDE a try/catch, and in the interface through `runBlocking`
(`ModelList.kt:59`, `Finetuning.kt:100`, `Languages.kt:683`). The code is inherited from upstream, but
the rework fixes it: `InstalledModelResolver.parse(it)` + `catch (ModelOptionFormatException)` -> the
value is skipped and logged. Proven by the reviewer with the real Kotlin code of those lines.

**T24 [minor, only in the merged version] - the resolver worked on a stale snapshot.** A package
installed after the resolver was created was invisible to it. The window was one call, because
`ModelPaths` creates the resolver again for every `getModelOptions`. The rework replaced the list by a
live provider of the packages.

**T24 [minor, only in the merged version] - the file of the built-in directory won over the installed
package.** The activation of a package was silently ignored. The rework gives the package the
precedence; that rule is now written into the frozen contract.

**T24 [minor, both versions] - the result for one language depended on the order of the values.** The
setting is a set, so the iteration order is not defined and the winner was not reproducible. The
contract now defines the rule (the last value in the lexicographic order wins). Fix: task T24F.

**T24 [minor, only in the rework] - a package whose payload is missing dropped the language.** The
branch `ModelPayloadMissingException` does `return@forEach`, so the language gets no model at all
instead of falling back to the built-in file. The reviewer also showed the branch is unreachable in
the normal case (the registry drops a directory without a payload), while the comment of the rework
claims the opposite of the contract. Fix: task T24F (the fallback to the built-in file + the comment
that matches the contract).

**T24 [minor, only in the rework] - the path in the error message was built from an unsanitized name.**
`../x` in a manifest name led out of the storage root in the text of the error. No file was read or
written through it, and the downloader refuses such packages, so the impact is zero today - it is
latent. Fix: task T24F.

**T24 [minor, both versions] - there was no test for `ModelPaths.getModelOptions`** - the very function
where the crash was. The acceptance of T24 was closed only at the level of the resolver. Fix: task
T24F (the pure part of the cycle is extracted and covered: a broken value is skipped, an unknown
model gives a clear error, the package wins over the file).

**T24 [minor, only in the rework] - the registry was scanned once per value.** `installedPackages()` (a
directory scan plus the parsing of the manifests) ran N times during one `getModelOptions` - extra I/O
in the path of the suggestions. Fix: task T24F (one snapshot per resolution).

**T24 [info, both versions] - the reverse direction "package -> value of the setting" is not connected
in the product.** `activationValue()` and `optionValue()` are used in the tests only; no product code
writes `<lang>:<manifest.name>` into `lmModelsByLanguage` yet. The catalog screen (T18) will connect
it.

**Recognised as correct by the reviewer:** the storage root `<filesDir>/model-packages`, the layout
`<root>/<name@version>/manifest.json` plus the payload, the value of the setting stays
`<lang>:<manifest.name>` (the storage key never leaks into it), the determinism of the order of the
installed packages (`installedPackages()` sorts by the key, so the result does not depend on the order
of the scan), and the content of the tests of T24 (16 in the merged version, 23 in the rework).

**Environment note.** The Gradle test task hung twice in the reviewer's worktree (the rework code):
`:testUnstableDebugUnitTest` produced no output and no XML, and the thread dump of the worker showed
`SystemApplicationClassLoaderWorker.call -> MessageHub.stop` - the worker finished the tests and the
daemon never collected the result, with 6+ Gradle daemons of other agents busy. The reviewer proved
it is an environment problem and not a defect: the compilation passed and the direct JUnit run gave
`OK (158 tests)` (151 + the 7 new ones of the rework; `InstalledModelResolverTest` alone: 23 tests).
The only fully successful run of the required command was on the merged version: `BUILD SUCCESSFUL in
1m 55s`, 9 suites, 151 tests, 0 failures.

### The fix tasks of wave 4 are merged (T16F `76e4700`, T11F `c10b238`)

The full suite on the merged tree (`c10b238`): **179 tests, 0 failures, 0 errors, 0 skipped** in 9
suites (FusionPolicy 14, LocalDictionary 19, LocalLm 26, ModelPackageDownloader 25,
ModelPackageValidator 18, PolicyParams 14, RemoteProvider 30, OfflineGuard 10,
InstalledModelResolver 23), `BUILD SUCCESSFUL in 20s`.

**T16F - the race of the downloads is closed.** The mutual exclusion is per package key: the owner of
a key publishes a `CompletableDeferred`, the other callers wait for it and get THE SAME result as the
first one (an `Installed` with the same package, or the same failure) - no error, no byte deleted and
not one call of the transport. The entry of the registry of the locks is removed by the owner in a
`finally`, so it does not grow; if the owner is cancelled, its deferred fails, the waiter catches the
`CancellationException`, checks that its own coroutine is still active and becomes the new owner.
The temporary file of the payload now lives OUTSIDE the package directory (`<root>/<key>.part` and
`<root>/<key>.json.part` in the root of the storage) and the directory of the package is not created
at all during the download. The payload is moved into the package directory after the sha256 matched,
and the manifest is moved LAST - so a directory without a manifest is never read as an installed
package. The registry only enumerates the DIRECTORIES, so a temporary file in the root is not a package
(a separate test covers that). `deletePackage()` removes the temporary files of the key as well.
A 206 without `Content-Range` now restarts the download from zero. The names `.`, `..` and the
empty name are rejected by the loader itself (`packageKeyProblem`) with a clean `STORAGE` failure and
nothing left behind. A transport that delivers 0 bytes fails the download instead of spinning.
The re-check of the hash in `readInstalled` is deliberately NOT done - the payload gets its final name
only after the checksum matched, and the hash of the whole payload at every listing of the registry
would cost hundreds of megabytes of reading and hashing each time the catalog is opened. The reason is
written into the KDoc of `readInstalled`. The rename is atomic: both files are in the same volume of
the storage root (`rename(2)` on POSIX, `MoveFileEx(..., MOVEFILE_REPLACE_EXISTING)` on Windows).
168 tests, 0 failures in the worktree of the task.

**T11F - the geometry of the gesture reaches the local language model.** The engine takes the composed
data of the seam as before; when that data has no pointer sample AND the request carries a non-empty
geometry, it builds a new `ComposedData` with the pointers of the request (`InputPointers(0)` plus
`addPointer(x, y, pointerId, time)` for every sample) and keeps the typed word and the batch flag of
the seam. Otherwise the data of the seam wins unchanged. The tests capture the composed data that
reaches the source seam: three samples with x = (10,20,30), y = (11,21,31), the ids (0,1,2) and the
times (0,7,9) reach the source; the data of the seam wins when it already carries a gesture
(`assertSame`); the data of the seam passes unchanged when the request has no geometry or an empty
one. 164 tests, 0 failures in the worktree of the task.

### T14F merged (66ca222): the normalization counts the candidates that stay

The independent review of T14 left two minor findings; the orchestrator wrote the intended behaviour
into the frozen contract and the fix task closed both. The fusion layer now drops the candidates with
an empty word BEFORE the normalization, so the best KEPT candidate of a source gets 1 and is not
dropped again by a `minScore` of 0.6. The source of the merged candidate is the contributor with the
greatest WEIGHTED contribution (the source priority decides a tie), so the source and the merged score
agree when the weights are not the default ones.

The agent checked the new tests against the OLD implementation: compiled the previous
`SuggestionFusion.kt` side by side with the new test file and ran it with JUnit - the two new tests
failed on the old code (`expected:<1> but was:<0>`, `expected:<LOCAL_LM> but was:<REMOTE>`) and the
other 17 passed on both. That is the proof that the tests really detect the defect.
165 tests, 0 failures in the worktree of the task.

### T13 merged (0486433): the settings screen of the provider

The screen of the network provider is written and exported: `ProviderSettingsScreen(navController:
NavHostController = rememberNavController())` in the package
`org.futo.inputmethod.latin.uix.settings.pages.provider`. It shows the type of the provider (Off /
OpenAI compatible / Ollama / llama.cpp server / Custom), the endpoint, the api key, the model, the
limit of the context, the timeout, the toggles "Enabled" and "Offline only", the warnings and the
section "What leaves the device" (the last N words of the context and the model name leave the
device; the api key travels only in the authorization header). The navigation is NOT touched: the
screen is exported for T23.

The logic lives in `ProviderViewModel` behind the seams `ProviderSettingsReader` and
`ProviderSettingsWriter` (the production implementation `ContextProviderSettingsStore` is the only
place that reads and writes the keys, and only through `getSetting`/`setSetting` with the frozen
`ProviderSettings.*` keys). The rules of the contract are implemented there: `https` is accepted
for any host, `http` only for the loopback hosts (localhost, 127.0.0.1, ::1), a url without a scheme
is refused, and the `/v1` segment is optional. The api key is drawn with a password visual
transformation, there is no button to show it, `toString()` of the state prints `apiKey=***`, and
the store writes the key to the datastore only when it really changed.

191 tests, 0 failures in the worktree of the task (12 of them new: the defaults, the warning in the
offline mode, the refusal of a plain http url to a remote host, the allowed loopback, the url with
and without `/v1`, the masking, the reading and the writing).

**Known debt of T13:** the strings of the screen are hardcoded in English, because
`java/res/values/strings.xml` and the translations belong to another task. The screen is not
reachable from the interface until T23 registers it in the navigation.

### T17F merged (b32f254): the policy parameters reach the native code, the keyboard behaves as before

The blocker of the review of T17 is closed. `BinaryDictionary.java` writes the policy parameters into
the session of the native call NEXT to the existing option writes and BEFORE `getOptions()`, so the
vector that crosses into the native code now carries the defaults `[..., 4000, 2500, 1, 1000, 1]`
(threshold 4.0, ratio 2.5, min context len 1, personal weight 1000 = 1.0, local LM on) instead of the
vector of zeros that switched the local language model off in the native code. The private
`PolicySettings` object is gone: the keys live only in the frozen `ProviderSettings`.

The threshold of the LM path comes from `policy_autocorrect_threshold` with the per-language
override `policy_autocorrect_overrides`, and the relative ratio from `policy_relative_ratio` instead
of the hardcoded 2.5. The comparison of the ratio was NOT changed - only the constant became the
configured value.

**How the unchanged behaviour was proved.** There is no host compiler in this environment (the NDK
builds only for Android), so a native unit test of `getLanguageCostWeight()` was impossible. Instead
a JVM test reads the REAL native header `native/jni/src/suggest/core/suggest_options.h`, takes the
constants from it and decodes the vector exactly as `weighting.cpp#getLanguageCostWeight` does (out
of range = 0, the weight in thousandths, `weight > 0 ? weight : 1.0f`): with the defaults the result
is **1.0f, not 0.0f**. A second test shows that a vector without the policy options (a keyboard that
does not know them) also keeps the weight of 1. The native code itself builds: `BUILD SUCCESSFUL in
8m 26s`, `libjni_latinime.so` for arm64-v8a, armeabi-v7a, x86 and x86_64.

**Where each of the five options is applied:** `POLICY_PERSONAL_WEIGHT_MILLI` and
`POLICY_ENABLE_LOCAL_LM` in the native code (`weighting.cpp:91-97`); `POLICY_AUTOCORRECT_THRESHOLD_MILLI`
and `POLICY_RELATIVE_RATIO_MILLI` on the Java side of the LM path (`LanguageModelFacilitator.kt:220`
and `LanguageModel.kt:315`); `POLICY_MIN_CONTEXT_LEN` is only carried into the vector - the native
accessors are kept, but the agent did not invent a use for them.

The contract of the indices is now checked by a test that PARSES the native header: the absolute Java
indices 5..9 are the relative native ones 0..4 plus `POLICY_OPTIONS = 5`, and `OPTIONS_SIZE` is
`POLICY_OPTIONS + POLICY_OPTIONS_COUNT`. The copy of the constants inside the test is gone.
`getAdditionalFeaturesBoolOption()` was removed (it had no call site) and `ADDITIONAL_FEATURES_OPTIONS`
was renamed to `POLICY_OPTIONS`, so the two regions of the vector cannot overlap any more.

168 tests, 0 failures in the worktree of the task (three new suites: `PolicyOptionsContractTest` 7,
`PolicyParamsTest` 17, `LanguageModelPolicyTest` 7).

**Known debt of T17F, closed by the task T17G:** the LM engine of the constructor
(`LocalLmEngine.kt:348`) and the slider of the advanced parameters (`AdvancedParameters.kt:64`)
still used the upstream key `lm_autocorrect_threshold`, so two paths of the same application used two
different thresholds and the visible slider did not drive the LM path any more. The rule is now in the
frozen contract; the fix task T17G moves the last two readers to the frozen key.

### T18 merged (b6f63b4): the screen of the catalog of the model packages

The catalog screen is written and exported: the list of the packages (name, size, license, the
languages), the buttons Install, Delete and Activate for a language, the field "Source: Built in
catalog / Your own url" and the status of the download with the progress. The navigation is NOT
touched: the screen is exported for T23.

Everything goes through the existing `ModelPackageDownloader` - the production seam
`DownloaderModelPackageGateway` calls `download(manifest, url, listener)`, `installedPackages()`,
`deletePackage(key)` and `packageKey(manifest)`. The checksum, the resume and the atomic install stay
inside the downloader; there is no second implementation. The progress arrives through
`ModelDownloadProgressListener` and lands in the state as `CatalogProgress(downloaded, total)` under
the key of the package; the installation runs in a coroutine on an injected dispatcher, never on the
main thread. A refusal of the offline mode comes back as `ModelPackageDownloadResult.Failed` and is
shown as an error, not as a silent success.

The activation writes `<lang>:<modelName>` (modelName is `manifest.name`, not the storage key)
through `InstalledModelResolver.format` into the existing setting `lmModelsByLanguage`: the values of
that language are removed first and the new one is added, so there is exactly ONE activation per
language - the contract says the result must not depend on the order of the values. The model reload
is signalled with `ModelPaths.signalReloadModels()`.

The source "your own url" is the URL of the MANIFEST (JSON): it is read with the transport of the
downloader (limited to 1 MiB) and parsed with `ModelPackageValidator`; the payload is then installed
by the downloader. Reading the manifest of the user is one small GET, not a second downloader.

186 tests, 0 failures in the worktree of the task (7 of them new in `CatalogViewModelTest`).

**Open item for the owner - the built-in catalog is empty.** There is no asset `model-catalog.json` in
the repository, so the mode "Built in catalog" shows an empty list ("The catalog has no package yet.")
and the screen only works through "your own url". The agent did not invent any URL and did not invent
any checksum - that would be a lie about the content of a file. Where the built-in catalog comes from
(a hosted list of manifests with real sha256, or the models bundled with the application) is a decision
of the owner.

**Known debt of T18:** the strings of the screen are hardcoded in English (`strings.xml` belongs to
another task) and the scope of the screen is the scope of the composition
(`rememberCoroutineScope()`), so the work stops when the screen leaves the composition - for T23 it may
have to move to a `viewModelScope`.

### T24F merged (3cc2334): the resolution of the model options is deterministic and covered by a test

The pure part of the cycle was extracted into `ModelOptionsResolver.resolve(values, modelDirectory,
storageRoot, installedPackages, ...)` - it takes the values of the setting and a provider of the
packages, without a Context and without the Android framework - and the three cases of the review are
covered by `ModelOptionsResolverTest`: a malformed value (no colon) is skipped and the other values
are not affected, an unknown model gives a clear warning without an exception, and an installed package
wins over the file of the built-in directory with the same name. Plus: independence of the order (the
winner is the last value in the lexicographic order), the fallback to the built-in file when the payload
of a package disappears, and the proof that the registry is scanned exactly ONCE per resolution (the
counter of the calls of the provider is 1).

The path of the error message can no longer leave the storage root: the key is built like the loader
builds it, the name is sanitized with the same rules as `sanitizeName` of the loader, and the
canonical path is checked to be inside the storage root - otherwise the root itself is shown. The
public API of `InstalledModelResolver` that the tests of T24 use is preserved.

178 tests, 0 failures in 10 suites in the worktree of the task (the Gradle test task hung on the
second run, so the final state was confirmed by the direct JUnit run: `OK (178 tests)`).

### T20 merged (7165f8c): the journal of the requests to the provider

The journal is a process-wide object in memory: a ring buffer (capacity 100 by default, the oldest
entry falls out), erased by a button, nothing is written to a file. An entry holds the time (the wall
clock, at the moment the request starts), the id of the type of the provider, the model, the size of
the request (the number of words and the number of characters), the HTTP status (null when there was
no answer), the reason (`ok`, `off`, `disabled`, `offline`, `config`, `insecure`,
`no-context`, `timeout`, `http`, `error`, `cancelled`) and - only when the option is on - the
content of the request and of the answer.

The engine writes EXACTLY one entry per call of `suggest()`: a private state of the request is filled
while the request runs and the entry is built in a `finally` block, so a request that was refused
before the transport was called (off / disabled / offline / config / insecure / no-context) also
leaves an entry with its reason, and so do the timeout, the HTTP error and the exception. The public
API of the engine, the format of the request, the timeout, the check of the offline mode and the
parameter `networkPolicy` are untouched.

The api key cannot reach the journal in any mode, on four levels: the entry has no field for it; the
journal never receives the header `Authorization`; `ProviderRequestLog.redact(text, secret)` is a
pure function that replaces the key with `[redacted]` and also removes any `Bearer <token>` that a
server would have echoed - the engine calls it on the request text and on the body of the answer
BEFORE anything reaches the journal; and the option "write the content" is off by default, so the
engine does not even prepare the content and the journal drops it again. The test
`theApiKeyNeverReachesTheJournal` puts a key-like string into the api key, into the words of the
request and into the echo of the answer and checks the whole entry and the whole journal.

197 tests, 0 failures in the worktree of the task (18 of them new in `ProviderRequestLogTest`).

**Follow-up T20F, card ready:** the option "write the content" lives in the memory of the process and
does not survive a restart. The orchestrator has declared the frozen key
`ai_provider_log_write_content` (default false, `ProviderSettings.LogWriteContent`) and the task
T20F wires it into the configuration of the provider and into the engine.

### Review of wave 4B (T13, T18, T20): ACCEPT WITH MINOR FIXES, one major to close before T23

| Task | Verdict |
|---|---|
| T13 (the settings screen of the provider) | ACCEPT WITH MINOR FIXES |
| T18 (the catalog of the model packages) | ACCEPT WITH MINOR FIXES |
| T20 (the journal of the requests) | ACCEPT |
| the wave | ACCEPT WITH MINOR FIXES |

The tree is green: **888 tests, 0 failures, 0 errors, 0 skipped** in 72 suites
(`BUILD SUCCESSFUL in 3m 6s`).

**[major] a change of the user can be LOST when the screen leaves the composition.** Every write of a
setting goes through `scope.launch{}` with `scope = rememberCoroutineScope()`, the scope of the
composition, which is cancelled when the screen leaves it. `launch` does not run the body inline (the
dispatcher of the composition is not immediate): the body is queued, and if the screen is closed (Back,
a rotation) before the body starts, the change NEVER reaches the datastore - the user believes the api
key or the endpoint was saved, and it was not. The window is about one frame. Once `setSetting` has
reached `dataStore.edit`, the actor of the DataStore applies the update even if the caller is
cancelled - the loss is exactly the window before the body starts. The same mechanism loses the
ACTIVATION of a model package in the catalog (`CatalogList.kt:177`, `CatalogViewModel.kt:261-270`).
The reviewer says it must be closed before T23 registers the screens; if the owner considers "the
setting silently did not save" unacceptable, T13 and T18 become REJECT.
Fix: the tasks T13F and T18F (the same mechanism in the two screens, each in its own files).

**T13 [minor] - the snapshot of the settings PRINTS the api key.** `ProviderSettingsSnapshot` is a
`data class` with the generated `toString()`: proven on the compiled classes,
`ProviderSettingsSnapshot(type=openai_compatible, baseUrl=…, apiKey=sk-SECRET-123456, …)`. The
snapshot is not printed anywhere today, so the risk is latent - but a secret in a printed object ends
up in a crash report. Fix: T13F.

**T13 [minor] - the warnings of the endpoint are hidden while the provider is off.** They are computed
only when `enabled && type != OFF`, so a user who types `http://api.openai.com` with the provider
still off sees no warning at all. The validity of the endpoint is a separate question from "the
provider is switched on". Fix: T13F.

**T13 [minor] - an endpoint without a host was accepted:** `isEndpointAllowed("https://")` was true
(the scheme is there, the host is empty), while the engine builds `https:///v1/chat/completions` and
the request is impossible. Fix: T13F.

**T13 [minor] - the rule of the endpoint was implemented TWICE and the two implementations disagreed:**
for an url without a scheme the screen said `INSECURE_ENDPOINT`, while the engine threw
`ProviderConfigurationException`, which fell into the general catch - in the journal the reason was
`error` and not `config`. Fix: T13F puts the rule in ONE place
(`engine/provider/ProviderEndpoint.kt`), the engine will use it in T20F.

**T13 [minor] - no debounce:** every key stroke is one `dataStore.edit` (the whole settings file is
rewritten). Not an ANR, but wasteful, and "the last value wins" depends on the order of the queued
coroutines. The reviewer classified it as a design choice, not a blocker - the requirement "never lose
the value" comes first. The rule "write only when the value changed" was also NOT covered by a test
(the fake store writes every time). Fix: T13F.

**T18 [minor] - the progress of a package was never cleared:** after a successful installation the card
kept showing "Downloaded X of Y bytes". Fix: T18F.

**T18 [minor] - the activation did not check that the package is installed:** a direct call wrote a
value that the resolver of the models cannot read, and the language fell out of the list of the
models. Fix: T18F.

**T18 [minor, test gap] - the production seams were not covered at all** (the tests use a fake
gateway): that the download really goes through `ModelPackageDownloader`, that the manifest of the
user is read with the limit of 1 MiB, that it is not read in the offline mode, and that the reload of
the models is signalled. Fix: T18F.

**T20 [minor] - a dead fixture:** the test file builds a `RecordingLogger` that collects the messages,
but NOT ONE of the 18 tests asserts them - so "the api key never reaches the log" was NOT really
proven. Fix: T20F.

**T20 [minor] - the regular expression of the redaction is imprecise:** `(?i)bearer\s+[^\s"',;}]+`
does not remove the variant `bearer: sk-…` (a server may echo the header that way) and it removes
ordinary text like "bearer of bad news". Fix: T20F.

**T20 [minor, test gap] - the truncation of the content to `MAX_CONTENT_CHARS` is not tested, and the
reasons `config`, `insecure`, `no-context` and `cancelled` have no test** (there are tests for
off, disabled, offline, http, timeout and ok). Fix: T20F.

**Recognised as correct by the reviewer (do not touch):** the frozen contract is respected (no new key,
only `ProviderSettings.*`, the type only from `ProviderType`, the value of the setting only in the
format `<lang>:<manifest.name>`); the masking of the api key, its absence in the logs, the toasts and
the files, the `apiKey=***` in the state, the redaction of the key in both modes of the journal and of
the `Bearer <token>` that a server echoes; the double protection of the content (the engine does not
fill it and the journal drops it again); exactly one entry per request through the `finally` of the
single `suggest()`; the journal entirely in the memory of the process, erased by a button, the option
of the content off by default; no second implementation of the download, of the checksum or of the
resume in T18; the manifest of the user read with the limit and with the offline policy, the refusal
visible as an error, the progress really reaching the state; exactly one value per language in T18,
the value from `manifest.name` and not from the storage key, the reload of the models signalled; the
whole rule of the endpoint implemented and covered by the tests, including the IPv6 loopback; the
journal read under the same lock as it is written and the polling of the screen stopped when it leaves
the composition - no leak; the screens exported and NOT registered in the navigation, as T23 requires.

### T17G merged (299fd7e): one threshold key everywhere

The last two readers of the upstream threshold key now read the frozen one. The LM engine of the
constructor asks the policy source of the frozen settings for the threshold of the language of its
model (the common value `policy_autocorrect_threshold` plus the per language overrides
`policy_autocorrect_overrides`), and the slider of the advanced parameters writes
`ProviderSettings.AutocorrectThreshold` instead of the upstream `AutocorrectThresholdSetting`.
The declaration of the upstream key stays in `xlm/LanguageModelFacilitator.kt` - the contract says
so - but NO product path reads it any more.

220 tests, 0 failures in the worktree of the task (the Gradle test task hangs in this environment,
so the suites were run directly with JUnitCore over the compiled classes: 220 tests, 0 failures,
0 skipped, in 13 suites). The behavioural proof is `LocalLmEngineTest.theEngineReadsTheThresholdFromTheFrozenKeys`:
the store of the test knows ONLY the frozen keys, so a read of the upstream key fails the test.

**Known weakness of the proof, for the review RV6:** the two tests of
`AdvancedParametersThresholdKeyTest` read the SOURCE of the upstream Compose page (it cannot be
instantiated on a plain JVM without Robolectric). The behaviour of the engine is proven by
behaviour; the wiring of the slider is proven by reading the file. The review has to judge whether
that is acceptable and what else could be done.

### Wave 5 and the review of the fixes

| ID | Task | State |
|---|---|---|
| T21 | quality-loop | merged as `e1c170a` - the local counters and the screen of the statistics, 17 tests |
| T17G | one threshold key | merged as `299fd7e` |
| T13F | provider screen fix | in progress - the lost write, the api key in `toString()`, the warnings, the empty host, one place for the rule of the endpoint |
| T18F | catalog screen fix | in progress - the lost activation, the progress that stays, the activation without an installed package, the production seams |
| T20F | provider log fix | card and worktree ready, waits for the slot and for the merge of T13F (it reuses `ProviderEndpoint`) |
| T23 | navigation | card ready (`tmp-dl/prompt-T23.md`), waits for the merge of T13F and T18F: the screens must not be registered before the lost write is closed |
| RV6 | review of the merged fixes | started - the fixes T19F, T16F, T11F, T14F, T17F, T24F and T17G |

The cards of the next tasks are written and ready: `tmp-dl/prompt-T23.md` (the navigation) and
`tmp-dl/prompt-RV6.md` (the review of the merged fixes). The slot limit of four parallel agents is
the reason the queue moves in this order: the fixes of the screens first, then the navigation that
registers them, then the follow-up of the journal that reuses the endpoint rule.

### The wave of the fixes is merged: T13F, T18F and T22 (bedb3df)

Three tasks were written by the agents and finished by the orchestrator: the agents of the wave died
when the Token Plan of the account reached its ceiling (2067), with their work uncommitted in the
worktrees. The orchestrator took over the same worktrees, under the same rules (one branch per task,
one commit per task, no commit of the local stubs), fixed what the death had broken and committed.

| Task | Commit | What it closes |
|---|---|---|
| T13F | `a44e6bc`, merged as `0c725a2` | the write of the screen is never lost (`launchProviderWrite` starts the coroutine UNDISPATCHED), the api key never appears in `toString()` of the snapshot, the warnings of the endpoint are computed even when the provider is off, an endpoint without a host is refused, the rule of the endpoint lives in ONE place (`engine/provider/ProviderEndpoint.kt`) |
| T18F | `49a3d40`, merged as `4586ff8` | the activation of a package is not lost (a scope that outlives the composition, UNDISPATCHED), the progress of a finished download is cleared, the activation of a package that is not installed is refused, the production seams (the real gateway with the real downloader, the bounded read of the manifest, the offline refusal, the reload of the models) are covered |
| T22 | `252ff05`, merged as `bedb3df` | the engines are wired into the suggestions: the network engine is consulted only when it is allowed, the local suggestions are never touched, the state of the master switch is published when the wiring is configured, the geometry of the gesture reaches the request |

**What the orchestrator had to repair after the death of the agents** (the agents were cut off in the
middle of their work):

- T13F: the import `kotlinx.coroutines.launch` was missing in `ProviderViewModel.kt` (the helper
  `launchProviderWrite` did not compile) and `kotlinx.coroutines.CoroutineStart` was missing in
  `ProviderViewModelTest.kt`.
- T18F: the helper `sha256Of` of the test hashed the PAYLOAD instead of the DIGEST, so the hex string
  was 4096 characters long and the validator of the manifest refused it - the test of the production
  gateway failed. The helper now hashes the digest, and the test reports the error of the state when
  the download fails instead of waiting for 30 seconds.

**Known debt of T18F, to look at later:** the activation of a package runs in a scope that outlives the
composition (`SupervisorJob` + the IO dispatcher), and that scope is never closed: the model of the
screen creates one per visit of the screen. It holds no thread and no child after the activation is
over, so the cost is small, but there is no `close()` and the state of a model that is not on the screen
any more is updated silently.

**The merged tree is green:** 319 tests, 0 failures, 0 errors, 0 skipped in 20 suites
(`BUILD SUCCESSFUL in 1m 42s` on `bedb3df`).

### The Token Plan of the account reached its ceiling again

At 03:29 all four agents of the wave died at once with **"The Token Plan usage limit has been reached
(2067)"**: T13F, T18F, T22 and the reviewer RV6. The work of the three tasks was not lost - it was in
the worktrees, and the orchestrator finished it (see above). The review RV6 was started and died in the
first minutes, before it read anything: **the review of the merged fixes is still missing.**

The purchase of the package is the action of the owner in the application: the usage view only reads.

### The review of the merged fixes (RV6): PASS

The independent reviewer read the seven merged fixes (T19F, T16F, T11F, T14F, T17F, T24F, T17G) and
returned **PASS**: no blocker, no major. The verdict per task: T11F ACCEPT, T14F ACCEPT, T19F ACCEPT
WITH NOTES, T16F ACCEPT WITH NOTES, T17F ACCEPT WITH NOTES, T24F ACCEPT WITH NOTES, T17G ACCEPT
WITH NOTES. The tree it checked was `299fd7e`: **273 tests, 0 failures** in 18 suites
(`BUILD SUCCESSFUL in 3m 17s`).

The reviewer did not take the claims of the status document for granted: it proved that the new tests
really catch the old defects.

- **T14F - differential run against the code before the fix:** the new `FusionPolicyTest` compiled against
  `SuggestionFusion.kt` of `66ca222^1` gives `Tests run: 19, Failures: 2` (the source of a merged
  candidate and the normalization over the kept candidates); against the merged code: `OK (19 tests)`.
- **T16F - differential run against `76e4700^1`:** all five new tests fail on the old code; the full
  class on the old code **hangs** (the known spin on zero bytes); against the merged code `OK (25 tests)`.
- **T19F - mutation test:** with the guard `if (!OfflineGuard.isAllowed(policy))` replaced by `if (false)`,
  `OfflineGuardTest` gives `run=10 failures=3` - the "the tests could not detect the defect" finding is
  closed for real.
- **T11F - mutation of the geometry:** with the seam forced to the composed data, the new test fails
  (`expected:<3> but was:<0>`).
- **T24F - mutations of the order and of the catch:** the two new tests fail on the mutated code.

**Contract:** none of the seven merges touched `docs/parallel/contracts.md` or
`engine/ProviderSettings.kt` (checked with `git diff --stat <merge>^1..<merge>` for all seven).

### The minors of RV6 and what happens with them

| Finding | Task | Decision |
|---|---|---|
| `deletePackage()` leaves the temporary files (the short circuit of the `||`) | T16F | fix task **T16G** (card to be written) |
| the state of the master switch is published only by indirect paths | T19F | fix task **T19G** - started |
| the test of the slider reads the source of the page | T17G | accepted as a temporary measure (a Compose page cannot be instantiated on a plain JVM); the reviewer names four ways to do better; to be closed in a task of its own |
| the proof of the order of the calls is a scan of the source | T17F | accepted as a practical compromise (the native library cannot be loaded on this machine); the vector and its native decoding are proven against the real classes |
| the value of the upstream threshold is not migrated | T17G | a consequence of the decision of the contract, not a defect of the fix: a one-time migration `lm_autocorrect_threshold` -> `policy_autocorrect_threshold` is needed, or a decision of the owner |
| the model name of the setting value is not sanitized (the behaviour is delivered upstream) | T24F | fix task **T24G** (card to be written) |
| `POLICY_MIN_CONTEXT_LEN` is carried into the vector and never used | T17F | known, recorded in this document |
| `HttpUrlConnectionBuilder` has no caller in `java/src` | T19F | information: the check that was added there is not executed in the product |

**Not verified by the review:** the native code was neither built nor executed (the NDK build is not part
of the command); the behaviour on a device was not checked; the review covered `299fd7e`, not the later
merges.
### T23 merged (3de99b1): the four screens are in the navigation

The four screens of the constructor are registered and reachable: the group "Constructor"
(`ConstructorMenu`, a `UserSettingsMenu` with `registerNavPath = true`) is in the list `SettingsMenus`
of `SettingsNavigator.kt`, and the four routes are named in ONE place, `ConstructorRoutes`
(`constructor/provider`, `constructor/catalog`, `constructor/providerLog`, `constructor/quality`).
The menu and the graph of the navigator use the same constants, and the graph is built from the list
of the screens, so the registration cannot drift from the menu. The catalog screen got the title
with the back arrow it did not have. Five new string keys were added at the end of
`java/res/values/strings.xml` (no existing line was touched).

**Where the user reaches them:** the home screen of the settings renders only `HomeScreenLite`, so
the group is not a row of the home screen - the four screens open through the SEARCH of the
settings. The group page itself has the back arrow of `UserSettingsMenu.render()`.

323 tests, 0 failures in 21 suites on the merged tree (`e390c9c`).

### T25 merged (7fa5696): the documentation of the constructor

Three documents, 926 lines: `docs/architecture.md` (the layers, what each layer owns, where a new
engine or a new provider is plugged in, the frozen contract, the points of extension),
`docs/licensing.md` (the three groups of files, the SPDX header, the rule of the repository, the
third-party parts and the state of `libs` in this checkout) and `docs/user-guide.md` (the four
screens, what the user clicks and what happens, and what the user CANNOT do yet).

The agent checked its own facts instead of trusting the notes: 50 paths with `Test-Path`, 192
identifiers against the sources of 126 files, the list of the added files with the SPDX header
(`git diff --diff-filter=A 0e47cda..constructor/main`: 59 files, 53 with the header, 6 without -
3 working notes and 3 files of `tools/agent/`).

**The guide was corrected after the merge:** it was written while T23 was not merged and it said that
the four screens are not reachable from the settings. Now they are, through the search of the
settings; the sentence was corrected in the merge.

**What the guide states as a limit of this build (and the agent verified it by grep):** the counters
of the quality (`recordAccepted|recordRejected|recordCorrected`) are called only from the tests,
so the statistics screen shows zeros; `registerLocalLmEngine` and `registerRemoteEngine` have no
call site in the product; the key `LogWriteContent` is declared but nobody reads it yet (that is
T20F).
### T20F merged (8bc515f): the option "write the content" of the journal is a setting

The frozen key `ai_provider_log_write_content` is read now: `ProviderConfig` got the field
`logWriteContent` (default false) and `ContextProviderSettingsSource.read()` reads it with
`ProviderSettings.LogWriteContent`. The engine passes the value of the request to the journal
(`ProviderRequestLog.record(entry, writeContent)`), and the content of the request and of the answer
is PREPARED only when the option is on - with the default the content does not even exist.

The three minors of the review of wave 4B are closed at the same time:

- **the rule of the bearer token** now takes both spellings (`Bearer <token>` and `bearer: <token>`)
  and only treats the word as a token when it looks like a credential (a digit, a dash, an
  underscore or a length of 24 and more); the ordinary text "bearer of bad news" stays untouched;
- **the reason of a refused endpoint** is now `config` and not `error`: the engine asks the ONE
  implementation of the rule, `ProviderEndpoint.check()` (the file of T13F), and its own copies of
  the rule (`buildUrl`, `pathOf`, `hostOf`, `isTransportAllowed`) are deleted;
- **the dead fixture** of the test file is gone: the messages of the logger are asserted now, and
  the reasons `config`, `insecure`, `no-context` and `cancelled` and the truncation of the content
  have their own tests.

The merged tree after T20F: **338 tests, 0 failures, 0 errors, 0 skipped in 22 suites**.
### T19G merged (6f65eb5): the master switch is published when the setting is written

The finding of RV6 is closed: the state of the master switch of the network is published in ONE place,
the backend of the provider settings (`ContextProviderSettingsBackend`),

- when the value is WRITTEN - the publication happens after the value reached the datastore, so the
  stored value and the published value are the same;
- when the value is READ - the published value is the STORED one, so any path of the loading of the
  settings publishes it, not only the loading of the screen.

Only the key `ProviderSettings.OfflineOnly` touches the network state: the other seven keys of the
backend never change it. The window of the finding is closed: the download of a model package and the
reading of the manifest of the user cannot leave the device after the user switches the offline mode
on. The behaviour of the provider path is unchanged (it still reads the fresh configuration itself),
and the default of the setting (false) is unchanged - a fresh installation stays online.

To make the rule testable on a plain JVM, the backend takes the storage in its primary constructor and
the datastore storage moved into a private nested class; the secondary constructor `constructor(context:
Context)` keeps the production wiring, so the screen did not change.

The merged tree after T19G: **344 tests, 0 failures, 0 errors, 0 skipped in 22 suites**.
### T16G merged (af6d16f): the deletion of a package removes its temporary files

The finding of RV6 is closed: `deletePackage()` tries ALL three targets without the short circuit -
the directory of the package, the temporary payload `<key>.part` and the temporary manifest
`<key>.json.part` in the root of the storage. The result of the method still says whether something
was removed, the call does not throw when the key does not exist, and the names `.` and `..` are
still refused.

**What the agent added beyond the short circuit:** the files of a package key are now written and
removed under a lock of that key (`PackageLock`, a `ReentrantLock` with a count of the users), so
a download that runs at the same time as the deletion cannot write its file back after the deletion.
The lock is taken outside the monitor of the map, the entry is removed when the last user is gone,
and the download holds it inside `withContext(Dispatchers.IO)` - the lock is taken and released by
the same thread, because the part between them is a blocking function and does not suspend.

**Note for the next review (this is an observation of the orchestrator, not a finding of the agent):**
the downloader now carries TWO synchronisation mechanisms for the same key: the registry
`runningDownloads` (serializes the downloads of one key) and the new `PackageLock` (serializes the
writing and the removal of the files of the key). They are complementary and not duplicates, but the
next independent review has to judge whether the second one is needed and whether the deletion, which
now waits for a running download of the same key, is the right behaviour for the user.

The merged tree after T16G: **349 tests, 0 failures, 0 errors, 0 skipped in 22 suites**.
### T24G merged (95b911e): the model of the setting cannot point outside the model directory

The finding of RV6 is closed: the name of a model that comes from the value of the setting
`lmModelsByLanguage` goes through the rule of the loader before it is used as the name of a file.
The rule is NOT invented here: it is the rule of `ModelPackageDownloader` - the name must not be empty,
must not be `.` or `..`, must not carry a path separator or a colon, and every character that must
not appear in the name of a file is replaced by `_` (the rule of `sanitizeName` of the loader).

A name that cannot be used (`en:../../x`) makes the whole value of that language IGNORED, with a
warning that names the language and NOTHING else - neither the name nor a path. The file is built
from the safe name, and its canonical path is checked to be inside the model directory.

The duplicated `isSafeDirectoryName` (it existed twice in the file) is now one rule in the companion
of the class.

**What changes for the user:** a value of the setting that carries a path is refused instead of
being read from outside the model directory. That behaviour was delivered upstream (the old
`ModelPaths.getModelOptions` did the same), so this is the closure of the promise of the contract,
not a regression.

The merged tree after T24G: **360 tests, 0 failures, 0 errors, 0 skipped in 22 suites**.

### The SPDX header of the working notes

The NOTICE claims that every file that the fork added carries the SPDX header. Three working notes
(`docs/build/baseline.md`, `docs/build/status.md`, `docs/parallel/contracts.md`) did not carry it -
the orchestrator added it to them. The three files of `tools/agent/` are the task T27 (in work).

### T21F merged (7e35035): the counters of the quality are fed by the flow of the suggestions

The screen of the statistics showed zeros because nothing called the counters: the store was a dead
class, exactly like the offline guard was before the task T19F. The three events are now hooked in
the real input flow of the keyboard:

- accepted - `InputLogic.java:533` in `onPickSuggestionManually`: the user takes a word of the strip.
  The hook is after the early exits of the punctuation, of the undo and of the application words, so
  only the words of the keyboard are counted.
- rejected - `InputLogic.java:2842` in `commitTyped` and `InputLogic.java:2921` in
  `commitCurrentAutoCorrection`: the user commits a word that the strip did not offer. The list of
  the offered words is taken BEFORE the commit, so a race with the strip cannot produce a false
  count.
- corrected - `InputLogic.java:2239` in `revertCommit`: the user undoes the correction of the
  keyboard with a backspace. The path is only reached when the committed word is not the typed one.

The store is reached from the product code through `EngineWiring.qualityStore()`, the same holder
that the screen of the statistics reads. The counting is a side effect: no word of the strip
changes, there is no I/O, no lock on the hot path and no exception of the counter ever reaches the
input path - the input logic falls back to a disabled recorder when the store is not reachable.

**What is deliberately NOT counted:** the replacement of a correction by the user inside a word (the
move of the cursor erases the only record of the correction), the autocorrection that the user left
alone, the swipe path and the words of the applications. A counter that stays at zero is better than
a counter that lies.

The merged tree after T21F: **369 tests, 0 failures, 0 errors, 0 skipped in 23 suites**.

### RV7 (review of the wave 5): FAIL - three confirmed majors, no blockers

The review of the seven merges of the wave (T13F, T18F, T20F, T19G, T22, T23, T25) is finished. The
reviewed tree was `6f65eb5` + one documentation commit: **344 tests, 0 failures, 0 errors, 0 skipped**
in 22 suites, `BUILD SUCCESSFUL in 2m 13s` (the test task did not hang).

| Task | Verdict | One line |
|---|---|---|
| T13F | ACCEPT WITH NOTES | the rule of the endpoint is in one place and the screen and the engine agree, but the promise "a write of the settings is never lost" is stronger than the truth |
| T18F | ACCEPT WITH NOTES | the activation survives the closing of the screen, the progress is cleared, an uninstalled package is refused - but the refusal is bound to `name@version` while the value is written by name |
| T20F | **REJECT** | the option "write the content" became a setting of the engine, but the screen does not write it: the switch of the UI is dead |
| T19G | ACCEPT WITH NOTES | the state is published on the write, a foreign key does not move it, the read path publishes the stored value - but the state of the process is only refreshed by the paths that read the setting |
| T22 | ACCEPT WITH NOTES | the local suggestions do not change when the provider is off, the engine is asked only when it is allowed, with a bounded wait and not on the UI thread - but the production path does not implement the order that the document describes and that the test "proves" |
| T23 | ACCEPT WITH NOTES | the four screens are registered, reachable and able to give the control back - but the binding "route -> screen" is duplicated and is not pinned by the test |
| T25 | **REJECT** | three documents contradict the code |

**The three majors (all confirmed by the reviewer):**

1. **T20F - the switch of the journal is dead.** The screen writes only the in-memory flag
   `ProviderRequestLog.writeContent`; the engine reads the frozen setting
   `ai_provider_log_write_content`. The proof: `grep "LogWriteContent" java/src` gives one reader
   and zero writers, so the setting is always false and the content is never written. The user turns
   the switch on and nothing changes. Fix: task **T20H** (the screen writes the frozen setting, the
   product path is proven by a test).
2. **T13F - "a write of the settings of the provider is never lost" is false.** The comment of
   `launchProviderWrite` (`ProviderViewModel.kt:233`) and the user guide promise more than the code
   does. The reviewer read the bytecode of the real artifact
   `androidx.datastore:datastore-core-android:1.1.7`: the transformation of `updateData` runs in the
   CONTEXT OF THE CALLER, so a job that is cancelled before the write actor applies it loses the
   value. The test does not see it because its fake (`SlowBackend`) writes the value BEFORE the
   suspension point, the opposite of the real behaviour. Fix: task **T13G**.
3. **T25 - the documents contradict the code.** Five concrete contradictions: the user guide says the
   option of the journal "is not read by any path of the product" (it IS read), the architecture
   document says `ProviderRequestLog.writeContent` decides (it decides nothing), the architecture
   document describes the insertion of the remote words into the order of the strip (the product only
   takes the new words and sorts them by the score), the inventory of the files of the fork is wrong
   (65 files added and 59 with SPDX, 22 test files and 9 screens - not 59/53 and 20), and the user
   guide says the labels of the four screens are literals in the Kotlin files (they are in
   `strings.xml` since T23). Fix: task **T25H**.

**Nine minors, each of them a separate fix task (the wave is not rebuilt, the debt is closed by fixes):**

1. T22 - a remote word can push the worst local word out of the strip: `SuggestionResults.add` drops
   the last entry when the strip is full (capacity 40) and the comparator is the score; the score of a
   remote word is scaled by the maximum of the local scores, so with an active local LM it stands
   above every dictionary word.
2. T22 - `EngineWiring.LocalSeams` is a global mutable object that is filled for every request: two
   parallel requests would read the `composedData` of each other; `registerLocalEngines` also
   creates a new `LocalDictionaryEngine` on every request.
3. T18F - the refusal of the activation compares `packageKey` = `name@version` while the value is
   written as `<lang>:<manifest.name>`: a catalog with a newer version cannot activate a model that
   is already installed.
4. T18F - `activationScope` of the catalog is never cancelled: a `SupervisorJob` and a dispatcher
   leak per screen.
5. T13F - the code is wider than the frozen contract: `ProviderEndpoint` accepts the long form of the
   IPv6 loopback (`0:0:0:0:0:0:0:1`), the contract lists three hosts. The contract document is
   corrected by the orchestrator.
6. T13F - `ProviderConfig` is a data class without a `toString()`: the generated one prints the API
   key in clear text.
7. T20F - a short bearer token (`Bearer abcdefgh`) is not recognised as a secret by
   `isCredential` and would reach the journal when the option is on.
8. T23 - the binding "route -> screen" exists in three places and the test compares only the SETS of
   the routes: a swap of two screens would pass the test.
9. T19G - the state of the master switch of the process is refreshed only by the paths that read the
   setting: a stored `offline_only = true` is not published until a screen reads it.

**Five tests that do not prove what they claim** (recorded, to be covered by the fixes):

1. `ProviderViewModelTest` - the fake writes the value before the suspension point, so it proves
   nothing about a real datastore.
2. `EngineWiringTest` - five tests call `EngineWiring.merge(...)`, a function the product never
   calls: the production path goes through `mergeRemote` and the score order of
   `SuggestionResults`.
3. `ConstructorMenuTest` - compares the sets of the routes, not the route -> screen pairs.
4. `ProviderEndpointTest` - the test is named after the contract and pins a fourth loopback host that
   the contract does not have.
5. `ProviderRequestLogTest` - this one is a GOOD test: it proves that the SETTING decides, and it is
   what makes the dead switch of the UI visible.

**Not verified by the review (honest limits):** the native part was not built (the native library does
not load on this machine), so the geometry of the gesture was only verified up to the request object
and not up to the native consumer; the real datastore on a device was not run (the conclusion comes
from the bytecode of the exact artifact); the production seams of the settings are covered only by
fakes; the screens were not launched on a device; `libs/` holds a patched community build of the
swipe library.

### The wave after the verdict of RV7: the fixes of the majors and the engine of the rewriting

The quota of the Token Plan hit the ceiling of the package (2067) again at 21:53: the four agents of
the wave (T26, T27, T28, T20H) died at the same moment. Nothing was lost and the wave was NOT
rebuilt: the orchestrator finished the same tasks in the same worktrees, with the same rules (one
branch for a task, one commit for a task, the local placeholders are never committed).

**Merged:**

- **T26 (`6468546`)** - the acceptance suite of the priority scenario: 18 tests that cover the ten
  points of the checklist of the plan (the provider is off by default, the provider sends only the
  last N words, the offline mode sends nothing, a failing or a late provider keeps the local
  suggestions, a broken package with a wrong checksum is not installed, a package of a user URL is
  installed from a local server, the threshold per language changes the result, the local mode is
  unchanged, the default trace holds no network call, the SPDX headers and the NOTICE are right).
  The agent proved the tests are not vacuous: four mutations of the code made exactly the four
  expected tests fail.
- **T27 (`8c89099`)** - the final revision of the licenses: the NOTICE describes the components of
  the tree, the README carries the notice of the modification, the three files of `tools/agent/` carry
  the SPDX header, and `NoticeComponentsTest` keeps the NOTICE honest against the tree.
- **T28 (`e7d9dcd`)** - the engine of the rewriting of a text with an LLM, as a separate operation
  and not as a suggestion: the contract of the capability is frozen in the task
  (`engine/transform/`: `TransformKind`, `TextTransformRequest`, `TextTransformResult`,
  `TextTransformEngine`, `RemoteTransformEngine`), 22 new tests, 391 tests in 24 suites in the
  worktree. The engine reuses the transport, the JSON, the rule of the endpoint, the settings and the
  policy of the provider: no second HTTP client and no second rule. Only the text of the user and
  the kind of the operation leave the device; the offline mode, a disabled provider, an unknown type
  of provider, a refused endpoint, a custom rewriting without an instruction and a translation
  without a target language are all refused BEFORE the transport is called; an error, a timeout and an
  answer that cannot be read give the original text back, and no failure reaches the caller.
- **T20H (`71fe4cd`)** - the fix of the first major of RV7: the switch of the journal writes the
  frozen setting `ai_provider_log_write_content` through the backend of the settings, and the state
  that the screen shows is the state of that setting. The write runs in the scope of the PROCESS
  (one scope for the whole process, nothing to cancel, no leak per screen - the pattern the review
  found leaky in the catalog is not repeated here). The global flag
  `ProviderRequestLog.writeContent` decides nothing and says so. The test proves the PRODUCT path:
  the switch writes the setting, the engine reads the settings of the application, and the journal
  keeps the content of the request and of the answer only when the setting is on.

## Wave 6

| ID | Task | Branch | State |
|---|---|---|---|
| T22G | remote word does not take the place of a local one | `agent/T22G` | **merged** - `839257f`. The strip keeps the place of the local words: the room that is left is `limit - localSuggestions.size`, so a word of the network is dropped when the strip is full |
| T18G | the installed package is matched by the name of the model | `agent/T18G` | **merged** - `48bbce5`. The setting names a MODEL, so the comparison is by the name of the manifest and by the language; the activation of a package runs in a scope that outlives the screen |
| T20I | the journal hides the token of the bearer | `agent/T20I` | **merged** - `4213dc2`. Every token that follows `bearer` is hidden, unless it is an ordinary word |
| T20J | the key of the provider is masked in the printed snapshot | `agent/T20J` | **merged** - `0ff0d39`. `ProviderConfig.toString()` prints `apiKey=***` |
| T23G | every route of the constructor opens its own screen | `agent/T23G` | **merged** - `3eed379`. The graph of the navigator is built out of the list of the screens, so a route cannot open the screen of another one |
| T25H | the documents of the fork describe the code as it is | `agent/T25H` | **merged** - `4a43800`. The five contradictions of the review RV7 are closed |
| T13G | the writes of the settings of the provider run in the scope of the process | `agent/T13G` | **merged** - `0c7d103`. One scope for the whole process and one entry point, so a write can never die with the composition. The test is differential: the same write is lost in the scope of the screen and kept in the scope of the process |
| T18H | the test of the scope of the activation checks the product | `agent/T18H` | **merged** - `968ad37`. The test of T18G contradicted its own helper and could never be true; it now builds the view model of the product without a scope of its own |
| T30 | the voice input chooses a local model package or a server | `agent/T30` | **merged** - `e782b63`. 20 tests; the mutations (the rule of the endpoint and the feature `asr_v1` removed) break exactly the tests that guard them; `voiceinput-shared` is untouched |
| T32 | the synthesis of the speech chooses the system engine or an external one | `agent/T32` | **merged** - `ebef073`. 19 tests; the mutation of the guard of the offline mode breaks exactly two tests |
| T29 | the screen of the transformation of a text and the action that runs it | `agent/T29` | **merged** - `64ab046`. 21 tests on the view model; the screen and the action register nothing by themselves |

**In work (see the wave 7 below):** the screens of the wave and the integration of them.

**The gaps that the tasks of the wave wrote down:**

- T30 does not transcribe on the server: the layer checks that the server of the user is alive and
  knows the model (a probe of `GET {base}/v1/models`), and the request of the recognition itself is a separate task;
- the keys with the prefix `asr_` belong to T31;
- T32 passes only the model, the text and the name of the voice to the external engine (rule R7 of
  the task), so the speed and the language stay with the system engine;
- the Android part of the synthesis (`AndroidTtsEngine`) is not unit tested: it needs a real `TextToSpeech`;
- the branch T18G was merged without a build and its test contradicted its own helper: the defect was
  found by the first full run on the merged tree and was closed by the separate task T18H.

## Wave 7

| ID | Task | Branch | State |
|---|---|---|---|
| T31 | the screen of the choice of the ASR model | `agent/T31` | **merged** - `08586f6`. 15 tests on the view model; the screen registers nothing by itself, the navigation task owns that |
| T33 | the screen of the engine of the synthesis and of the voice | `agent/T33` | **merged** - `0fcffd5`. 25 tests; the key of the user is masked, the offline mode is shown as a warning, the check of the service goes through the transport of the provider |
| T34 | the transformation of a text is reachable | `agent/T34` | **merged** - `e4b3d41`. The route `constructor/transform` and the item of the menu of the constructor; the action `transform` in the registry of the actions, with the text that the user has selected in the editor |
| T19H | the state of the master switch is published when the process starts | `agent/T19H` | **merged** - `d47ce43`. 7 tests; the mutation that publishes the inverted value breaks exactly the three tests that guard the publication. The stored `offline_only = true` now reaches `NetworkSwitch` before the first connection of the process |
| T22H | the seams of the local engines belong to the request | `agent/T22H` | **merged** - `f435467`. 6 new tests; the mutation that puts the values of the request back into a global holder breaks exactly the four tests that guard the request. The global `EngineWiring.LocalSeams` is gone: the values travel in `EngineWiring.RequestContext` and the engine of the dictionary is built for its request |
| T35 | the screens of the ASR model and of the synthesis are reachable | `agent/T35` | **merged** - `e156641`. The route `asrProvider` in the menu of the voice input, the route `constructor/tts` in the menu of the constructor, and the navigator of the settings is given to EVERY screen of the constructor, so the arrow "back" returns to the menu |

**The wave 7 is closed:** the six merges above are in `constructor/main`, and the tree is green.

**In work:** T36 (the acceptance suite of the project covers the recognition, the synthesis and the
rewriting), RV8 (the independent review of the waves 6 and 7).

**The gaps that the tasks of the wave wrote down:**

- T34 reuses the name of the settings screen for the label of the action (`transform_settings_title`)
  and the icon of the text editor (`edit_text`): the button of the action and the button of the
  text editor look the same on the panel of the actions;
- the screen of the speech reuses the icon `text_prediction` of the screen of the statistics, so two
  items of the menu of the constructor have the same icon; a new drawable was not added on purpose;
- the screen of the ASR model takes the navigator of the settings from `LocalNavController`, so its
  arrow "back" works as it is: it is the only screen that does not need a parameter;
- the route `asrProvider` is a literal in two files: `VoiceInput.kt` (the item of the menu) and the
  object `AsrProviderScreenRoute` in `SettingsNavigator.kt` (the registration). The object is separate
  on purpose: the class `SettingsNavigatorKt` pulls the menus of the settings, which need a device,
  so a test on a plain JVM cannot read the route out of it;
- the wiring of T19H in `LatinIME.onCreate()` is verified by the compilation and by the reading of
  the code, not by a unit test: an `onCreate()` of Android cannot run on a plain JVM. A future
  change that deletes the call would not be caught by the suite of the tests;
- the publisher of T19H swallows every `Throwable` of the reader, so a real problem of the settings
  stays invisible: the published state keeps its previous value and the network stays allowed;
- T22H made `context` a mandatory parameter of `EngineWiring.registerLocalLmEngine`. Nothing calls
  it in the product or in the tests today, so the behaviour of the product did not change, but a
  future caller has to pass the context of its request;
- T22H still builds the engine of the dictionary again for every request. The registry keeps ONE
  engine per id, so nothing leaks, and a test guards it;
- the value of the threshold of the autocorrection is NOT migrated: the slider writes
  `policy_autocorrect_threshold` and nobody reads `lm_autocorrect_threshold` any more, so a user
  who moved the slider in an earlier build loses the value silently and gets 4.0. The decision of
  the owner is still open.

## Wave 8b (the fixes of the findings of RV8)

| ID | Task | Branch | State |
|---|---|---|---|
| T36 | the acceptance suite covers the recognition, the synthesis and the rewriting | agent/T36 | **in work**. The agent wrote 21 new tests (items 11 to 14 of the checklist of the suite) and the suite was green with 581 tests when the quota took the agents down |
| T37 | the choice of the model of the voice input is applied (MAJOR-1) | agent/T37 | **in work** |
| T38 | the speech of the external engine is played (MAJOR-2) | agent/T38 | **in work** |
| T39 | the key is never printed, the transport of the synthesis asks the policy, the publisher owns the state of the process | agent/T39 | **in work** |

**The rule of this wave:** every finding of a review is closed by a SEPARATE task, and the wave is
never rebuilt. The verdict of RV8 stays REJECT until the two majors are closed and the tree is
green again.

## Review RV8 (the waves 6 and 7)

**Verdict: REJECT.** The tree that was reviewed: `e156641`, the base of the series `8c89099`. Ten
merges, 44 unique files. The reviewer ran the suite himself with `--rerun-tasks` (the plain command
reported UP-TO-DATE and did NOT run the tests): **560 tests, 0 failures, 0 errors, 0 skipped, 38
suites**.

**What holds.** The frozen contract is respected (the 15 frozen files are byte-identical to the base,
no signature changed, no key added, one rule of the endpoint, one policy of the network). The offline
promise holds on EVERY path that exists: the refusal happens before the transport is touched, proven
by the call counter of the fake transport (the rewriting, the synthesis, the ASR server, the download
of the packages). Nothing sensitive leaks: the key travels only in the header `Authorization`, never
in the body, never in the URL, never in the journal, never in the printed form of the settings. The
default behaviour is unchanged: the provider is off, the local suggestions keep the same words with
the same scores, and the new action `transform` was appended LAST in the registry, so the codes of
the existing actions do not shift. The six routes of the constructor are registered once each, and
the back arrow works on every screen.

**The two majors.**

1. **The ASR backend is unreachable from the product.** The five keys `asr_mode`,
   `asr_local_package_key`, `asr_server_base_url`, `asr_server_api_key` and `asr_server_model`
   are written by `AsrProviderViewModel` and read NOWHERE else; `AsrRegistry` is never instantiated
   by the product. The voice input always uses the built-in Whisper model: the user can enter an
   endpoint, a key and a model that nothing will ever use. Fix task **T37**: the choice of the model
   is applied (the bridge `ModelFileFile` and `AsrRegistry.modelLoader(resolution)` already exist),
   and the screen says that the mode "on your server" is not connected yet, because the request of the
   recognition to the server is a separate task that does not exist yet.
2. **The audio of the external synthesis is fetched and thrown away.** `TtsViewModel.check()` looks
   only at `result.isSuccess` and `result.error`; the bytes `result.audio` are read nowhere, and
   the tree has no player of arbitrary bytes (the only player, `SoundPlayer` of the voice input,
   plays the two short sounds of the interface). The user presses the button, the request goes out,
   the screen says "OK" - and the user hears nothing. Fix task **T38**: a playback seam in the screen
   layer, and the check button speaks.

**The eight minors.** Three are being fixed now: the key is printed in clear by `TtsConfig`
(`TtsConfig.toString()` was proved by a compiled probe of the reviewer), the transport of the
synthesis is the only HTTP transport of the tree that does not ask the policy before opening the
connection, and the rewriting writes the process-wide state of the master switch that belongs to its
publisher alone - fix task **T39**. The rest are recorded below and are not forgotten.

| # | Finding | Where |
|---|---|---|
| m-4 | the constant `screenName` is read only by the test, and the test compares a literal with itself | `uix/settings/SettingsNavigator.kt:117`, `SettingsNavigatorTest.kt` |
| m-5 | `assertSame(screens.first().screen, bound.first().second)` compares the screen with itself | `ConstructorMenuTest.kt` |
| m-6 | the SPDX check of the acceptance suite does not cover the directories of the waves 6-7 (`latin/tts`, `pages/transform`, `pages/tts`, `pages/voiceinput`) | `AcceptanceSuiteTest.kt` |
| m-7 | the 13 new keys live in three screen-local objects, while the frozen `ProviderSettings.kt` says that all the keys live there | `engine/ProviderSettings.kt:31` |
| m-8 | the rewriting writes the state of the whole process | `engine/transform/RemoteTransformEngine.kt:118` |
| m-3 | a third HTTP client stack was added to the tree (the duplication of the redirect policy, the timeouts and the lifecycle of the connection) | `tts/RemoteTtsEngine.kt` |

**The honest limits of the review:** no runtime and no UI verification (nothing was built, installed
or launched; the screens are verified by reading the code and by the registration tables), the native
path is not verifiable on a JVM, no request was really sent (the refusals are proven with the call
counters of the fake transports), the merges of the earlier waves were read only where they meet the
waves 6 and 7, and no fix was applied by the reviewer.

## Wave 8b is merged (the tree is green again)

The four tasks of the wave are merged into `constructor/main`:

| ID | Task | Merge | What it closed |
|---|---|---|---|
| T36 | the acceptance suite covers the recognition, the synthesis and the rewriting | `455d698` | the acceptance suite of the project: 21 new tests, the checklist reaches 40 tests |
| T37 | the choice of the model of the voice input is applied | `e68f8f1` | MAJOR-1 of RV8 |
| T38 | the speech of the external engine is played | `5ffca27` | MAJOR-2 of RV8 |
| T39 | the key is never printed, the transport of the synthesis asks the policy, the publisher owns the state of the process | `47910e5` | three minors of RV8 (the key in clear, the transport without the guard, the rewriting that wrote the state of the process) |

**The integration defect that the merge of the wave found, and that the build proved.** T38 added a
mandatory parameter `player` to the constructor of `TtsViewModel`; the acceptance suite of T36 was
written before that and constructed the view model without the player, so the merged tree did not
compile at all. The defect was found by the BUILD of the merged tree, not by a review. Fix (the
orchestrator, `b997f33`): the acceptance suite got a fake `SpeechPlayer` (the seam of T38) and a
new test `item12_theAudioOfTheExternalEngineIsPlayed` — the bytes of the answer of the external
engine reach the player, so MAJOR-2 is closed at the level of the acceptance too, not only at the
level of the unit test.

**The contract of the keys (m-7), fixed by the orchestrator.** The finding said that the 13 keys of
the waves 6-7 live in three screen-local objects, while the frozen `ProviderSettings.kt` says that
all the keys of the constructor live there. The orchestrator added the 13 keys to the frozen file
(`419f9d0`) with the same names, types and defaults and added them to the table of
`docs/parallel/contracts.md`; task **T42** now makes the three screen objects point at them, so
that every key of the tree has exactly ONE declaration. The precedent is the commit `9130f24`
(`policy_personal_weight`, `policy_enable_local_lm`).

**The state of the tree after the merges (measured, not estimated):** `419f9d0` — **608 tests, 0
failures, 0 errors, 0 skipped, 41 suites** (`--rerun-tasks`, the counters read from the XML reports
of `build/test-results/testUnstableDebugUnitTest`). The acceptance suite holds 40 tests.

## Wave 8v (the rest of the findings of RV8)

Four tasks, four worktrees, four branches, no shared file.

| ID | Task | Branch | What it closes | The files it owns |
|---|---|---|---|---|
| T40 | the tests of the registration prove something | agent/T40 | m-4, m-5 | `SettingsNavigator.kt` (only `AsrProviderScreenRoute`), `SettingsNavigatorTest.kt`, `ConstructorMenuTest.kt` |
| T41 | the licence check covers every file of the constructor | agent/T41 | m-6 | `AcceptanceSuiteTest.kt` (only the part of the coverage) |
| T42 | the keys of the screens come from the frozen `ProviderSettings` | agent/T42 | m-7 | `TtsViewModel.kt`, `AsrProviderViewModel.kt`, `TransformViewModel.kt` (only the objects of the keys) |
| T43 | the publisher is the only writer of the state of the process | agent/T43 | the six writers of the state of the process | `EngineWiring.kt`, `RemoteProviderEngine.kt`, `OfflineGuard.kt`, `ProviderViewModel.kt`, `OfflineSwitchPublisher.kt` |

**What is still open after this wave:** m-3 (a third HTTP stack in `tts/RemoteTtsEngine.kt`) and the
independent re-review of the waves 6-8 (RV9). The verdict of RV8 stays REJECT until the re-review.

**Why the two majors are closed.** MAJOR-1: the choice of the model of the voice input goes through
the bridge that already existed (`ModelFileFile` + `AsrRegistry.modelLoader`), and the screen says
plainly that the mode "on your server" is not connected yet — the request of the recognition to a
server is a separate task that does not exist. MAJOR-2: the playback lives in the screen layer (the
seam `SpeechPlayer`), the engine only hands the bytes over, and the acceptance suite proves that the
bytes of the answer reach the player.

## Waves 8v and 8g (the rest of the findings of RV8 are closed)

| ID | Task | Merge | What it closed |
|---|---|---|---|
| T41 | the licence check covers every file of the constructor | `86383f3` | m-6 |
| T43 | the publisher is the only writer of the state of the process | `9c6f8e5` | the six writers of the state of the process |
| T42 | the keys of the screens come from the frozen `ProviderSettings` | `4ad6d53` | m-7 |
| T40 | the tests of the registration prove something | `4f5de7c` | m-4, m-5 |
| T44 | the rules of the connection live in one place | `7ee2e92` | m-3 |

Plus two commits of the orchestrator: `5d808e5` (the docstring of `NetworkSwitch` and three
places of the documentation that described the OLD owner of the state of the master switch) and
`3caac99` (the same tautology of m-4 that lived in the acceptance suite, outside the ownership of
the agent of T40).

**The state of the tree after the merges (measured, not estimated):** `27ac1fe` — **626 tests, 0
failures, 0 errors, 0 skipped, 44 suites** (`--rerun-tasks`, the counters read from the XML reports).

**What each finding became:**

- m-4: the constant `screenName` is not dead any more — the screen is registered under its name and
  the route opens the screen that is registered under that name — and the test compares it with the
  real name of the composable function of the product, read from the bytecode.
- m-5: the tautological `assertSame` is gone. The tests compare a literal table of "route ↔ title"
  (written in the test itself) with the screens, with the menu and with the graph, and they check
  that every route that a menu item opens is registered in the graph.
- m-6: the check of the header covers the four directories of the waves 6-7 and the file
  `uix/actions/TransformAction.kt`; 104 sources of the constructor are covered and none is left out.
- m-7: the 13 keys are declared ONCE, in the frozen `ProviderSettings`; the three screen objects
  point at them, and the test compares them by IDENTITY (the `equals` of a datastore key compares
  only the name, so a duplicate would slip through an equality check).
- m-3: the rule of the redirects, the rule of the timeouts and the rule of the lifecycle live in
  `network/HttpTransportRules.kt`; the three transports ask them and none of them decides anything
  on its own any more.
- the six writers of the state: `NetworkSwitch.setOfflineOnly` is called from ONE place of the tree,
  the publisher. The wiring, the engines and the guard ask the policy.

**The honest limits of these fixes:** the identity of the composable behind a route cannot be proven
on a plain JVM without rendering it, and the tests say so; the real behaviour of `HttpURLConnection`
on a redirect that carries a token is not verified on a device; the counters of the transports live
on fakes, so the network is never really touched.

**The inventory of the licences was recounted:** `27ac1fe` — **118 files added by the fork, and
EVERY one of them carries the SPDX header** (none without).

**Review RV9 is running:** the independent re-review of the waves 6-8, with the eleven findings of
RV8 checked one by one, each of them either CLOSED or STILL OPEN with the evidence.

## Review RV9 (the re-review of the waves 6-8)

**Verdict: ACCEPT WITH NOTES.** No blocker and no major. The independent reviewer ran the suite
himself on the tree `27ac1fe` with `--rerun-tasks`: **44 suites, 626 tests, 0 failures, 0 errors,
0 skipped**. The range of the review: the base `8c89099` to `27ac1fe`, 84 files, +13880 / -585.

**The eleven findings of RV8: all CLOSED**, each one with the evidence of the reviewer.

| # | Finding | How it is closed |
|---|---|---|
| MAJOR-1 | the layer of the ASR was unreachable from the product | the product builds the registry and applies the chosen package (`AsrModelProvider` -> `resolveLocal` -> `modelLoader`); the server mode is declared as not connected on the screen |
| MAJOR-2 | the audio of the external synthesis was thrown away | the playback lives in the screen layer (`SpeechPlayer`), the engine hands the bytes over, the acceptance suite proves that they reach the player |
| m-1 | the key was printed in clear | `TtsConfig.toString()` masks it, the test proves it |
| m-2 | the transport of the synthesis did not ask the policy | it asks it before the connection is opened, the counter of the seam stays at zero |
| m-3 | a third HTTP stack | the rules live in `network/HttpTransportRules.kt`, the three transports ask them |
| m-4 | the dead constant and the literal against itself | the constant is load-bearing in the product and the test reads the name of the function of the product from the bytecode |
| m-5 | the tautological `assertSame` | an independent table of expectations in the test, the route of the item read from the item itself |
| m-6 | the SPDX check did not cover the waves 6-7 | the four directories and the shared file are covered; 104 sources, none left out |
| m-7 | the 13 keys in three screen objects | they are declared once, in the frozen `ProviderSettings`, and the test compares them by identity |
| m-8 | the rewriting wrote the state of the process | it asks the policy of its own snapshot |
| the six writers of the state | `NetworkSwitch.setOfflineOnly` is called from ONE place of the tree, the publisher |

**The five minors of RV9 and what happens with them:**

| # | Finding | What happens |
|---|---|---|
| 1 | the SPDX check does not cover `network/HttpTransportRules.kt` (the new file of the wave 8g) | FIXED by the orchestrator, `3302d4b` |
| 2 | the two tautological `assertSame` that were left in the acceptance suite | FIXED by the orchestrator, `3302d4b` |
| 3 | the import of a configuration replaces the whole set of the preferences, so the state of the process stays stale and the paths that follow it may reach the network | fix task **T45** |
| 4 | the global mirror `ProviderRequestLog.writeContent` is written and never read | FIXED by the merge `b7f2194`: the copy is gone, the argument of `record` decides, and it comes from the snapshot of the request |
| 5 | the server path of the recognition is unreachable from the product | FIXED by the merge `058d1d5`: the path carries the marker `ReservedAsrServerPath`, and the promise of the screen is pinned by a test on the product path |

**The honest limits of the review RV9:** nothing was built as an APK, nothing was installed and
nothing was launched (no runtime and no UI verification: no rendering of Compose, no real navigation,
no MediaPlayer, no TextToSpeech); NOT ONE real network request was sent (the refusals are proven with
the counters of the fake transports); the native path (JNI, `LanguageModel`, the options of the
suggestions) is not verifiable on a JVM and was accepted because the two native files have no diff;
the scenario of the import of a configuration was READ and not reproduced on a device; the reachability
of the reserved server path was established by a static grep of the calls in `java/src`.

## Wave 9 (the five minors of RV9)

| ID | Task | Merge | What it closed |
|---|---|---|---|
| T45 | the import of a configuration publishes the state of the master switch | `a2c3c20` | the minor 3 of RV9 |
| T46 | the journal of the requests follows the setting of the user | `b7f2194` | the minor 4 of RV9 |
| T47 | the server path of the recognition is marked as reserved and the promise is pinned | `058d1d5` | the minor 5 of RV9 |

Plus the two minors that the orchestrator closed himself, in the acceptance suite and in the
coverage of the licences: `3302d4b`.

**The state of the tree after the merges (measured, not estimated):** `a2c3c20` — **634 tests, 0
failures, 0 errors, 0 skipped, 46 suites** (`--rerun-tasks`, the counters read from the XML reports).

**What the three fixes became:**

- **T45 (the import around the publisher).** The import of a configuration replaces the WHOLE set of
  the preferences, and it did it around the publisher: the state of the process kept its old value
  until the process was restarted, and the paths that follow that state (the upstream network stack
  and the download of the packages) could reach the network while the imported setting said
  `offline_only = true`. Now the step of the import is a separate function
  (`SettingsExporter.applyImportedPreferences`) that writes the datastore and publishes the state
  right away, reading the value from the imported preferences themselves. The test runs on a plain JVM
  with a fake datastore: after the import the network is refused, without a restart of the process.
  The rule of the single writer holds: `NetworkSwitch.setOfflineOnly` is called from ONE place of the
  tree, the publisher.
- **T46 (the dead mirror).** `ProviderRequestLog.writeContent` is gone: the tree holds no copy of the
  setting in the process. The argument of `record` decides what the journal keeps, and it comes from
  the snapshot of the request. The tests assert the BEHAVIOUR: the journal keeps the content when the
  setting is on and drops it when it is off.
- **T47 (the reserved path).** The path of the recognition on the server of the user is marked in the
  code with the annotation `ReservedAsrServerPath` and the name of the task it waits for. It is not
  deleted: the task of the feature will need it. The promise of the screen is pinned by a test on the
  PRODUCT path: with the mode "server" the product uses the model of the device, the counter of the
  transport of the server stays at zero, and the screen says that the server mode is not connected.

**The honest limit of T45:** the import path itself needs a Context, so the test drives the extracted
step with a fake datastore; the call of the step from the import of a zip is read in the code and not
reproduced on a device.

**A note on the quota:** the agent of T45 was killed by the ceiling of the Token Plan (2067) and the
runtime restarted it as a continuation in the same worktree: the work was not lost. The orchestrator
then finished the verification of the branch himself (the build, the mutation check and the restore).

**The inventory of the licences was recounted** after the wave: every file that the fork added carries
the SPDX header, and the numbers of `docs/licensing.md` match the tree.

## Wave 10 (the three minors of RV10)

| ID | Task | Merge | What it closed |
|---|---|---|---|
| T48 | the screen of the ASR draws the tip through one condition | `23e9e42` | the minor 1 of RV10 |
| T49 | the inventory of the licences names the real folder of the tests | `d5f95a0` | the minor 2 of RV10 |
| T50 | the acceptance suite asserts the SPDX header of the harness of the agents | `d099380` | the minor 3 of RV10 |

**The state of the tree after the merges (measured, not estimated):** `23e9e42` — **636 tests, 0
failures, 0 errors, 0 skipped, 46 suites** (`--rerun-tasks`, the counters read from the XML reports of
`build/test-results/testUnstableDebugUnitTest`, `BUILD SUCCESSFUL in 2m 23s`, 47 tasks executed).

**What the three fixes became:**

- **T48 (the screen of the ASR had its own copy of the condition).** The condition that tells whether
  the server of the user is connected lives in the view model
  (`AsrProviderViewModel.serverNotConnectedTipRes`). The screen drew the tip under a SECOND copy of
  it (`state.mode == AsrMode.SERVER && !state.serverRecognitionConnected`), so the condition of the
  test and the condition of the screen were two pieces of code that could drift apart unnoticed. The
  screen now draws what the state says: `val serverNotConnectedTipRes = state.serverNotConnectedTipRes`
  and `Tip(stringResource(serverNotConnectedTipRes))`. The behaviour is unchanged (the tip appears in
  exactly the same cases) and `SERVER_RECOGNITION_IS_CONNECTED` stays `false`: the server path stays
  reserved. The agent ran three mutations and each one broke exactly the tests that guard it: the
  private copy put back (the guard of the source fails), the raw condition put back (the same guard
  fails) and the product condition broken (`if (true)`) (the two behavioural tests fail).
- **T49 (the wording of the inventory).** `docs/licensing.md` said "the unit tests, 47 files under
  `src/test/java/org/futo/inputmethod/latin/`", but two of the 47 files live outside that folder
  (`constructor/AcceptanceSuiteTest.kt` and `licenses/NoticeComponentsTest.kt`). The folder in the
  wording is now the real one; the diff is one line.
- **T50 (the harness of the agents was only printed).** The acceptance suite reported the files of
  `tools/agent/**` without the SPDX header and did not fail on them. Now a file of the harness
  without the header makes the test fail and the message names it. The exception of the working notes
  (`WORKING_NOTES`) is untouched. The mutation check: the header was removed from
  `tools/agent/wt.ps1`, the suite failed and named the file, the file was restored and the suite is
  green again.

**The honest limits of this wave:** the screen of the ASR is not rendered on a device and the project
has no infrastructure for it, so the link between the screen and the state is covered by the
behavioural test of the extension and by a guard on the source of the screen; the guard is a
complement, not a proof. No APK was built in this wave: the run covers the compilation of Kotlin and
Java and the unit tests.

## Wave 11 (the recognition on the server of the user)

| ID | Task | Branch | State |
|---|---|---|---|
| T55 | the offline refusal of the upstream stack gets a test | `agent/T55` | **merged** - `4b8cbb3` + `68e4a30`. The upstream Java stack is proved on a plain JVM: with the offline mode on, the counter of the opened connections stays at ZERO |
| T51 | the request of the recognition | `agent/T51` | **merged** - `b9196ce` + `32a7551`, 23 unit tests, 4 mutations |
| T52 | the seam of the voice input | `agent/T52` | **merged** - `c5db293` + `301cea6`, 9 unit tests, 3 mutations |
| T53 | the product wiring | `agent/T53` | **merged** - `29ad490` + `d53e7c0`, 2 new files, 3 mutations |
| T54 | the state of the screen and the strings | `agent/T54` | **merged** - `1761003` + `22a2b16`, 2 new files, 3 mutations |
| T56 | the acceptance suite of the feature | `agent/T56` | **merged** - `ced6581` + `b9cc1b7`, 6 new items, 5 mutations |

**The state of the tree after the merges (measured, not estimated):** `b9cc1b7` — **695 tests, 0
failures, 0 errors, 0 skipped, 51 suites** (`--rerun-tasks`, the counters read from the XML reports
of `build/test-results/testUnstableDebugUnitTest`, `BUILD SUCCESSFUL in 2m 48s`, 47 tasks
executed). The APK of the same tree: **54 795 397 bytes**, `assembleUnstableDebug` green.

**What the wave built.** The voice input of the keyboard recognizes the speech on the device. Now
the user can hand the speech to a server of their own:

- the request is the one of a compatible transcription service: `POST {base}/v1/audio/transcriptions`,
  a `multipart/form-data` body with the audio (a WAV file, 16 kHz, mono, 16 bit signed), the model
  of the user and, when the user gave one, the language; the answer is a JSON object with the field
  `text`;
- the key of the user travels ONLY in the header `Authorization: Bearer <key>` — never in the body,
  never in the url, never in the text of a failure (the acceptance suite checks it);
- ONE HTTP stack: the binary body is a field of the existing `ProviderHttpRequest`
  (`bodyBytes`, mutually exclusive with `body`), the rules of the connection, the redirects and
  the offline guard stay in `network/HttpTransportRules.kt`;
- the deadline of the recognition is its own: the new frozen key `asr_server_timeout_ms` (20000),
  because the upload of the audio needs more time than the deadline of the provider of the words;
- in the mode "server" the local Whisper model is NOT required: the recognizer does not refuse to
  start when the device holds no model;
- when the server cannot be used, the speech is recognized on the device, if a local model exists;
  when there is no local model at all, the failure is reported to the listener — the voice input
  NEVER stays silent;
- the screen tells the truth: the state carries the real answer of the check of the engine
  (`AsrServerClient.probe`), the tip `asr_server_not_connected` appears only when the server did
  not answer, and the new string `asr_server_connected` says that the audio of the speech leaves
  the device;
- the path of the server is NOT reserved any more: the marker is removed from the registry, from
  the client and from the engine. The marker stays only on the parsing of the manifest of an ASR
  package, because the source of the catalog of the packages is not decided yet — that part waits
  for the decision of the owner.

**The honest limits of this wave:**

- The live check on the emulator reached the application and stopped at the assets of the
  submodules: the APK installs, the keyboard is registered as an input method and the settings
  activity starts, but the service of the keyboard dies with `FileNotFoundException:`
  `layouts/mapping.yaml` when the worktree of an agent has no checkout of the submodule
  `java/assets/layouts` (the upstream host answers at ~600 B/s). The stack trace proves the
  cause; it is not the code of the fork. The main checkout holds the submodule exactly at the
  pinned commit `fb4dad270790d980c32417b60359104bd0c32a1c`, therefore the APK that is built
  there is complete and the screens of the constructor open.
- The emulator of this machine dies with a QEMU access violation (0xC0000005) after a few minutes,
  with every configuration that was tried (headless and windowed, with and without a fresh data
  partition, 2 cores, 3 GB). The guest also shows a crash loop of the bluetooth service.
- No test performs a real network call: the transport of the provider is a fake everywhere. The
  compatibility of the multipart body with a real server is proven by the shape of the request, not
  by a live answer.
- The native path (JNI) is not checkable on a plain JVM, the upstream Java tests of
  `HttpUrlConnectionBuilder` live in another source set and do not run in `:testUnstableDebugUnitTest`
  (T55 closed the important part of it with a test of their own).

## Wave 12 (the review debt of wave 11 and the permission of the network)

The independent review of the wave 11 (RV11) returned ACCEPT WITH NOTES: no blocker, one major
finding and five minor findings. The wave 12 closes every one of them by a repair, never by a
rebuild. In parallel, the live check on the emulator found a defect that no review of the code
could see: the application of the fork never declared the permission of the network.

| ID | Task | Branch | State |
|---|---|---|---|
| T57 | the delivery of the voice input becomes a testable seam | `agent/T57` | **merged** - `0ca9653` |
| T58 | a refused request is not a failed request, the deadline of the server is 20000 | `agent/T58` | **merged** - `123dba5` |
| T59 | the check of the server is asked again, the deadline is written, the tip is a pure function | `agent/T59` | **merged** - `7ee9b42` |
| T60 | the application declares the permission of the network | `agent/T60` | **merged** - `6548fde` |

### The real numbers of the wave 12

The wave 12 was measured on its own merged tree (`6548fde`, the commit that closed T60), in a
separate worktree, with `--rerun-tasks` and the counters of the XML reports: **726 tests in 54
suites, 0 failures, 0 errors, 0 skipped**. The wave 13 added the configuration of the network
security and four tests; the numbers of the merged tree of the wave 13 are in the section below
(730 tests in 55 suites).

### The findings of the review and what closed them

| Finding of RV11 | Closed by |
|---|---|
| MAJOR: the promise "the voice input NEVER stays silent" had no test at all | T57 - the decision of the delivery became a pure function without Android, every path of the promise is pinned by a test on a plain JVM |
| MINOR: a refusal of the transport was reported as a failure of the server | T58 - a request that was NOT sent is now `Refused`, never `Failed` |
| MINOR: the deadline of the server was 1500 instead of the frozen 20000 | T58 - the default of the configuration is the frozen key `asr_server_timeout_ms` |
| MINOR: the check of the server was not asked again after a change of the configuration | T59 - the change asks the check again, the checks are merged, the answer of a configuration that was not checked never reaches the state |
| MINOR: the deadline was read but never written | T59 - the store writes it when it changed |
| MINOR: two tests read the source of a file | T57 and T59 - the tests read the compiled class and the pure function instead |

### The defect that the live check found

The APK of the fork did not declare `android.permission.INTERNET`:

    aapt2 dump permissions build/outputs/apk/unstable/debug/android-keyboard-unstable-debug.apk
    -> uses-permission: name='android.permission.POST_NOTIFICATIONS'
    -> ... (no android.permission.INTERNET)

The upstream keyboard deliberately ships without that permission (its CI fails the build when
it appears), because upstream has no network feature. The fork has three: the provider of the
suggestions, the recognition of the speech on the server of the user and the download of the
packages of the models. Every socket of the application failed with "Permission denied", so
every one of those features was dead in the build, and the screen of the ASR said "the server of
the user did not answer" even when the server answered 200 with the list of its models.

T60 declares the permission in the manifest of the application and pins the declaration with a
test; the proof that the permission reached the product is the dump of the built APK.

## Wave 13 (the plain http of the local server of the user)

The live check on the emulator found a second defect that no review of the code could see: the
platform of Android forbids the plain http for every application that targets API 28 or
higher, and the fork declared no configuration of the network security. The rule of the
endpoint of the fork allows a plain http towards a local server, therefore the promise of the
fork and the platform contradicted each other, and every network feature of the fork that
points at a local server was dead in the build.

The proof of the defect is a live run on the emulator, not a reading of the code:

- the server of the user ran INSIDE the device on the port 8102 and answered `200` with the
  list of its models to a request of the shell (`toybox nc 127.0.0.1 8102`);
- the application of the fork, with the permission of the network already declared (T60), made
  the very same request and the server counted ZERO connections: the request died BEFORE the
  socket was opened;
- the engine logged `asr: the server of the user is unreachable` a moment after the screen
  opened, and the screen showed "the recognition on your own server is not connected yet";
- the log of the system held no denial of SELinux and no rule of the network: the only policy
  that separates the application from the shell is the configuration of the network security of
  the application, and the fork declared none.

The implicit exception of the platform for `localhost` only exists from API 37 (Android 17);
the fork targets API 35, therefore the exception has to be declared.

| ID | Task | Branch | State |
|---|---|---|---|
| T61 | the plain http is declared for the loopback alone | `agent/T61` | **merged** - `afde0f4` |

The contract of the wave is frozen in `docs/parallel/contracts.md` (the section "The wave 13:
the plain http of the local server of the user", the commit `d7541c2`).

T61 adds the configuration of the network security of the application: the base configuration
forbids the plain http, and exactly one domain configuration allows it for the hosts of the
rule of the endpoint (`localhost`, `127.0.0.1` and the two forms of the IPv6 loopback). The
rule of the endpoint of the engine does not change: the plain http towards a host that is not
local is still refused before the socket is opened, and the master switch of the network still
refuses every request.
### The proof of the fix on the device

The merged tree of the wave 13 was built, installed and measured on the emulator (API 35):

- the APK of the merged tree (`build/outputs/apk/unstable/debug/android-keyboard-unstable-debug.apk`,
  54 810 654 bytes) declares the permission of the network, carries
  `res/xml/network_security_config.xml` and the attribute `android:networkSecurityConfig` in
  its packaged manifest;
- the application started: the platform parsed the configuration of the network security (a
  configuration that the platform refuses kills the application in a debug build, and the
  crash buffer of the device is empty);
- the server of the user, inside the device on the port 8102, counted the connection of the
  application; before the fix it counted zero;
- the screen of the ASR showed the string that the waves 12 and 13 were about:
  "The audio of the speech leaves the device: the speech is recognized on your own server.";
- the log of the engine holds no `asr:` line of a failure.

The real numbers of the tests of the merged tree (`afde0f4`): **730 tests in 55 suites, 0
failures, 0 errors, 0 skipped** (`--rerun-tasks`, the counters of the XML reports).
### The negative proof on the device: the door did not open wider

The same live run measured the other side of the promise: a plain http towards a host that is
NOT local must still be refused, and the key of the user must never travel in clear text to a
host that the user did not choose. The endpoint of the screen was changed from
`http://127.0.0.1:8102` (the loopback of the device) to `http://10.0.2.15:8102` (the address
of the device in the network of the emulator), and the server of the user counted every
connection with the time of it:

- with the endpoint `http://10.0.2.15:8102`: the tip of the screen said "the recognition on your
  own server is not connected yet", the server counted **ZERO** connections (the file of the
  counters did not even exist), and the engine logged `asr: the endpoint of the server is
  refused, no request is sent`;
- with the endpoint `http://127.0.0.1:8102`: the tip said "the audio of the speech leaves the
  device: the speech is recognized on your own server", and the server counted the
  connections of the application.

The configuration of the network security therefore opens the plain http for the loopback alone,
and the rule of the endpoint of the engine still refuses every other host BEFORE the socket is
opened.

## Wave 14 (the findings of the review RV12)

The independent review of the waves 12 and 13 (RV12) returned ACCEPT WITH NOTES: no blocker, one
major finding and three minor findings. Every one of them is closed by a repair, never by a
rewrite. The contract of the wave is frozen in `docs/parallel/contracts.md` (the section "The
wave 14: the findings of the review RV12", the commit `88f0884`).

| ID | Task | Branch | State |
|---|---|---|---|
| T62 | the guard of the pipeline of the fork requires the permission of the network | `agent/T62` | **merged** - `ba9d97e` |
| T63 | an assertion that survives a mutation goes | `agent/T63` | **merged** - `6b4da60` |
| T64 | the NOTICE names every module of the fork | `agent/T64` | **merged** - `e1ca9f5` |

### The findings of the review and what closed them

| Finding of RV12 | Closed by |
|---|---|
| MAJOR: the guard of the upstream pipeline kills the release job of the fork on EVERY build, because the upstream keyboard has no network feature and fails the build when the permission of the network appears | T62 - the check of the fork is inverted: the fork REQUIRES the permission, so the guard now demands it in the release manifests of the fork and still fails the build when it is missing. The proof is a build of the release manifests: green with the permission, red without it, green again after the rollback |
| MINOR: the numbers of the wave 12 were derived, not measured | measured on the merged tree of the wave 12 (`6548fde`): **726 tests in 54 suites, 0 failures, 0 errors, 0 skipped** |
| MINOR: the NOTICE does not name every module of the fork, and the paragraph of `docs/licensing.md` describes it as it was | T64 - the NOTICE names every module, the paragraph was rewritten, and the inventory was recounted: 135 files of the fork, 0 without the SPDX header |
| MINOR: the assertion that the samples of the recorder are sliced only once survives a mutation, because the compiler inlines the overload of `FloatArray` and a counter of the tokens of the class cannot see the second slicing | T63 - the assertion counts the REAL call sites in the bytecode of the recognizer instead of the tokens of the class, and the promise of the wave 12 (the very same array of the samples) is proven by the identity of the array |

### The proof of T63: the mutation is the product itself

The recognizer slices the samples twice
(`floatSamples.array().sliceArray(0 until floatSamples.position()).sliceArray(...)`) and the
test falls with `the samples of the recorder must be sliced exactly once: no second slice of
the floats expected:<1> but was:<2>`. The numbers of the suite on the tree of the task: 730
tests in 55 suites, 0 failures before and after the change, 1 failure with the mutation. The
counter of the call sites was checked against `javap -c -p` over the 23 class files of the
recognizer: the numbers agree in every class.

## Wave 15 (the group of the constructor on the home screen of the settings)

The guide of the user lists what the user cannot do yet. One of those lines was not true: it
said that the rewriting of a text has no screen and that nothing in the settings opens it. The
live check on the device showed SIX screens in the group "Constructor", and the screen "Text
transformation" opened and rendered (the kinds of the operation, the target language and the
instruction of the user). The guide was repaired in the same wave (`b5b41a3`).

The other line was true: the group "Constructor" was NOT a row of the home screen of the
settings, so the user could only find the six screens through the search. The wave 15 closes
that gap.

The contract of the wave is frozen in `docs/parallel/contracts.md` (the section "The wave 15:
the group of the constructor on the home screen of the settings", the commit `7d14b1e`).

| ID | Task | Branch | State |
|---|---|---|---|
| T65 | the group of the constructor is a row of the home screen | `agent/T65` | **merged** - `b8c21ce` |

The home screen gains ONE row: the group itself, with the title of the group
(`constructor_menu_title`), an icon of the resources of the fork and the route that the group
already owns (`ConstructorRoutes.MENU`). No new screen was introduced and no route was
renamed: the screen of the group was already registered in the navigation of the settings.

The proof is a test that reads the list of the home screen (`HomeScreenLite.settings`), finds
the row of the group and compares the route that the row opens with the route of the group.
Both mutations fall: the row removed from the home screen -> `expected:<1> but was:<0>`; the
route of the row changed to another route -> `expected:<[constructor]> but was:<[languages]>`.

### The upstream fragility that the test had to work around

The upstream keyboard reads `Build.MANUFACTURER` in a property of the file `LatinIME.kt`, and
the platform of the unit tests leaves that field NULL: on a plain JVM the list of the home
screen cannot be initialized at all, and the test falls with `NullPointerException:
MANUFACTURER must not be null` before it reaches its first assertion. The test gives the
platform a manufacturer before it touches the home screen (through `sun.misc.Unsafe`, because
the field is `static final`). The product is NOT changed: on a device the manufacturer is
never null, and the fork keeps the tracked sources of the upstream untouched. The upstream
line is the candidate for a future task: it should read `Build.MANUFACTURER.orEmpty()`.

The real numbers of the tests of the merged tree (`b8c21ce`, after the merges of T63 and T65):
**731 tests in 56 suites, 0 failures, 0 errors, 0 skipped** (`--rerun-tasks`, the counters of
the XML reports).

### The proof of the wave 15 on the device

The APK of the merged tree (`build/outputs/apk/unstable/debug/android-keyboard-unstable-debug.apk`,
54 810 654 bytes) was installed on the emulator (API 35) and measured:

- the home screen of the settings shows the row "Constructor" between "Voice Input" and
  "Actions"; the screen is scrollable, therefore the row is below the first screen of the
  list (the screenshot `tmp-dl/live-out/proof-constructor-row.png` shows it);
- the screen of the ASR shows the string of the waves 12 and 13, "The audio of the speech
  leaves the device: the speech is recognized on your own server."; the server of the user
  inside the device counted the connections of the application (the file of the counters holds
  two hits), the log of the engine holds no `asr:` line of a failure, and the crash buffer of
  the device is empty;
- the APK declares the permission of the network (`aapt2 dump permissions`).

## Wave 16 (the manufacturer of the device is read safely)

The upstream keyboard reads `Build.MANUFACTURER` in the property `UseTransparentNavbar` of the
file `java/src/org/futo/inputmethod/latin/LatinIME.kt`. The platform of the unit tests leaves
that field NULL, therefore the class of that file cannot be initialized on a plain JVM, and
every test that reaches it dies with `NullPointerException: MANUFACTURER must not be null`
before its first assertion. The test of the row of the home screen (the wave 15) had to work
around that with `sun.misc.Unsafe` and a stub of the platform.

The contract of the wave is frozen in `docs/parallel/contracts.md` (the section "The wave 16:
the manufacturer of the device is read safely", the commit `4209589`, corrected by `060c95b`).

| ID | Task | Branch | State |
|---|---|---|---|
| T66 | the manufacturer of the device is read safely | `agent/T66` | **merged** - `ff1a8db` |

The line of the upstream reads the field safely now: `Build.MANUFACTURER.orEmpty()`. The
compiler turns `orEmpty()` of a platform value into a BRANCH on the null, therefore the class
initializes on a plain JVM, and the behaviour on a device does not change.

The workaround goes with it: the test of the row of the home screen reads the list of the home
screen directly, without `sun.misc.Unsafe` and without writing a `static final` field of the
platform (-39/+5 lines in the test).

### The proof of the wave is the bytecode, and the mutation is the product

The proof of the promise is the BYTECODE of the compiled class (`javap -c -p`): the read of
the field is followed by a branch on the null (`ifnonnull`), and not by a check that throws.

The mutation of the orchestrator: the line was put back to the form of the upstream
(`!Build.MANUFACTURER.lowercase()...`), the tree was rebuilt and the full suite FAILED: 731
tests, 1 failure, `theHomeScreenHoldsOneRowOfTheConstructorAndItOpensTheRouteOfTheGroup ::
java.lang.ExceptionInInitializerError`. The line was restored and the suite was green again.

A build that runs CONCURRENTLY with another build in the same tree leaves a stale class in the
output directory, therefore the numbers of the orchestrator are reliable only when no other
build runs in that tree. The measurement of this wave was made with the tree free.

The real numbers of the tests of the merged tree (`060c95b`): **731 tests in 56 suites,
0 failures, 0 errors, 0 skipped** (`--rerun-tasks`, the counters of the XML reports).
## Wave 17 (the findings of the review RV13)

The independent review RV13 (the verdict: ACCEPT WITH NOTES, 0 BLOCKER, 3 MAJOR, 7 MINOR) went
over the waves 14 and 15. The wave 17 closes every finding with a FIX, not with a rebuild.

The contract of the wave is frozen in `docs/parallel/contracts.md` (the section "The wave 17: the
findings of the review RV13", the commit `edfb623`).

| ID | Task | Branch | State |
|---|---|---|---|
| T67 | the NOTICE names only the files of the fork, the inventory is measured | `agent/T67` | **merged** - `890c173` |
| T68 | the assertion about the samples measures what it claims | `agent/T68` | **merged** - `b81acd3` |
| T69 | the guard is not weaker than the test, the style and the icon of the row are covered | `agent/T69` | **merged** - 0c21e45 |

### MAJOR-2 and MAJOR-3: the NOTICE names only the files of the fork

Three globs of the NOTICE covered fourteen files of the UPSTREAM that carry no SPDX header:
`network/**` (four files), `modelmanager/**` (six files) and the types of the voice input (four
files). They are replaced by the explicit paths of the files of the fork, and the new resource of
the icon of the row is named as well.

The proof is a test with TWO directions: every file of the fork that carries the header is covered
by a path of the NOTICE, and every file that a path of the NOTICE covers exists in the tree and
carries the header. The three mutations of the review fall: the glob `pages/tts/**` changed into
`pages/ttsXX/**`, a path of the NOTICE removed, and the glob of the network restored - each of them
fails the test.

### MAJOR-1: the assertion about the samples measures what it claims

The counter of the copies counted the calls of six methods, therefore a manual copy of the samples
(`FloatArray(size) { i -> src[i] }`) passed it. The counter now counts the instruction `newarray` of
the type float as well: any copy that the recognizer writes itself allocates a float array, and the
counter sees it. The mutation of the review (the manual copy added to `AudioRecognizer.runModel()`)
now fails the test: `expected:<0> but was:<1>`, and the bytecode of the class holds the new
instruction `248: newarray float`.

The dead code of the helper is gone with it: the reader of the classes of the module reads the
PACKAGE directory, and both branches (the directory of the build and the JAR) are proven by tests.

### MINOR-2, MINOR-3 and MINOR-4: the row of the group

The row of the group "Constructor" carries the icon of the RESOURCES OF THE FORK
(`java/res/drawable/ic_constructor.xml`, the commit `fd2a91e`) and not the icon of the upstream
(`R.drawable.cpu`). The test of the row proves the style of the row (`NavigationItemStyle.HomePrimary`)
and the icon of it, by reading the closures of the item the way the route is read.

The guard of the pipeline is not weaker than the test any more: it reads the BASE manifest of the
application (`java/AndroidManifest.xml`) and it stands in EVERY job that ships a release
(`buildStable`, `buildUnstable`, `buildUnstableBranch`).

### MINOR-1 and MINOR-6: the inventory and the state of the submodules

The inventory of the tree is measured, not derived: the list of `docs/licensing.md` names every file
of the fork, and the number of the document is the number of the names. The state of the submodules
is described as it is (`git status --short` prints ` ? libs`, the marker `-` belongs to five of the
six submodules, `voiceinput-shared/src/main/ml` is initialized) - the commit `916fa47` of the
orchestrator.

The orchestrator counted the files of the fork independently, as a cross-check of the number of the
inventory: **137 files carry the header** and every file that the inventory names does carry it.

**The real numbers of the tests of the merged tree: 748 tests in 57 suites, 0 failures, 0 errors, 0 skipped** (`--rerun-tasks`, the counters of the
XML reports of the tree `0c21e45`, measured by the orchestrator).

## Wave 18 (the journal of the requests keeps only the beginning of the content)

The guide of the user says in the list "What the user cannot do yet": the option "write the content"
keeps the whole request, cut to 4000 characters, and there is no switch that would keep only the
beginning of the text. The wave 18 closes that point.

The contract of the wave is frozen in `docs/parallel/contracts.md` (the section "The wave 18: the
journal of the requests keeps only the beginning of the content", the commit `e397280`). The frozen key
`ai_provider_log_content_prefix_only` (boolean, default false) is in `ProviderSettings.kt`
(`adde4b0`).

| ID | Task | Branch | State |
|---|---|---|---|
| T70 | the journal of the requests keeps only the beginning of the content | `agent/T70` | **merged** - `1fad3b6` |

The journal keeps only the first `ProviderRequestLog.CONTENT_PREFIX_CHARS` (200) characters of the
content of the request and of the answer when the option is on, and the whole content (cut to
`MAX_CONTENT_CHARS`, 4000) when it is off. The options decide in exactly ONE place: the arguments of
`ProviderRequestLog.record`. The journal holds no copy of them.

The redaction of the secret happens in the engine BEFORE the content reaches the journal, therefore
the cut of the beginning can never keep a secret. The entry says which of the two contents was cut,
and the screen shows the mark: a cut text is never shown as a whole text.

Two mutations fall: the cut of the prefix turned off (`expected:<200> but was:<300>`) and the
redaction turned off ("the key must not reach the journal").

### The inventory lives with the tree

The wave 18 added a file of the fork, therefore the inventory of the tree went one behind: the test
of the NOTICE failed with `expected:<138> but was:<137>` and named the file that the inventory did
not name. The orchestrator closed the gap in the commit `b4ff440`: the file is named and the number
is 138. The rule for the waves that follow: a wave that adds a file of the fork names it in the
inventory and updates the number.

## Wave 19 (the texts of the new screens are resources of the application)

The titles of the screens of the constructor were resources of the application, but the texts of the
screens themselves were literals in the Kotlin files ("Provider requests", "Entries", ...). A literal
cannot be translated: the user of another language read English inside the new screens.

The contract of the wave is frozen in `docs/parallel/contracts.md` (the section "The wave 19: the
texts of the new screens are resources of the application", the commit `93e2615`).

| ID | Task | Branch | State |
|---|---|---|---|
| T71 | the texts of the new screens are resources of the application | `agent/T71` | **merged** - `56f5976` |

Every user-visible text of a screen of the fork is a resource of the application
(`java/res/values/strings.xml`), and the compiled class of a screen holds the ID of a resource and
not the text itself.

**The proof is the compiled class.** The test holds the list of the user-visible texts of the new
screens and proves that none of them is in the compiled class of the screen that shows it. The
mutation decides: a literal put back into `ProviderLogScreen.kt` makes the test fail - "the text
\"Provider requests\" is still a literal of ProviderLogScreen.kt: it is the constant \"Provider
requests\" of org/futo/inputmethod/latin/uix/settings/pages/provider/ProviderLogScreenKt$ProviderLogScreen$3.class".
The line was restored and the suite was green again.

The real numbers of the tests of the branch: **747 tests in 58 suites, 0 failures, 0 errors, 0
skipped** (the counters of the XML reports).

What stayed outside of the wave: the texts that a screen SHOWS but that come from other classes (the
warnings of `ProviderViewModel`, the error messages of `CatalogViewModel` and of the downloader, the
value `entry.reason` of `ProviderRequestLog`) are still English, because their files were not in the
zone of T71. They are the debt of a next wave.

## Wave 20 (the catalog of the model packages is built into the application, a package has a purpose, the threshold of the autocorrection is migrated once)

This wave implements the decision of the owner, taken on the architectural conclusion of the senior
model: the choice A (в) (a built-in index in the assets of the application, a local library of the
models, ONE index for the language model and for the speech recognition) and the choice B (а) (a
one-time idempotent migration of `lm_autocorrect_threshold` into `policy_autocorrect_threshold`
through the DataStore, with the same transform in the import of the settings).

The contract of the wave is frozen in `docs/parallel/contracts.md` (the section "The wave 20: the
catalog of the model packages is built into the application, a package has a purpose, the threshold
of the autocorrection is migrated once", the commit `8b3cccd`); the key of the former threshold is
declared in `ProviderSettings.kt` (the commit `2ef1d5e`).

| ID | Task | Branch | State |
|---|---|---|---|
| T72 | the built-in index is checked strictly, the version of the application is compared with the manifest | `agent/T72` | 17469dc |
| T73 | a package has a purpose: a voice package cannot become a model of the suggestions | `agent/T73` | 4c9cfbb |
| T74 | the threshold of the autocorrection is migrated once, in the store and in the import | `agent/T74` | fe67ab4 |

The order of the wave: T73 goes after T72, because the purpose of a package and the comparison of the
version live in the files of T72 and must not be written twice.

### The purpose of a package, and the version of the application

**The purpose of a package is computed from its features, never from its name.** `ModelPackagePurpose`
(the file `engine/ModelPackagePurpose.kt`) holds the four states: `KEYBOARD_LM` (the feature `base_v1`),
`ASR` (the feature `asr_v1`, taken from the constant `AsrModelPackage.FEATURE`), `UNDEFINED` (neither of
them) and `CONTRADICTORY` (both of them). `purposeOfFeatures(features)` works on the raw list of the
features, because the checker of the index has to name the purpose of an element BEFORE the element is
parsed into a manifest; `ModelPackageManifest.purpose()` delegates to it.

**The version of the application is compared with the version of the manifest in ONE function.**
`ModelPackageValidator.isCompatibleWithAppVersion(manifest, appVersionCode)` is compatible if and only
if `manifest.minAppVersion <= appVersionCode`. The version code of the application is
`BuildConfig.VERSION_CODE` and it comes as an argument: the version is never read out of the manifest of
the package. There is no second copy of the comparison in the tree.
**The refusal stands at three levels, and the name decides nothing.** The interface does not offer
the assignment of a language to a package whose purpose is not `KEYBOARD_LM`; the logic of the
activation refuses it; the resolver never returns such a package, EVEN WHEN the stored setting
names it (the language of such a setting still works with the built-in model). The speech side
offers only the packages whose purpose is `ASR`. Two packages of different purposes may carry the
same name: the comparison of the packages never relies on the name alone.

The version of the application is compared at the boundary of the use as well: the activation and
the resolver refuse a package whose `min_app_version` is above the version code of the application,
and the refusal reaches the screen of the speech too. The comparison is the ONE function of the
validator, there is no second copy of it.

The honest limits of the task: the interface level is proved through the pure function that decides
the languages of the activation (there is no Robolectric in the tree, the screen cannot be drawn by a
unit test), and the stored setting of the language keeps the frozen format `<language>:<modelName>`,
which does not carry the purpose: two packages of the same name cannot be told apart by that
setting, the screen tells them apart.



### The built-in index is checked strictly

**The built-in index is checked strictly.** `BuiltInCatalogIndex` (the file
`engine/BuiltInCatalogIndex.kt`) checks the file `java/assets/model-catalog.json`: `check(json)` returns
the list of the errors (an empty list means a valid index) and `manifests(json)` returns the manifests or
refuses the index as a whole. Every error names its element: the index of the element and, when it is
known, its name.

The rules: every element is a valid manifest (the rule of `ModelPackageValidator`); the pair
`name@version` is unique in the index; the source of an element is an HTTPS address; the version of an
element is fixed and NOT a floating reference (`latest`); the size is positive; the sha256 is 64
hexadecimal characters; the author and the license of the artifact are named; the purpose of the
element is defined and not contradictory.

No element is ever dropped silently: either the whole index is accepted, or it is refused with the
errors of every element that failed. The proof of the absence of a silent loss is the number of the
elements of the file: it is the number of the elements that the checker accepted.

The index of the product is the EMPTY one: `{"packages": []}`. Until the models are chosen and
verified, that is the honest state of the mechanism: there is no fictitious URL, no invented license,
no demonstration sha256 and no unverified manifest in it.


### The threshold of the autocorrection is migrated once

**The threshold of the autocorrection is migrated once.** `AutocorrectThresholdMigration` (the file
`engine/AutocorrectThresholdMigration.kt`) is a `DataMigration<Preferences>` that the existing
`PreferenceDataStoreFactory` of `uix/Settings.kt` receives (`migrations = listOf(...)`), and ONE
transform function does the work for the permanent store AND for the import of the settings
(`SettingsExporter.applyImportedPreferences`).

The presence of a key is checked on the raw snapshot of `Preferences` (`contains`, the operator `in`),
never by a comparison with the default and never with the cached `getSetting()` that substitutes the
default. The rule of the wave: the new key wins when it is present (including an explicitly written
`4.0f`); otherwise the old value is transferred when it is a finite number in the range `0.0f..25.0f`
(including an explicitly written `4.0f`); otherwise the default `4.0f` stays in force; a value that is
`NaN`, infinite or outside the range is NOT transferred. The old key is removed in the SAME transform
that transfers the value, and no flag of the completion of the migration exists: the repeated
execution gives the same result, and the deliberate reset of the new key does not bring the old value
back.

The import keeps the semantics of the full replacement of the settings: the priority of the keys is
decided inside the imported set, and the publication of `offline_only` after the import stays in
force. The temporary `DefaultDataStore` of the direct boot is not migrated.

Three mutations fall: the priority of the new key removed (`theNewKeyWinsOverTheOldKey`: expected
4.0, got 6.5), the old key not removed (`theMigrationIsOneTime`), the import without the transform
(`theImportOfAnOldBackupTransfersTheThresholdWithoutARestart`).

The honest limits of the task: the migration is proved on the snapshots in memory (through `migrate`
and `shouldMigrate`), the direct boot is proved by the code of the path and not by a live device, and
the import is proved at the level of `applyImportedPreferences` and not with a real backup archive.


**The real numbers of the tests of the fully merged tree: 825 tests in 66 suites, 0 failures, 0 errors, 0 skipped**
## Wave 21 (the catalog shows the models of the two purposes, the library shows what is on the device, the models of the catalog are verified one by one)

The contract of the wave is frozen in `docs/parallel/contracts.md` (the section "The wave 21: the
catalog shows the models of the two purposes, the library shows what is on the device, the models
of the catalog are verified one by one").

| ID | Task | Branch | State |
|---|---|---|---|
| T75 | the manager of the models: what is on the device, the catalog, the own sources | `agent/T75` | **merged** - `c458b3d`, merged as `7788843` |
| T78 | the guide of the user describes the build that exists | `agent/T78` | **merged** - `b68190f` |
| T79 | the acceptance suite gains the points of the waves 20 and 21 | `agent/T79` | **merged** - `3de84dc`, merged as `53d48bd` |
| T80 | the models of the catalog are checked on the device | `agent/T80` | **merged** - `3e7965f`, merged as `7d28276` |
| T81 | the version of the build is a real one | `agent/T81` | **merged** - `78c2780`, merged as `44eb4d6` |

### The manager of the models has three views

The manager of the models answers THREE questions and shows them in three views:

- ON THE DEVICE: the models that the device holds right now (the built-in models of the base
  keyboard, the installed packages, the imported files, the voice models). Every model shows its
  state: used / installed / not used.
- CATALOG: the models that the user can install (the entries of the built-in index and the entries
  of the own source).
- OWN SOURCES: the URL of a manifest and the import of a file.

The two lists are never one list: the catalog does not offer the installation of a model that is
already installed, and the library does not show a model of the catalog that is not on the device.
The models of the two purposes are separated in BOTH views, and the purpose of the package (the wave
20) decides in which list a model may appear. The built-in models of the base keyboard and the
built-in voice model of the upstream belong to the LOCAL LIBRARY next to the packages of the
constructor.

The privacy of the manager is proved by a counter: the opening of the manager, the listing of the
catalog, the listing of the library, the reading of the information of a model and the change of
the view make NO network request (the count of the calls of the transport stays at zero). There is
NO automatic check of the updates and NO automatic download; the download happens only after an
explicit action of the user, and the screen shows the domain of the source, the size and the
license before it.

The empty catalog speaks the truth: the message says that there is no verified model yet and that
the models of the device and the own source are available. It does not say that the catalog is
broken.

The texts of the screen are resources of the application: the literals that the task T73 left in
`CatalogViewModel.kt` are moved into `java/res/values/strings.xml` (`catalog_*`).

The proof: 11 new tests in `src/test/java/org/futo/inputmethod/constructor/CatalogViewsTest.kt`, and
four mutations that fall: the catalog and the library merged into one list; the purpose ignored in
the library; an automatic check of the updates added (the count of the calls of the transport became
1); the message of the empty catalog replaced by a generic text.

The honest limits of the task (the report of the agent): the screen was NOT run on a device;
`state.errorMessage` stays a String (the identity of the refusal) because two tests of the wave 20
read the English phrases of it; `state.packages` stays as a compatibility property for the same
reason, and the screen never draws it; the state USED is computed for the models of the
suggestions only.

### The guide of the user describes the build that exists

The guide of the user is brought in line with the tree: every point that describes a possibility of
the product is verified in the code (the report of the task holds the table: the point of the guide,
the file of the code and the line), and the list "What the user cannot do yet" holds only the
points that are really impossible and is renumbered. The guide does not promise a model that the
catalog does not hold and does not promise an automatic update of the models.


### The models of the catalog: the index is empty and it says so

The task T80 checked the candidates of the catalog of the models. The outcome is honest: the index of
the product stays EMPTY (`{"packages": []}`), because NO candidate passed the check on a device.

| Candidate | Purpose | License | State |
|---|---|---|---|
| `ggml-tiny.en` | the speech recognition | MIT | admitted by the license, NOT verified on a device |
| `ggml-tiny` | the speech recognition | MIT | admitted by the license, NOT verified on a device |
| `daen-xbu-q6_k` | the model of the suggestions | CC-BY-SA-4.0 | admitted by the license, NOT verified on a device |
| `nl-Q6_K` | the model of the suggestions | CC-BY-NC-4.0 | NOT added now (the decision of the owner of 22.12.2026): the license itself allows this distribution |

The reason of the empty index is NOT the license of the three candidates: it is the absence of the
device. The check on a device (the model performs its function, and its removal does not break the
keyboard) needs a running device with a sound source; the emulator of the wave 21 did not survive long
enough for it, and the phone of the owner was busy with another check.

The proof: 10 new tests in `src/test/java/org/futo/inputmethod/constructor/ModelCatalogDeviceVerifiedIndexTest.kt`:
the index of the product passes the strict check of the checker; the index holds no element because no
candidate passed the check on a device; the number of the elements of the file is the number of the
accepted elements (nothing is dropped silently); the index declares no model that was not verified on
a device and no model whose license is not known or forbids this distribution of the fork (free of
charge, non-commercial). The two mutations fall: the loss of ONE
element of a COPY of the index is reported; a manifest whose sha256 is NOT the sha256 of the file it
names is refused at the installation (`CHECKSUM_MISMATCH`).

The honest limits of the task: the flag `deviceCheckDone` of the list of the candidates belongs to the
task, not to the product; it must be flipped by the task that verifies a candidate on a device,
otherwise the test falls on purpose.

### The version of the build is a real one

The code of the version is the number of the commits of the branch that is BUILT
(`git rev-list --first-parent --count HEAD`), not the number of the commits of `master`: the branch
`master` of the fork holds exactly ONE commit, therefore the code of the version was 1 and the
product could never be updated (the comparison `min_app_version` of the wave 20 could never
pass). The name of the version names the commit and the branch that are built. The environment
variables of the CI (`VERSION_CODE`, `VERSION_NAME`) keep their priority.

The proof: 6 new tests in `BuildVersionTest.kt`, and the mutation (the count of the commits of
`master` put back) falls.

**The repair of the orchestrator.** The name of the branch holds a slash (`constructor/main`), and
the name of the version goes into the name of the variant of the build: the slash would turn the
name into a directory. The repair `3339980` replaces the slash with a dash and adds the test
`theVersionNameOfTheBuildHoldsNoSlash`; the mutation (the slash put back) falls with «the name of
the version of the build holds a slash: constructor/main-44eb4d6-unstable».

The honest limits of the task (the report of the agent): the CI was NOT measured (the environment
variables have the priority there); the release build was NOT assembled; the scenario of the update
of a package was NOT reproduced on a device; the fallback path (git does not answer, the code is 1)
was read and not measured; `Project.exec` is removed in Gradle 9.


**The repair of the orchestrator: the version of the build names ONE commit.** The first version of the
test compared the version of the build with the history of the HEAD of the moment of the test. The HEAD
of the tree moves while the build and the tests run (a commit of the orchestrator lands in the middle
of the run), and the test then failed for a reason that has nothing to do with the product
(`expected:<210> but was:<209>`). The build resolves the commit that is BUILT ONCE (the SHA of `HEAD`
at the moment of the configuration), and the code of the version, the name of the version and the new
field `BuildConfig.BUILD_COMMIT_SHA` all speak about that one commit. The test measures the version
against the history of THAT commit and proves that the commit is in the history of the tree that is
checked out (`git merge-base --is-ancestor`).

The proof: the test `theBuildNamesTheCommitThatItBuilt` is new, and the mutation (the count of the
commits of `master` put back) falls: «the version code of the build is not the number of the commits of
the branch that is built expected:<210> but was:<1>». The repair is the commit `ede101c`.


### The live check on the device of the owner

The APK of the wave 21 was checked on a REAL device (the phone of the owner, Android 14, arm64),
and not only on an emulator. The build that was checked is the one of the merged tree: the version
of the build that the screen of the settings shows is `vconstructor-main-9c15ff7-unstable`, and the
file of the APK is 51 898 394 bytes.

Three things were proven on the device; the dumps and the screenshots of them are in
`tmp-dl/live-out/`:

- the screen of the choice of the model of the speech opens: "Voice input model | Where the speech
  is recognized | On the device | On your server | The model on the device | The built in model |
  No model package is installed: the built in model is used. | The server | Endpoint (URL) |
  API key | Model" (`w26-asr.xml`);
- the server of the user answers and the screen tells the truth about it: the radio of "On your
  server" is set, the fields hold the address, the masked key and the model, and the screen shows
  "The audio of the speech leaves the device: the speech is recognized on your own server." The
  server of the check counted two requests `GET /v1/models` with the key of the user in the header
  and answered 200 (the screenshot `proof-w26-asr.png`);
- the row of the group "Constructor" is on the home screen of the settings, with the icon of the
  fork and not the icon of the upstream (`w26-home-1.xml`, the screenshot
  `proof-w26-constructor.png`).

The address of the server of the check is a loopback address of the device: the device reaches the
server of the check through the reverse of adb, therefore the plain http towards 127.0.0.1 is the
one that the rule of the endpoint allows.

The honest limits of the check: the speech was NOT recognized on the device (the check is about the
screen of the choice and the truth of its notice, and not about the sound); the phone of the owner
was left with ITS OWN keyboard as the active one (the reverse of adb is taken back); and the
emulator of the wave crashed again and again (QEMU dies with an access violation after three to
seven minutes), therefore the check was made on the phone and not on the emulator.

### The findings that the agents reported and that the orchestrator did not fix

- `xlm/LanguageModelFacilitator.kt` still DECLARES the legacy key `AutocorrectThresholdSetting`
  (`lm_autocorrect_threshold`). It is read NOWHERE (the wave 20 reads it only inside the migration
  and inside the transform of the import), but it is a trap: a new code that takes it would break
  the contract, and no test would catch it.
- No test of the fork reads `docs/user-guide.md`: the guide is unprotected, and that is exactly how
  it drifted. A test that pins the claims of the guide to the code would prevent a repeat.
- The text of the empty catalog says "no verified model yet for this language", while the built-in
  index is empty as a whole and is not filtered by language. The text is the one of the frozen
  contract, therefore it stays; the mismatch is written down here.

**The real numbers of the tests of the fully merged tree: 857 tests in 69 suites, 0 failures, 0 errors, 0 skipped** (`--rerun-tasks`, the counters of the XML reports of `9c15ff7`).

## The wave 22: the catalog of the models is verified on the device, the guide of the user is in step with the tree

- The merges of the wave: T82 (`d6e8cc6`, the message of the empty catalog speaks about the
  catalog), T83 (`dfb43f7`, the legacy key of the threshold is fenced), T84 (`ea0cd9d`, the guide
  of the user speaks about the catalog and a test keeps it in step with the tree).
- The inventory of the files of the fork: **155 files** (`db7f966`).
- **The real numbers of the tests of the merged tree: 866 tests in 71 suites, 0 failures, 0 errors,
  0 skipped** (the counters of the XML reports of `db7f966`). The APK of that tree is
  **51 898 430 bytes**.
- The device check of the model (the checks 9 and 10 of the wave 21): **NOT done**. The phone of the
  owner was locked with a PIN, and the emulator did not answer a command in 200 seconds. The
  built-in index therefore still holds no element, and the flag of the device check is still false.
  The details are in `tmp-dl/report-T80-device.md`.
- The review RV14: the verdict is REJECT, 3 MAJOR and 3 MINOR findings. The state of every finding
  after the repairs of this wave is in `tmp-dl/report-RV14.md` (the addendum of the wave 22).

## The wave 23: the model of the catalog passed the checks on the device and goes into the built-in index

- The device check of the model of the wave 21 is DONE: the checks 9 and 10 were made on the phone of
  the owner (Xiaomi 21081111RG, Android 14, arm64) on the APK of the merged tree.
  - the check 9 ("the model performs its function on the device"): the package was activated for the
    language `en` (`lmModelsByLanguage = en:daen-xbu-q6_k`), the word was typed with the keys of the
    keyboard of the fork, the transformer answered (the strip of the suggestions held "really |
    hello | will"), and the file of the package was mapped into the memory of the process of the input
    method: /data/data/org.futo.inputmethod.latin.unstable/files/model-packages/daen-xbu-q6_k@1/daen-xbu-q6_k.gguf;
  - the check 10 ("the removal of the model does not break the keyboard"): the package was removed with
    the button of the screen, the setting kept naming the removed model, the keyboard kept typing and
    no crash happened; after the restart of the input method the engine fell back with the honest
    warning "Option for language en set to daen-xbu-q6_k, but could not find ...".
- The obstacle that had to be removed first: the fork ships no dictionary of a language (the
  placeholder java/res/raw/main.dict is 34 bytes), and without a dictionary the transformer of the
  keyboard never runs: DictionaryFacilitatorImpl.getPrimaryLocale() returns Locale.ROOT, so the model
  is looked up under an empty language. The dictionary of the language was therefore installed through
  the screen of the import of the fork itself (the file of the publisher of the dictionaries of AOSP,
  the same file that the notice of the keyboard of the fork points at), and it was removed from the
  device at the end of the check.
- The built-in index of the product is NOT empty any more: it holds the manifest of daen-xbu-q6_k with
  the data of the publisher (the HTTPS address pinned to a commit, the sha256 of the real file, the
  size, the license CC-BY-SA-4.0, the author, the languages, the features and the tokenizer). The flag
  of the device check in ModelCatalogDeviceVerifiedIndexTest.kt is true, and two mutations prove that
  the flag and the data of the element are guarded: the flag put back kills two tests, and a broken
  checksum kills the third.
- The models of the speech (ggml-tiny.en, ggml-tiny) were NOT checked on the device: their flag
  stays false and they are not in the index. The model nl-Q6_K is not in the index either: it is
  not added now (the decision of the owner of 22.12.2026). Its license does not exclude it by
  itself: the fork is distributed free of charge and for non-commercial purposes.
- **The real numbers of the tests of the merged tree: 867 tests in 71 suites, 0 failures, 0 errors,
  0 skipped** (the counters of the XML reports of a5284cc). The APK of that tree is
  **51 898 818 bytes**.
- The details of the check are in tmp-dl/report-T80-device.md.
- The review RV14 keeps its verdict (REJECT, 3 MAJOR and 3 MINOR findings); the state of every
  finding is in tmp-dl/report-RV14.md (the addendum of the wave 22).


## Wave 24 (the visible texts of the screens of the fork are resources, and the proof of it is a rule)

The independent review RV14 returned REJECT with three MAJOR and three MINOR findings. This wave
closes the texts of the screens and the blind proof of the wave 19.

- T85 (merged `02b87b9` -> `51ccb06`): the texts that the user can read in the screens of the fork are
  resources of the application now - the eight warnings of the provider (`provider_warning_*`), the
  reason of an answer of the synthesis that could not be played (`tts_check_not_played`) and the reason
  of an unreadable built-in index. The two literals of the manager of the models became diagnostic
  TOKENS (`catalog_builtin_index_unreadable`, `catalog_no_manifest_fetcher`,
  `catalog_unknown_resource`), not sentences. The proof of the wave 19 is a RULE now, not a list: it
  finds the files of the fork by the SPDX header (a declaration), looks at their COMPILED classes and
  fails on any constant that looks like a sentence, except the declared diagnostics and the sentences
  that the transport layer owns - those are found by the scan itself, so the list of the exceptions
  needs no manual update with every wave. `CatalogViewsTest` does not read the source any more either.
  THE MUTATION M-6 OF THE REVIEW (a new English phrase in a compiled class of a screen of the fork)
  NOW FAILS THE PROOF: before the repair it left 136 tests of 11 suites green.
- T86 (merged `b32cc1b` -> `6ca9ca2`): `missingReason()` of the resolver of the packages gives every
  situation its own text - the last branch repeated the first one verbatim - and the packages that
  serve a language are filtered by `installed`, so that the purpose and the version of a package are
  never taken from a package whose payload is not there. Nine new tests, both mutations fail them.
- The findings that are STILL OPEN and wait for the owner: M-3 (three proofs of the waves 18, 20 and 21
  read the SOURCE of the files of the implementation, and the exception is not declared in the frozen
  contract: either the contract declares it, or the proofs become behavioural) and m-1 (the reports of
  the tasks T67, T68, T69, T70 and T71 do not exist on the disk; they cannot be restored honestly, so
  the debt is accepted and documented).
- The live check on the device of the owner: the APK of this tree was installed on the phone of the
  owner. The screen of the provider shows its texts (they are resources of the application now), and
  the screen of the catalog shows the model of the BUILT-IN index with the data of the publisher
  (daen-xbu-q6_k, huggingface.co, 54.8 MB, CC-BY-SA-4.0, MrBob1337, da/en). The phone was returned:
  the keyboard of the owner is active again, the tunnels are removed, the phone is on the launcher.
- **The real numbers of the tests of the merged tree: 876 tests in 71 suites, 0 failures,
  0 errors, 0 skipped** (the counters of the XML reports of the merged tree). The APK of that tree is
  **51 904 302 bytes**.

## Wave 25 (the guide of the user is in step with the index of the models, and the review RV15 is answered)

The independent review RV15 returned REJECT with two MAJOR and four MINOR findings. This wave closes
the MAJOR that the drift of the guide opens, and it records the state of every finding.

- T87 (merged `cb07761` -> `5dbd288`): the guide of the user was out of step with the tree in two
  places - it said that the built-in index holds no package and that the file is `{"packages": []}`,
  while the wave 23 put the verified model `daen-xbu-q6_k` into that index. The guide now names the
  model, its author (MrBob1337), its license (CC-BY-SA-4.0), its languages (da, en) and its size, and
  says that the fork only names the address of the publisher and that the user downloads the file.
  The first point of the list "What the user cannot do yet" (the built-in catalog is empty) was
  removed and the list renumbered: the contract demands that the list holds only the real limits of
  this build.
  The proof that makes this drift impossible: three new tests check the guide against the REAL index
  `java/assets/model-catalog.json` - a DECLARATION of the product, the one exception of the rule "a
  test that reads the source is not a proof". The guide may not claim that the index holds no element
  while the index holds one, it must name every package of the index, and it must name no model that
  the index does not hold. The old wording makes two of the three tests fail.
- F-5: the report of T84 did not exist (that task was done by the agent that took the handover, so it
  had no task report of its own). The report `tmp-dl/report-T84.md` now exists and states what the task
  did, which commit it is and where its evidence is.
- F-3: the clause of the wave 20 of the contract quoted the old wording of the message of the empty
  catalog, so the contract contradicted itself after the repair of the wave 24. The clause now quotes
  the message as the product shows it.
- The findings that stay OPEN: F-2 (the guard of the legacy key of the threshold reads the SOURCE of
  the files of the implementation and the exception is not declared in the frozen contract - the debt
  of M-3 GREW instead of closing, the decision belongs to the owner), F-4 (the checks 9 and 10 of the
  model are asserted in the tree by a hardcoded flag, the evidence of the device is outside the tree),
  F-6 (the conditions of the licence of ShareAlike for a product that is distributed free of charge
  and for non-commercial purposes are not checked in the tree - the decision of the owner).
- What the review confirmed by its own measurement: the mutation M-6 of the review RV14 (a new English
  sentence in a compiled class of a screen of the fork) NOW FAILS the proof of the wave 19 - before
  the repair of T85 it left 136 tests of 11 suites green. Both mutations of T86 fail their tests.
  The numbers of the tree are 879 tests in 71 suites with 0 failures, 0 errors and 0
  skipped; the inventory holds 155 files of the fork and the NOTICE is clean in both directions; the
  sha256, the size, the license and the languages of the model match the live API of the publisher,
  and the file that the device used is the file of the publisher byte for byte.

## Wave 26 (the guard of the guide checks the author, the license, the languages and the size)

The independent review RV16 (the range of the wave 25, `86788e5..1b78706`) returned REJECT: 0 BLOCKER,
1 MAJOR, 1 MINOR. The review says that the range of the wave 25 can be closed as a WORK - its numbers and
its documents are honest, the new guard works and did not weaken the rule of the wave 19. The REJECT is
about the tree, in which the debt M-3 is still open, and that one is the decision of the owner.

- T88 (merged `ade0fe7` -> `d41e550`): the MINOR finding F-1 of the review was a HOLE IN THE GUARD, not
  a drift of the tree. The three tests of T87 compare the guide with the built-in index by the NAME of the
  package only, while the table that the same wave added to the guide carries four more fields about the
  model (the author, the license, the languages, the size). The review proved it with two mutations: a
  change of the size (54 763 904 -> 54 763 905) and a change of the license (CC-BY-SA-4.0 ->
  CC-BY-NC-4.0) in the guide left ALL 879 tests green. The tree itself was in order - the review checked
  the four fields against the index and against the live API of the publisher - so the TEST moved and the
  guide was NOT changed.
  Four new tests in `UserGuideTest.kt` compare the four fields with the manifests that the test already
  reads through `BuiltInCatalogIndex.manifests(...)`: the author as a string, the license as the KEY of
  the license (the case and the separators of the writing carry no meaning, the family and the version
  do), the languages as SETS, and the size as the NUMBER of the cell (the separators of the digits carry
  no meaning). The values of the model are not hardcoded in the test, and the index is not read a second
  way.
  Four mutations, and each of them fails EXACTLY ONE test: the license, the size, the author, the
  languages. The three tests of T87 keep working, and the guide was restored byte for byte after every
  mutation.
- The finding that stays OPEN and waits for the owner: F-2 = the debt M-3. Eighteen proofs of the tree read
  the SOURCE of the files of the implementation, and the exception is NOT declared in the frozen contract.
  It is not closed by a repair: either the contract declares the exception in one clause with the six
  files of the proofs, or the eighteen proofs are rewritten as behavioural - and for the clause of the wave
  20 ("the migration is not applied to a direct load") a behavioural proof does not exist at all today.
  The review says plainly: one line in the contract - and the verdict becomes ACCEPT WITH NOTES.
- What the review confirmed by its own measurement: the yardstick was NOT moved in favour of the code; the
  numbers of the tree matched the claims; the inventory and the NOTICE are clean in both directions; the
  built-in index matches the live API of the publisher; the checks 9 and 10 rest on a real witness, but
  that witness lies OUTSIDE the tree (and in a configuration that the delivered build does not have: the
  dictionary of the language is a placeholder of 34 bytes).
- The numbers of the merged tree: 883 tests in 71 suites with 0 failures, 0 errors and 0
  skipped; the inventory holds 155 files (the repair added no file to the tree); the APK of that tree is
  51 904 318 bytes.

## Wave 27 (the guide names every loopback host, and the field guard does not pass vacuously)

The independent review RV17 (the wave 26 and the contract clauses that no earlier review had checked,
range `1b78706..b90a80f`) returned REJECT: 0 BLOCKER, 2 MAJOR, 3 MINOR. Its report is
`tmp-dl/report-RV17.md`. This wave closes the two MINOR findings that no decision of the owner was
needed for; the two MAJOR findings and the ShareAlike finding remain OPEN and wait for the owner.

- T89 (commit `940bd90`, merged `4b15660`): F-3 was a short enumeration in the guide. The guide
  named three loopback hosts where the code allows four. All three enumerations (the endpoint rule at
  the old lines 77-78, the recognition rule at 487 and the local-server paragraph at 526) now name
  `localhost`, `127.0.0.1`, `::1` and `0:0:0:0:0:0:0:1` literally. The new test
  `everyEnumerationOfTheHostsOfTheRuleInTheGuideNamesEveryHostOfTheRule` takes the set from the product
  accessor `ProviderEndpoint.loopbackHosts` and checks each guide unit separately: a unit that names
  one host of the rule must name all of them. The test is not satisfied by another place of the guide.
- T89 also closes F-5. The four field tests of the wave 26 used to loop over the built-in index and
  made no assertion when it was empty. Each now checks BOTH directions: every package of the index is
  named in the guide with the right author, licence, languages and size; and every package named by the
  guide's table is held by that same index (through `manifestThatHolds`). The legitimate empty state
  (empty index and a guide that names no package) stays GREEN for the guide tests. The six older guide
  tests were not changed; the model values are still not hardcoded; the index is still read once,
  through the product checker `BuiltInCatalogIndex.manifests(...)`.
- What the takeover found before the merge: the handed-over T89 commit `cd4022a` had been made during
  the interrupted licence mutation and contained `CC-BY-NC-4.0` in the guide. The hand-over report also
  said that the proof was complete when the journal stopped in MU-3a. The orchestrator restored the
  guide from `tmp-dl/t89-baseline/user-guide.md`, amended the single T89 commit to `940bd90`, and ran
  the missing proofs in the corrected branch. The final tree keeps `CC-BY-SA-4.0` in both the guide and
  the index. The first log, the correction report and the completion log are preserved outside the git:
  `tmp-dl/log-T89-mutations.log`, `tmp-dl/report-T89-correction.md`,
  `tmp-dl/log-T89-completions.log`.
- The corrected proof (counters from the XML reports of the T89 branch): 884 tests in 71 suites,
  0 failures, 0 errors and 0 skipped. MU-1 (empty index) fails 8 tests, among them all four new
  bidirectional field tests; MU-2 (long IPv6 host removed only from the old line 487) fails exactly
  the new loopback test; each of MU-3a..MU-3d (licence, size, author, languages) fails exactly one
  field test; MU-4 (empty index together with a guide that names no package) leaves all guide tests
  green. Every control after restoration is green, and the guide and index hashes are restored byte
  for byte after each mutation.
- The findings that still wait for the owner: F-1 = the debt M-3 (eighteen proofs in six files read
  implementation source; the exception is not declared), F-2 = checks 7, 9 and 10 of the model rest in the tree only
  on the hardcoded `deviceCheckDone` flag and an older APK witness, and F-4 = the conditions of the
  ShareAlike licence are not checked in the tree.
- The numbers of the merged tree: 884 tests in 71 suites with 0 failures, 0 errors and 0
  skipped; the inventory holds 155 files (T89 added no file to the tree); the APK of that tree
  is 51 904 278 bytes.

## Wave 28 (the loopback guard compares the whole set, both directions)

The independent review RV18 (the range of wave 27, `b90a80f..6d969c8`) returned REJECT on the tree as
a whole: 0 BLOCKER, 2 MAJOR, 2 MINOR. Its report is `tmp-dl/report-RV18.md`. The review accepted the
work of wave 27: T89's correction was audited, F-3 and F-5 of RV17 are closed, the numbers are honest,
and there are no regressions. The two MAJOR findings are the inherited owner decisions F-1 (the debt
M-3: eighteen proofs in six files read implementation source) and F-2 (checks 7/9/10 rest on `deviceCheckDone` and an
older APK witness). The inherited MINOR is F-4 (the ShareAlike conditions are not checked in the
tree). The one NEW finding was MINOR-1.

- T90 (commit `8ba8b47`, merged `fe1c5d4`): MINOR-1 was a hole in the loopback guard. T89's test checked
  that every host of `ProviderEndpoint.loopbackHosts` occurs in an enumeration, but accepted an EXTRA
  host. RV18 proved it by adding `10.0.0.1` to the line-487 enumeration: all 884 tests stayed green,
  although the product allows plain http only to the four loopback hosts. T90 changes only
  `UserGuideTest.kt`: `hostsNamedIn` extracts the hosts a unit names, and the test compares that set
  with the product accessor in both directions. A missing host and an unexpected host each fail with
  the offending host named. The place-by-place units, the non-vacuous requirement that the guide names
  at least one enumeration, the six older guide tests and the four bidirectional field tests are
  unchanged. The guide and the product were already correct; neither is edited. The review RV19 later
  bounded the COMPLETENESS of this closure: the recogniser of T90 did not see a single-label name
  or a host inside a URL (its F-5), and a unit that names only foreign hosts was not examined at all
  (its F-6). Both are closed by the repair T91 of the wave 29.
- Proof of T90 (counters from the XML reports of the T90 branch): 884 tests in 71 suites, 0 failures,
  0 errors and 0 skipped. ADV-extra-host adds `10.0.0.1` to the enumeration at old line 487 and fails
  exactly one test, `everyEnumerationOfTheHostsOfTheRuleInTheGuideNamesEveryHostOfTheRule`, whose
  message names the unexpected host. MU-2 (the long IPv6 host removed from the same enumeration)
  still fails exactly that test. Extra hosts at old lines 77 and 526 and `example.com` also fail the
  same test alone. Every control is green and the guide is restored byte for byte.
- The findings that still wait for the owner: F-1 = the debt M-3 (eighteen proofs in six files read
  implementation source; the exception is not declared), F-2 = checks 7, 9 and 10 of the model rest
  on the hardcoded `deviceCheckDone` flag and an older APK witness, and F-4 = the conditions of the
  ShareAlike licence are not checked in the tree.
- The numbers of the merged tree: 884 tests in 71 suites with 0 failures, 0 errors and 0 skipped;
  the inventory holds 155 files (T90 added no file to the tree); the APK of that tree is
  51 904 346 bytes.

## Wave 29 (the guard of the hosts of the rule sees every host and every enumeration)

The independent review RV19 (the range of wave 28, `fe1c5d4..8a3c381`) returned REJECT on the tree as
a whole: 0 BLOCKER, 2 MAJOR, 3 MINOR. Its report is `tmp-dl/report-RV19.md`. The review ACCEPTED the work of
wave 28 with notes (T90 is sound, its mandatory mutations are proven, the numbers are honest and
nothing else regressed), but it proved that the COMPLETENESS of the repair of MINOR-1 of RV18 was
limited by the syntactic recogniser of the guard. Both MAJOR findings are the inherited owner
decisions F-1 (the debt M-3) and F-2 (the checks 7/9/10 of the model); the inherited MINOR is F-4
(the ShareAlike conditions). The two NEW findings are F-5 and F-6, both MINOR.

- T91 (commit `3d9ad7a`, merged `2c74040`): F-5 and F-6 were one defect of the same class. The guard
compared the hosts that a unit of the guide names with the product only for the names that its
recogniser had recognised, and it examined only the units that already named a host of the rule. A
single-label name (`evilhost`), a host inside a URL (`http://10.0.0.1`) and a unit that names only
foreign hosts all escaped the comparison. T91 changes ONE file (`UserGuideTest.kt`, +163 / -34): the
recogniser now takes a host out of a URL by the rule of the product, and the scope of the
comparison is decided by the CONTEXT of the unit (a unit that talks about the rule of the endpoint),
not by a list of foreign hosts - such a list rots and the next wave inherits it. The expected set
still comes from the product (`ProviderEndpoint.loopbackHosts`), never from a list written in the test.
- Proof of T91 (the counters from the XML reports of the T91 branch): 884 tests in 71 suites, 0
failures, 0 errors and 0 skipped. The mutations of the review are the proof: `evilhost` fails exactly one
test with the unexpected host named, `http://10.0.0.1` fails the same test, and a new unit that names only
`10.0.0.2` fails it as well. Every control is green, and the guide is restored byte for byte
(SHA-256 `3DD5824C2A24CF678AABE11F429B5E30917E89F5098F75AE75BC7D023E4F56E6`, 30 989 bytes).
- The wording of the closure of MINOR-1 is corrected in this wave: the closure was proven for the
form "an extra IPv4 host" (the review of wave 28), and the completeness of it was bounded by the
recogniser - the findings F-5 and F-6 of RV19, which this wave closes.
- The findings that still wait for the owner: F-1 = the debt M-3 (eighteen proofs in six files read
the source of the implementation; the exception is not declared), F-2 = the checks 7, 9 and 10 of
the model rest on the hardcoded flag `deviceCheckDone` and an older APK witness, and F-4 = the conditions
of the ShareAlike licence are not checked in the tree.

## Wave 30 (the fork ships the dictionaries of seven languages)

The decision of the owner of 21.12.2026: the dictionaries of AOSP go INTO the delivery of the fork.
This wave is not a repair of a finding - RV19 does not apply to it.

- The state that was fixed (measured): the fork shipped NO dictionary. `java/res/raw/main.dict` (34
  bytes) and `java/res/raw/empty.dict` (4 bytes) are BYTE-IDENTICAL to the files of the same name in AOSP -
  they are AOSP's own tiny files, not placeholders of the fork. The real dictionaries were simply
  absent, so `DictionaryFacilitatorImpl.getPrimaryLocale()` returned `Locale.ROOT` and the local model never ran
  (this was measured in the wave 23).
- T92 (commit `a756eae`, merged `d102841`): seven dictionaries of AOSP are added as the raw
  resources `java/res/raw/main_de.dict`, `main_en.dict`, `main_es.dict`, `main_fr.dict`, `main_it.dict`,
  `main_pt_br.dict` and `main_ru.dict`. They come from the project
  `platform/packages/inputmethods/LatinIME` at the commit 127336e9f29d69607eab55982324b210279ae8c5
  (2025-02-26) and are under the Apache License, Version 2.0. The sizes: 1 606 096, 1 070 485,
  1 377 071, 1 328 933, 1 143 338, 1 092 054 and 1 292 026 bytes - 8 910 003 bytes in all.
- The code was NOT changed and did not have to be changed: `Dictionaries.getDictionaryIfExists` resolves the RAW
  RESOURCE `main_<locale>` by its name, `build.gradle` declares `noCompress 'dict'`, and `shrinkResources` is
  false. The APK of the tree now holds all seven dictionaries with `compressed == length`, so `openRawResourceFd` opens them.
- Proof (T92): the new test `src/test/java/org/futo/inputmethod/constructor/DictionariesDeliveryTest.kt` checks
  every shipped dictionary - the size is at least 100 bytes (the product refuses anything shorter),
  the magic is `FormatSpec.MAGIC_NUMBER` and the version is one that the native loader recognises (202, 402 or
  403), and the resource resolves in the built package. The test was proved by mutation: one changed
  byte of the magic and a truncation to 50 bytes each fail it, and the files are restored byte for
  byte.
- The licence: the dictionaries are NOT inherited from FUTO Keyboard, so the FUTO Source First
  License 1.1 (a non-commercial use only) does NOT apply to them - the fork is distributed free of
  charge and for non-commercial purposes only.
  The attribution of AOSP ("Includes Dictionaries © Lexiteria LLC.  Used by permission.") is the last
  line of `NOTICE`, and `NOTICE` now names the source and the commit of the dictionaries.
- The numbers of the merged tree: 888 tests in 72 suites with 0 failures, 0 errors and 0
  skipped; the inventory holds 156 files (the seven dictionaries are binary files without a
  header and are not counted in it, the new test file is); the APK of that tree is 60 815 619 bytes
  (the tree of wave 28 held 51 904 346 bytes).

- The check ON THE DEVICE (the phone of the owner, `192.168.1.109:5555`, Xiaomi 21081111RG, Android 14,
  21.12.2026): the APK of the merged tree was installed, the installed package was pulled back from the
  device and its raw resources were read - all seven dictionaries are there with `compressed == length`
  (1 606 096, 1 070 485, 1 377 071, 1 328 933, 1 143 338, 1 092 054 and 1 292 026 bytes), so
  `openRawResourceFd` opens them. The fork was set as the input method, the screen "Network provider" was
  opened and the letters were typed with the keys of the keyboard of the product: the field shows `hen`
  and the strip of the suggestions offers `when`, `hen` and `then`. The predictions of the shipped
  dictionary work ON THE DEVICE. The locale of the phone is en-GB, so the proof is for `main_en.dict`;
  the other six are the same files with the same loader. The screenshot of the proof:
  `tmp-dl/live-proof-dictionary-predictions.png`. The keyboard of the owner was set back afterwards.

## Wave 31 (the guard of the hosts of the rule does not depend on the wording of the guide)

The wave 31 is the repair of the finding RV20-N2 of the review RV20 (`tmp-dl/report-RV20.md`). The
review found that the scope of the guard
`everyEnumerationOfTheHostsOfTheRuleInTheGuideNamesEveryHostOfTheRule` was decided by a VOCABULARY of the
words of the guide (`local server`, `loopback`, `plain http`, `hosts? of the rule`), so a place that spoke of the
rule in other words was not examined at all, and a place that named a foreign host and no host of the
rule was not examined either - a weakening against the wave 28 (T90), which selected the places by the
PRESENCE of a host of the product. The KDoc of the guard promised more than the code did.

- The state that was fixed: ONE file,
  `src/test/java/org/futo/inputmethod/constructor/UserGuideTest.kt` (+55 / -30). The constant
  `RULE_OF_THE_ENDPOINT` and the helper `speaksOfTheRuleOfTheEndpoint` are DELETED. The scope is decided by
  the FORM of a name: a literal of an ip address (four groups of digits or the colons of an ipv6
  literal), a host of the rule (taken from the product), or the host of an url (a token that carries the
  scheme `://`). A name with a dot alone does NOT open a place: the guide writes the files, the classes
  and the hosts between the same marks of the code, and only the words of the prose could tell them
  apart - the words of the prose are not a criterion. The KDoc of the class, of the guard and of the
  helper now describes what the code does.
- The guide is NOT changed: SHA-256
  `3DD5824C2A24CF678AABE11F429B5E30917E89F5098F75AE75BC7D023E4F56E6`, 30 989 bytes, before and after every
  mutation.
- The proof of the wave (the journal of the task: `tmp-dl/report-T93.md`, the logs in
  `tmp-dl/t93-logs/`): the control is green (72 suites, 888 tests, 0 failures, 0 errors, 0 skipped), and
  each of the SIX mutations fails EXACTLY ONE test - the guard - with a message that names the offender:
  `evilhost` (a single-label name), `http://10.0.0.1` (a host inside an url), a new unit that names only
  `10.0.0.2`, PROBE-1 of the review RV20 (a new unit that says the endpoint may be `http://10.0.0.2`) and
  PROBE-2 of the review RV20 (a unit that says the address of the provider is `127.0.0.1`). The two
  probes that survived the review RV20 now fail. The guide is restored byte for byte after every
  mutation.
- The limits that the report of the task states: a single label, or a name with a dot OUTSIDE an
  enumeration, does not open a place. That is a narrowing against the former scope, and it is the price
  of a criterion that does not read the words of the guide.
- The numbers of the merged tree: 888 tests in 72 suites with 0 failures, 0 errors and 0 skipped; the
  inventory holds 156 files (the repair added no file to the tree); the APK of that tree is
  60 815 651 bytes (SHA-256
  `EA25D04BE3FD30A8637AC6016FACD8848EB9E4182B50CB3F9E7CC9D978F187C4`, 1975 entries).

## Wave 32 (T94: the list of the proofs of the structure is closed)

The decision of the owner of 22.12.2026 (option A): the debt M-3 is closed by a NARROW EXCEPTION in the
frozen contract, not by rewriting the proofs. The exception is declared: the section "The exception of the
proofs of the STRUCTURE" names the EIGHT files that read the source of the implementation, and the count is
TWENTY-ONE proofs - the review RV21 found two files more than the documents named.

- T94 (the commit `576fc5e`, merged `6565e21`): ONE new file,
  `src/test/java/org/futo/inputmethod/constructor/M3SourceReadingProofsTest.kt` (1209 lines). The guard reads
  the tree of the tests statically and decides for every file whether it reads the TEXT of a file of the
  implementation (`java/src/**`, `native/**`) - directly or through a helper of its own file. The decision
  is taken at the point of the READ, not by the presence of the string `java/src`; the scanner follows the
  flow of the path (the constructor of `File`, the local bindings, the arguments of the helpers, the walks
  of the directories), so dozens of files that NAME the path under `java/src` and do not read it are not
  counted. The set of the reading files must EQUAL the eight files of the clause, and the number of the
  proofs must be 21 (4+3+2+1+1+7+2+1). The equality of the sets closes the list from both sides.
- The proof (the journal of the task: `tmp-dl/report-T94.md`, the runs in `tmp-dl/t94-logs/`): five runs.
  M94-1 (a new test that reads the source) is RED (2 of 3) - the guard names the file that is not in the
  list; M94-2 and M94-2b (a file that no longer reads the source) are RED (3 of 3) - the guard names the
  file that has left the list; M94-3 (the control) is GREEN (3 of 3); M94-4 (a file that only NAMES the
  path and does not read it) is GREEN (3 of 3) - no false positive. In all five runs the worktree of the
  branch was left untouched (the SHA-256 of the tree matches).
- The limits that the report states: only the roots `java/src/**` and `native/**` are guarded (not
  `common/src`); only the files of the code (not `.xml`/`.json`); a read that addresses the root of the
  repository is not a read of the implementation; the parsing is static and heuristic (it does not understand
  computed paths, reflection or calls out of the file).
- The numbers of the merged tree: the counters of the tests of THIS tree were NOT measured - the run was
  killed by the daemon of Gradle, which another agent of the project stopped from its own worktree
  (`--stop` stops the daemon of the version for EVERY worktree). The APK of that tree was built
  (`BUILD SUCCESSFUL`, 1m 19s; the log: `tmp-dl/logs-t94/apk.log`), and the inventory holds 157 files
  (73 of them are the files of the tests; the commit `225f525` names them).

## Wave 33 (T95: the license of a model is checked against the distribution of the fork)

The decision of the owner of 22.12.2026 (option A): the product is NOT sold - it is distributed free of
charge and for non-commercial purposes only. The model `daen-xbu-q6_k` (CC-BY-SA-4.0) therefore stays in
the built-in index, and the fork does not distribute the file of the model: the index holds the ADDRESS of
the publisher and the device of the user downloads the file.

- The premise of the documents was corrected by the orchestrator (the commit `02acfbc`): the phrase "the
  product is sold" is gone, and the ban of the CC-BY-NC licences (which stood on that false premise) is
  gone with it - a licence that forbids the non-commercial use does not exclude the model of the fork,
  whose use IS non-commercial.
- T95 (the commit `cbb6061`, merged `318e3b0`): ONE file,
  `src/test/java/org/futo/inputmethod/constructor/ModelCatalogDeviceVerifiedIndexTest.kt` (+700 / -18). The
  rule of the licence was rewritten under the new premise: the table of the conditions of MIT, CC-BY-SA-4.0
  and CC-BY-NC-4.0 and the function `reasonWhyTheLicenseRefusesTheIndex(license)`; the feature
  `commercialUseAllowed` is gone - a model whose licence forbids the non-commercial use does not go into
  the index, and a model whose licence is NOT known does not go into the index either. The finding F-4 of
  the reviews (the conditions of the ShareAlike licence are not checked in the tree) is closed by FIVE
  tests.
- The proof (the journal of the task: `tmp-dl/report-T95.md`, the runs in `tmp-dl/t95-logs/`): the control
  of the tree of the task is green (894 tests, 0 failures, 0 errors, 0 skipped) and each of the three
  mutations is RED: M95-1 (the author of the model is removed from the index) fails 21 tests, M95-2 (the
  name of the licence is removed from the guide) fails 2, M95-3 (a model with an UNKNOWN licence is added
  to the index) fails 22; M95-4 (the control) is green.
- The numbers of the merged tree: 894 tests in 72 suites, 0 failures, 0 errors, 0 skipped. The merge of that
  wave added only the documents, so the set of the tests of the merged tree IS the set of the tests of the task
  T95, whose control measured 894 (the report of the task); the task changed one test file and added no new
  suite, so the number of the suites is the number of the tree of the wave 31 (72). The acceptance run of the
  wave is green (`BUILD SUCCESSFUL`, 1m 40s; the log: `tmp-dl/logs-t95/tests.log`). The inventory holds 157
  files (the repair rewrote a file of the tree and added none). The APK of that tree was built
  (`BUILD SUCCESSFUL`, 34s; the log: `tmp-dl/logs-t95/apk.log`).

## Wave 34 (T96: the repair of the findings RV21-N1..N4 of the review RV21)

The wave 34 is the repair of the findings RV21-N1..N4 of the review RV21 (`tmp-dl/report-RV21.md`), whose
verdict on the tree was REJECT.

- T96 (the commit `b5cb546`, merged `4c41760`): ONE file,
  `src/test/java/org/futo/inputmethod/constructor/UserGuideTest.kt` (+389 / -95). The criterion stays FORMAL
  (no words of the prose of the guide), but the SCOPE of the guard and its ASSERTION now coincide, and the
  messages and the KDoc tell the truth.
  - N1: the scope was wider than the assertion - any place of the guide with any url or literal of an ip
    address was examined and had to enumerate FOUR hosts of the rule. Now a place is examined by its FORM:
    a place that NAMES a host of the rule BY NAME must name all four of them and no foreign host; a place
    that MENTIONS the plain http must not name a foreign host. A place that is neither is not examined at
    all.
  - N2: the message "the guide enumerates the hosts of the rule" was dishonest for a place that enumerates
    nothing. The message says what the place does.
  - N3: the KDoc of the class promised more than the code did: a name broken by a line break and a name
    with a port and a path (`127.0.0.1:8080/v1`) were not examined. Both are examined now, and the join of
    a name broken INSIDE one mark of the code (the form the review RV21 used itself) is handled too.
  - N4: the scope had been narrowed against the wave 29: the unit "* the plain http is allowed towards
    `api.openai.com`;" did not fail any more. It fails now.
  - The stager tells the name of a host from the name of a FILE by the FORM and by the LIST of the names of
    the files of the tree (the guide writes the identifiers of the tree and the hosts with the same marks
    of the code): a literal of an ip address is always a host; a name with a dot is a file if its last part
    is the name of a file of the tree or an extension that the files of the tree carry (`llama.cpp`,
    `model-catalog.json`), otherwise it is a host (`api.openai.com`). The hosts of the rule come from the
    product (`ProviderEndpoint.loopbackHosts`), never from a list written in the test.
- The proof (the journal of the task: `tmp-dl/report-T96.md`, the runs in `tmp-dl/t96-logs/`): ten runs.
  M96-1 (`http://10.0.0.2`), M96-2 (`127.0.0.1`), M96-3 and M96-3B (a name broken by a line break, inside
  and between the marks of the code), M96-4 (`127.0.0.1:8080/v1`), M96-5 (`127.0.0.1` and `10.0.0.2`) and
  M96-6 (the plain http towards `api.openai.com`) are RED and each fails EXACTLY ONE test; M96-7
  (`https://api.openai.com`), M96-8 (curl towards `http://127.0.0.1:8080/v1`) and M96-9 (the control) are
  GREEN. The two probes of the reviewer (PROBE-B and PROBE-C2) are RED as well, and in PROBE-C2 the guard no
  longer blames `llama.cpp`. The guard of the wave 32 stays GREEN: the debt M-3 did not grow. The guide
  `docs/user-guide.md` is restored byte for byte after every mutation (SHA-256 `3DD5824C...F56E6`).
- The limits that the report states: a name without the marks of the code and broken by a line break is not
  recognised; a name without a dot (`evilhost`) is only a single one in a list; the plain http is recognised
  by the NAME of the scheme and not by the words of the prose; a host whose domain would coincide with an
  extension of the tree would be taken for a file (the tree carries no `com`, `org`, `net`, `io`, `ai`,
  `app`, `co`); a name of a file that is not in the tree cannot be told from a host; the rule of the four
  hosts is strict - any place with one host of the rule must name all four.
- The runs of that wave are on the disk: the tests of the merged tree took 7m 48s
  (`tmp-dl/logs-t96/tests.log`, `BUILD SUCCESSFUL`), the APK was built in 28s
  (`tmp-dl/logs-t96/apk.log`). The counters of that tree and the APK of that tree are NOT kept on the disk,
  so they are NOT named here: a number that no file of the disk holds does not belong to this document. The
  review RV22 found exactly such a number in this section, and the owner corrected the same class of defect
  in the sections of the waves 32 and 33 on 22.12.2026.

## Wave 35 (T97: the witness of the checks on the device lives in the tree)

The decision of the owner of 22.12.2026 (option C): the checks 7, 9 and 10 of a model are confirmed ON
THE DEVICE, and the witness of that confirmation must live IN THE TREE; a test of the tree must check the
content of the witness; and the order of the manual device checks is fixed by a clause of the contract.

- The clause of the contract is in the tree (the commit `7347e3a`, the section "The witness of the checks on
  the device lives in the tree" of `docs/parallel/contracts.md`).
- T97 (the commit `aef8ac4`, merged `eea6a9e`): TWO files, and nothing else.
  - `docs/device-checks.md` (207 lines) - the witness. It names the device (Xiaomi 21081111RG, Android 14,
    1080x2400), the build on the device (the version name `constructor-main-93e6f34-unstable`, the wave 31,
    the commit `93e6f34`, the version code 248, the size and the sha256 of the APK, the moment of the
    installation) and one block per confirmed model: `daen-xbu-q6_k` (the suggestions, CC-BY-SA-4.0) and
    `ggml-tiny.en` (the speech recognition, MIT). Every block names the name, the version, the license, the
    author, the languages, the size, the build (the version name AND the sha256 of the APK), the device and
    the three checks 7, 9 and 10 - each observation with the date of it and the journal of it. The witness
    writes ONLY what was observed: where the card of the task named a journal that does not exist or is empty,
    the witness names the journals that do exist and says plainly that the empty logcat holds no observation
    (and that the map of the memory of the process belongs to another build).
  - `src/test/java/org/futo/inputmethod/constructor/DeviceChecksWitnessTest.kt` (609 lines) - the test that
    checks the witness. Six tests: the structure (at least one model and at least one device), the summary
    (the declared number of the confirmed models, every model of the list has a block and every block has a
    model of the list), the model (the name, the version, the license, the build and the device of every
    model), the checks (the observations of the three checks, each with a date and a journal), the digest (the
    sha256 of the build is sixty four hexadecimal characters, the size of the APK is a number), and the proof
    that a model without a check is a FAILURE and not a warning - that last test runs on a copy of the witness
    in the memory of the test, the file of the tree is not written.
- The test reads ONLY the witness. A document is a declaration, not the source of the implementation,
  therefore the new test is NOT one of the eight files of the exception of the contract and the debt M-3 did
  not grow. The mutation M97-7 proves it: the guard of the wave 32 (`M3SourceReadingProofsTest`) is GREEN on
  the copy of the tree that holds the new test.
- The proof (the journal of the task: `tmp-dl/report-T97.md`, the runs in `tmp-dl/t97-logs/`): seven runs.
  M97-1 (the row with the sha256 of the build is removed), M97-2 (the observation of the check 9 of one model
  is removed), M97-3 (the sha256 of the build is replaced by `abc123`), M97-4 (the name of the device is
  removed) and M97-5 (the whole block of one model is removed) are RED, and each of them fails the test
  of its own tag with a message that names the offender; M97-2 fails TWO tests of the witness - the tagged one
  and the meta-test `aModelWithoutACheckIsAFailureAndNotAWarning` (the log `tmp-dl/t97-logs/M97-2.log`:
  23 tests completed, 4 failed - two of them are these two tests and two of them are the inventory, see
  below); M97-6 (the control, the untouched copy) is
  GREEN for the witness test; M97-7 (the guard of the wave 32 on the untouched copy) is GREEN. The two failures
  of `NoticeComponentsTest` that every run of the copies carries are the inventory of `docs/licensing.md` - a
  file of the orchestrator, which names the two new files AFTER the merge (the commit `b74efdd`).
- The numbers of the merged tree: 903 tests in 74 suites, 0 failures, 0 errors, 0 skipped (the counters are read
  from the XML reports of the run of 22.12.2026, 6m 50s - the log `tmp-dl/logs-t97/tests.log`); the inventory
  holds 159 files (75 of them are the files of the tests, 7 of them are the documents); the APK of that tree is
  60 815 663 bytes (SHA-256
  `99E6A83BC25A81BDBCB3B5BE7BEF3F936EB670CF8273D35BAF1DA5DB0138B4F8`, 1975 entries - the log
  `tmp-dl/logs-t97/apk.log`).

## Wave 36 (T98: the guard of the closed list recognises a reader of the source in any form)

The repair of the finding RV22-N1 (MAJOR) of the review RV22 (the report `tmp-dl/report-RV22.md`): the
guard of the closed list did not recognise a reader of the source through a QUALIFIED constructor
(`java.io.File(...)`) - the base of a chain was read with `isIdentPart`, the dot is not a part of an
identifier, so `File(...)` became a step of the chain and the qualified constructor was never
recognised. The promise of the frozen clause ("it fails when such a test appears outside of the eight
files") was therefore NOT executed.

- T98 (the commit `1f8b97c`, merged `29fedda`): ONE file, and nothing else -
  `src/test/java/org/futo/inputmethod/constructor/M3SourceReadingProofsTest.kt` (+476 / -46).
  - The map `READERS` (18 qualified names, in the kinds `PARENT_AND_CHILD`, `COMPONENTS`, `STATIC`,
    `STREAM`), the pre-pass `readersOf(masked)` that runs ONCE per file, and `readerAt(masked, start)`,
    which recognises the reader by the WHOLE dotted run: a recognition by a PREFIX is forbidden, so
    `Files`, `FileSystem` and `FileInputStream` mentioned as a name are NOT readers.
  - The branch `chain.reader != null` in `evaluate`, with `evaluateReader(...)`.
  - TWO new `@Test` in the guard, on SYNTHETIC sources: the forms that must be caught and the forms that
    must not be counted. The tree of the implementation is never read by them.
  - The KDoc of the class carries the blocks "THE FORMS OF A READER" and "THE FORMS THAT ARE NOT A READ".
- The exception did NOT grow: the set of the files that read the source is STILL the eight files of the
  clause, and the number of the proofs is STILL twenty-one (4 + 3 + 2 + 1 + 1 + 7 + 2 + 1), measured
  before and after the change (`tmp-dl/t98-logs/tree-measurement.txt`).
- The forms that the guard now catches: the bare constructor, the QUALIFIED constructor (the hole of
  RV22-N1), the static operations of `Files` (`readAllBytes`, `readString`, `readAllLines`), the
  constructors of a path (`Path`, `Path.of`, `Paths.get`) and the streams over a file
  (`FileInputStream`, `Files.newInputStream`). The forms that it does NOT count: a path that is only
  NAMED, a document or a resource of the product, and a class whose name only STARTS with the name of a
  reader. The agent lists SEVEN forms that the guard does NOT cover - openly, in the section 5 of its
  report.
- The mutations (the journal of the task: `tmp-dl/report-T98.md`, the runs: `tmp-dl/t98-logs/`):
  M98-1..M98-10, each with its log and its counters; M98-2 is the repair itself (the qualified
  constructor) and M98-10 is its REVERT - the recognition is removed and the run goes GREEN again.
- The numbers of the merged tree: 909 tests in 74 suites, 0 failures, 0 errors, 0 skipped (the counters
  are read from the XML reports of the run of 23.12.2026, 7m 55s - the log `tmp-dl/logs-t98/tests.log`);
  the inventory holds 159 files; the APK of that tree is 60 815 643 bytes (SHA-256
  `2545155B37A6C5966B76AF033A75545C4177F4F26DEEFD9F4B9629305600709E`, 1975 entries - the log
  `tmp-dl/logs-t98/apk.log`).

## Wave 37 (T99: every refusal of the licence rule is reachable and locked by a test)

The repair of the finding RV22-N2 (MAJOR) of the review RV22 (the report `tmp-dl/report-RV22.md`): the
rule of the licence of the model refused a licence that is not declared, but a licence that is NAMED and
whose conditions are NOT KNOWN was UNREACHABLE from the data of the test, and so were the two refusals
of the non-commercial use and of the redistribution: the refusal of the rule could be deleted and
nothing would fall.

- T99 (the commit `465ca98`, merged `2e4a5d1`): ONE file, and nothing else -
  `src/test/java/org/futo/inputmethod/constructor/ModelCatalogDeviceVerifiedIndexTest.kt` (+249 / -22).
  - The table `LICENSES` (the licences whose conditions the project has READ and RECORDED) is NOT
    touched: the sentence "every entry of it is a licence that a REAL candidate of the wave 21 really
    carries" stays true.
  - A SYNTHETIC table of the cases of the rule is added, clearly marked: it holds the two refusals that
    no real candidate of the wave 21 can reach, and its entries are NOT licences - no publisher declares
    them, and no condition of a real licence is guessed.
  - A REAL licence whose conditions the project has NOT read (`GPL-3.0`) stands for the case "named and
    not known": the refusal says that the CONDITIONS of that licence are NOT KNOWN, never that the
    licence is incompatible.
  - EVERY refusal of the rule has its OWN test: the licence that is not declared, the licence that is
    named and not known, the licence whose conditions forbid the non-commercial use and the licence
    whose conditions forbid the redistribution.
  - The decision of the owner of 22.12.2026 is locked by a test of its own: the NC term of
    `CC-BY-NC-4.0` forbids the COMMERCIAL use alone, the fork is distributed free of charge and for
    non-commercial purposes, therefore that licence is ACCEPTED for the distribution of the fork.
- The mutations (the journal of the task: `tmp-dl/report-T99.md`, the runs: `tmp-dl/t99-logs/`): M99-0
  is the control BEFORE the repair - the refusal "named and not known" is removed from the tree of the
  HEAD and the test is GREEN (the defect of RV22 is reproduced); M99-1..M99-4 are RED and each of them
  breaks EXACTLY the test of its own case; M99-5 and M99-6 are GREEN.
- The numbers of the merged tree: 907 tests in 74 suites, 0 failures, 0 errors, 0 skipped (the counters
  are read from the XML reports of the run of 23.12.2026, 8m 29s - the log `tmp-dl/logs-t99/tests.log`);
  the inventory holds 159 files; the APK of that tree is 60 815 635 bytes (SHA-256
  `6B598D438726D843B313A928387FA85B3F7451D121E7E415F3E9A546F38CD804`, 1975 entries - the log
  `tmp-dl/logs-t99/apk.log`).

## Wave 38 (T100: the witness names only the journals that hold the observation)

The repair of the findings F-01 and F-04 of the review RV23 (the report `tmp-dl/report-RV23.md`): the
witness of the device checks named a journal that holds NO observation of the application and a moment
of the installation that NO file of the disk holds.

- T100 (the commit `ba0b918`, merged `7899aa7`): ONE file, and nothing else - `docs/device-checks.md`
  (+28 / -13). The test of the witness is NOT touched.
  - The row "| The moment of the installation on the device | 2026-12-21 22:08 |" is REMOVED, and the
    witness says plainly that no journal of the device holds that moment: the build is named by its
    version name, its version code and the sha256 of the apk.
  - The journals of the check 10 of the model `daen-xbu-q6_k` are now the four that HOLD the
    observation: `w32-delete-2.xml` (the screen of the library BEFORE the removal, with the button
    `Delete` on the card of the package), `w32-dialog.xml` (the screen AFTER the removal: only the
    built in `ml4_q6_k` on the device, and the catalogue with the button `Install` for
    `daen-xbu-q6_k`), `w32-deleted-type-catalog-1.xml` (the same dump of the catalogue, byte for byte)
    and `w32-after-delete.logcat.txt` (the five updates of the strip of the suggestions and the honest
    error of `ModelPaths`).
  - The logcat of that moment, `w32-deleted.logcat.txt`, is declared as it is: 1912 lines of the SYSTEM
    logcat of the device (12-21 22:26:06 - 22:26:47) and NOT ONE line of the application - it holds no
    observation of the removal, therefore it is NOT named as a journal of it.
- The LIMIT of the test, stated openly: the test of the witness CANNOT lock the journals - they lie
  outside the repository. The run M100-4 puts back the untrue list of the journals and the test stays
  GREEN: the honesty of the witness is held by the REVIEW, not by the test. The test was not changed.
- The mutations (the journal: `tmp-dl/report-T100.md`, the runs: `tmp-dl/t100-logs/`): M100-1 (the row
  with the sha256 of the build is removed) and M100-2 (the observation of the check 9 is removed) are
  RED, M100-3 (the control) is GREEN, M100-4 (the untrue list of the journals is put back) is GREEN -
  that is the limit of the test. The verification of the fifty claims of the witness, claim by claim:
  `tmp-dl/t100-logs/verification.md`.
- The numbers of the merged tree: 907 tests in 74 suites, 0 failures, 0 errors, 0 skipped (the counters
  are read from the XML reports of the run of 23.12.2026, 6m 45s - the log `tmp-dl/logs-t100/tests.log`);
  the inventory holds 159 files; the APK of that tree is 60 815 659 bytes (SHA-256
  `C72801FB6EA09A2E1D86B7766412F75BC4BA1CEDB6EA27BF17B28783F4F9D7C7`, 1975 entries - the log
  `tmp-dl/logs-t100/apk.log`).

## Wave 39 (T101 — closing RV25-F-01, MAJOR)

| ID | Task | Branch | State |
|---|---|---|---|
| T101 | seven-frozen-provider-keys-guard | `agent/T101` | **merged** - `156a3b1`, merged in `e319e80`, +2 tests in `ProviderSettingsKeysTest.kt` + 1 missing key name (`ai_provider_base_url`) added to `docs/user-guide.md`. All 7 mutations (`M101-1..M101-7`) verified on isolated copy (`tmp-dl/report-T101.md`, `tmp-dl/t101-logs/`). Full merged run: 74 suites / 911 tests / 0 failures / 0 errors / 0 skipped; APK 60 815 635 bytes (SHA-256 `9E7FBBC2671D1811A628B791A488B5E509DA1AD79EB5793AE9EA2AE95028BE41`); inventory 159 files. |

## Wave 40–42 (GigaAM v4, T102, T103, T104)

| ID | Task | State |
|---|---|---|
| GigaAM v4 | `sherpa-onnx` local ASR runtime (`giga-am-v4-ru-en` MIT in catalog) | **merged** (`6f4481e`), verified live on device |
| T102 | Native `ModelMeta.cpp` crash guard + `GgufMetadataGuard` + staging import | **merged** (`a2b5101`, `4dd7d57`), +42 tests |
| Fork links | Redirect update and model links to `kerzhaev/android-keyboard-constructor` | **merged** (`28c6708`) |
| T103 | Optional voice post-processing (`off`, `rules`, `local_llm`, `remote`, `auto`) | **merged** (`3d09968`), +186 tests |
| T104 | `tools/fetch-libs.ps1` AAR manifest, circuit breaker + timeout cap (5000 ms) + password/incognito guard, `values-ru/strings-constructor.xml`, unique constructor icons, provider "Test connection" button | **merged**, 85 suites / 1143 tests / 0 failures; APK 110 227 821 B; inventory 193 files |

## The count of the debt M-3 (corrected by the review RV20, corrected again by the review RV21)

The count of the debt was WRONG from the wave 15 to the wave 29: the documents and the finding F-1 named
"eleven proofs in five files". The review RV20 recounted it, and the orchestrator measured it again by
its own: **eighteen proofs in six files**. The file that was never counted is
`src/test/java/org/futo/inputmethod/latin/engine/policy/PolicyOptionsContractTest.kt` - it holds seven
proofs, and it has been in the tree since the commit `63b2da0` (T17).

The review RV21 counted it AGAIN and found TWO MORE files that were already in the tree and that read the
text of the implementation: `ScreenTextsTest.kt` (two proofs - it reads the first lines of the files of
`java/src` to find the SPDX header) and `AcceptanceSuiteTest.kt` (one proof - the test
`item10_everySourceOfTheConstructorCarriesTheSpdxHeader` reads the first lines of the sources of the
constructor). The orchestrator checked both in the code and confirmed the count: **TWENTY-ONE proofs in
EIGHT files**. The criterion did not change; the LIST of the exception in the contract was corrected
accordingly (the section "The exception of the proofs of the STRUCTURE" names the eight files).

The criterion of the count (the decision of the owner must FIX it, because the volume of the decision
depends on it): a proof of the debt is a `@Test` of the tree of the tests that reads the TEXT of a file of
the implementation of the product (`java/src/**`, `native/**`), directly or through a helper of its own
file. Reading a document, a resource, a configuration of the product, a compiled class or a fixture of a
test is NOT the debt: the file that is read is a declaration and not a source of the implementation.

| Test file | Proofs | What it reads |
|---|---|---|
| `src/test/java/org/futo/inputmethod/constructor/LegacyAutocorrectThresholdKeyTest.kt` | 4 | `xlm/LanguageModelFacilitator.kt`, `engine/ProviderSettings.kt`, `engine/AutocorrectThresholdMigration.kt` |
| `src/test/java/org/futo/inputmethod/constructor/AutocorrectThresholdMigrationTest.kt` | 3 | `engine/AutocorrectThresholdMigration.kt`, `uix/Settings.kt`, `uix/SettingsExporter.kt` |
| `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/AdvancedParametersThresholdKeyTest.kt` | 2 | `uix/settings/pages/AdvancedParameters.kt` |
| `src/test/java/org/futo/inputmethod/constructor/ProviderLogPrefixTest.kt` | 1 | `engine/ProviderSettings.kt`, `engine/provider/ProviderModels.kt`, `engine/provider/RemoteProviderEngine.kt`, `engine/provider/ProviderRequestLog.kt`, `uix/settings/pages/provider/ProviderLogViewModel.kt` |
| `src/test/java/org/futo/inputmethod/latin/engine/policy/PolicyParamsTest.kt` | 1 | `engine/ProviderSettings.kt` |
| `src/test/java/org/futo/inputmethod/latin/engine/policy/PolicyOptionsContractTest.kt` | 7 | `native/jni/src/suggest/core/suggest_options.h` (6 proofs), `engine/BinaryDictionary.java` (1 proof) |
| `src/test/java/org/futo/inputmethod/constructor/ScreenTextsTest.kt` | 2 | the first lines of the files of `java/src` (the SPDX header) |
| `src/test/java/org/futo/inputmethod/constructor/AcceptanceSuiteTest.kt` | 1 | the first lines of the sources of the constructor (the SPDX header) |
| **In all** | **21** | **in eight files** |

Two of the files that are read are DECLARATIONS and may fall under an exception of the contract:
`engine/ProviderSettings.kt` is the frozen declaration of the keys, and
`native/jni/src/suggest/core/suggest_options.h` is the declaration of the native contract. The contract
declares no exception today; the decision of the owner may cover them or not.

The waves 29 and 30 did NOT grow the debt: the new test of the wave 29 reads the guide, the index and
the resources, and the test of the wave 30 reads the shipped dictionaries as a resource of the product.