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
The exact upstream swipe AAR is downloading in the background.

## Wave 1

| ID | Task | Branch | Worktree | State |
|---|---|---|---|---|
| T10 | local-dict-engine | `agent/T10` | `fork/wt/T10` | **done** - commit `d6db549`, 8 unit tests; review ACCEPT WITH NOTES, follow-up fix pending (zero-handle guard, CancellationException) |
| T11 | local-lm-engine | `agent/T11` | `fork/wt/T11` | **done** - commit `394bde7`, 7 unit tests; follow-up fix pending (zero-handle guard) |
| T12 | provider-http | `agent/T12` | `fork/wt/T12` | running |
| T15 | package-manifest | `agent/T15` | `fork/wt/T15` | **done** - commit `22d9994`, 3 files, 18 unit tests passed |
| T12 | provider-http | `agent/T12` | `fork/wt/T12` | running |

Merged into `constructor/main`: none yet.

## Priority scenario

First working scenario (owner decision, 2026-12-17): **a model package installs and the keyboard
gives suggestions with it**. The critical path is `T15 -> T16 -> T24`.

| ID | Task | Branch | Worktree | State |
|---|---|---|---|---|
| T15 | package-manifest | `agent/T15` | `fork/wt/T15` | running |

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
| 6 | T26, T27 (sequential) |
## Decisions

| Date | Decision |
|---|---|
| 2026-12-17 | The bundled llama.cpp backend question is deferred. The task catalog stays BYOK-only, with no server workstream added. The question returns before T15/T16/T18, where the model catalog is designed; at that point a bundled backend is added as its own task stream. |
| 2026-12-17 | Three capabilities are added to the plan as tasks T28-T33: LLM rewriting of the composed text (T28/T29), selectable ASR model for voice input, including a server mode (T30/T31), and speech synthesis with a selectable engine (T32/T33). They are scheduled in waves 6-7, after the priority scenario, so they do not delay it. |
| 2026-12-17 | The model catalog hosting question is deferred as well. T15/T16/T18 are designed to support both a built-in package list and installation from a user-supplied URL, so no infrastructure is required from our side. |
| 2026-12-17 | Keep the current name: repository `android-keyboard`, application id `org.futo.inputmethod.latin`, no public repository is created. The README modification notice and the NOTICE license split satisfy the FUTO Source First requirement to mark modified copies. |
