# Wave status

Live status of the constructor project. Updated at every wave boundary by the orchestrator.

## Gate P0

| ID | Task | State |
|---|---|---|
| T00 | fork-scaffold (README modification notice, NOTICE license split, .gitignore) | done, committed in `ce76cf5` |
| T01 | build-baseline (submodules, first green build, measured numbers) | **done** - `libs/` populated and verified by blob SHA; `assembleUnstableDebug` green in 8m 16s, APK 51 249 931 bytes (see `docs/build/baseline.md`) |
| T02 | worktree-harness (`tools/agent/**`) | done, committed in `ce76cf5` |
| T03 | contracts-freeze (`latin/engine/**`, `docs/parallel/contracts.md`) | done, committed in `ce76cf5` |

## Compile status

`:compileUnstableDebugKotlin` is green (BUILD SUCCESSFUL) with three temporary upstream stubs in the
working tree: `SwipeDecoderDictionary.kt` (no `scoringPath`), `EmojiAction.kt` and `ModelPaths.kt` (raw
resource placeholders). These three files are not committed and must not be merged from an agent branch.
They are hidden from git with `update-index --skip-worktree` in the fork and in every worktree, so an
accidental `git commit -a` cannot pick them up. **The flag must be cleared before T24**, which legitimately
edits `xlm/ModelPaths.kt`.

The exact upstream swipe AAR is unreachable from this machine (`gitlab.futo.org` throttles to ~600 B/s and
drops the connection after ~15 KB). The local `libs/` uses a community build of `futo-swipe-release.aar`
without `scoringPath`; the other 8 of 9 files match the upstream pin `87d9a2d` byte for byte by git
blob SHA. This is an environment deviation, not a fork change: the fork still pins the submodule at
`87d9a2d` and pulls the real AAR on its own once the network allows it.

## Wave 1

| ID | Task | Branch | State |
|---|---|---|---|
| T10 | local-dict-engine | `agent/T10` | **merged** - `d6db549` + `8c07651` + `f7bc35d`, 19 unit tests, 0 failures. Review ACCEPT WITH NOTES, all findings fixed in `f7bc35d` |
| T11 | local-lm-engine | `agent/T11` | **merged** - `394bde7` + `5646f4c`, 8 unit tests. Review ACCEPT WITH NOTES; follow-up pending on the two contract decisions (coordinates, score scale) |
| T12 | provider-http | `agent/T12` | review ACCEPT WITH NOTES with 4 major findings; follow-up in progress |
| T15 | package-manifest | `agent/T15` | **merged** - `22d9994`, 18 unit tests. Review ACCEPT WITH NOTES, no blockers |

Merged into `constructor/main`: T15 (`0371d01`), T10 (`39bab5f`), T11 (`5458a12`).

### Known functional gap in the merged local LM engine

The native language model returns **no candidates at all** for a non-empty typed word when the composed
data carries no pointer coordinates: `org_futo_inputmethod_latin_xlm_LanguageModel.cpp` builds its spatial
mixes from the coordinate arrays, and with an empty buffer it falls through to
`mixes.empty() && !partialWordString.empty()` and returns empty. `SuggestRequest` does not carry
coordinates, so this is a contract-level gap, not an engine bug.

Two owner decisions are needed before T14 and T22 (details in `04-parallel-work-plan.md` §3.1):

1. how coordinates reach the engines - extend the frozen `SuggestRequest`, or inject a `ComposedData`
   provider from the integration layer (T22), or defer to wave 3;
2. the score scale - normalize every engine to 0..1 at its boundary, or normalize inside the fusion layer
   (T14). The local LM scores around 1e5-6e5 while dictionary candidates are around 1e2, so without a
   decision the LM wins every merge.

## Priority scenario

First working scenario (owner decision, 2026-12-17): **a model package installs and the keyboard
gives suggestions with it**. The critical path is `T15 -> T16 -> T24`.

| ID | Task | Branch | State |
|---|---|---|---|
| T15 | package-manifest | `agent/T15` | merged |
| T16 | package-downloader | `agent/T16` | running |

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

## Open build-hygiene item

`kotlinx-coroutines-core` is used by the new engine code but reaches the classpath transitively through
`androidx.lifecycle:lifecycle-runtime-ktx`. The dependency should be declared explicitly in
`build.gradle`. It was left alone for now: the root `kotlinx-coroutines-core` module is not in the local
Gradle cache, so declaring it would need a network fetch on a throttled link. The item is picked up the next
time the orchestrator owns a build file change (T22 or T27).
