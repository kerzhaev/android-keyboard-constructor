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
APK (54 975 773 bytes after wave 3) and compiles the native code for arm64-v8a, armeabi-v7a, x86 and
x86_64. The unit tests of the whole repository run green: **160 tests, 0 failures** in 9 suites.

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

The parallel agents stopped working: the subagent sessions answer with **"The Token Plan usage limit
has been reached" (2067)**. That is the ceiling of the package, not a rate limit, it does not pass with
a retry. The work of the wave was therefore finished by the orchestrator in the same worktrees and with
the same rules (one branch per task, one commit per task, no commit of the local stubs). The reviews of
the tasks that were written by the orchestrator are still missing and have to be run once the plan
allows the subagents to work again.

Review debt: **T14, T16, T17, T19 and T24 were written without an independent reviewer.** T10, T11,
T12 and T15 were reviewed by a verifier agent and every finding of those reviews is closed.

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

## Open build-hygiene item

`kotlinx-coroutines-core` is used by the new engine code but reaches the classpath transitively through
`androidx.lifecycle:lifecycle-runtime-ktx`. The dependency should be declared explicitly in
`build.gradle`. It was left alone for now: the root `kotlinx-coroutines-core` module is not in the local
Gradle cache, so declaring it would need a network fetch on a throttled link. The item is picked up the next
time the orchestrator owns a build file change (T22 or T27).

## Wave 4

| ID | Task | Branch | State |
|---|---|---|---|
| T22 | integration-facilitator | `agent/T22` | in progress - the engines are registered and their candidates are merged into the strip; the local path must not change; the network engine is consulted only when it is allowed and only with a bounded wait |
| T14, T16 | review | - | independent review running |
| T17, T19 | review | - | REJECT on both; the findings are in the section below, the fixes are T17F and T19F |
| T19F | offline-guard fix | `agent/T19F` | merged into `constructor/main` as `d1f0683` - the refusal now happens in the transport layer, before the connection is opened |
| T17F | policy fix | `agent/T17F` | in progress - the policy parameters must reach the native code with the current behaviour as the default |
| T24 | review | - | independent review running; the rework `ca0ca87` (a live resolver, an installed package takes precedence over the built-in directory) is preserved on `agent/T24` and waits for the verdict |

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
