# Wave status

Live status of the constructor project. Updated at every wave boundary by the orchestrator.

## Gate P0

| ID | Task | State |
|---|---|---|
| T00 | fork-scaffold (README modification notice, NOTICE license split, .gitignore) | done, committed in `ce76cf5` |
| T01 | build-baseline (submodules, first green build, measured numbers) | **partial** - `libs/` populated and verified by blob SHA, no successful build yet |
| T02 | worktree-harness (`tools/agent/**`) | done, committed in `ce76cf5` |
| T03 | contracts-freeze (`latin/engine/**`, `docs/parallel/contracts.md`) | done, committed in `ce76cf5` |

## Wave 1

| ID | Task | Branch | Worktree | State |
|---|---|---|---|---|
| T10 | local-dict-engine | `agent/T10` | `fork/wt/T10` | running |
| T11 | local-lm-engine | `agent/T11` | `fork/wt/T11` | running |
| T12 | provider-http | `agent/T12` | `fork/wt/T12` | running |

Merged into `constructor/main`: none yet.
## Decisions

| Date | Decision |
|---|---|
| 2026-12-17 | Keep the current name: repository `android-keyboard`, application id `org.futo.inputmethod.latin`, no public repository is created. The README modification notice and the NOTICE license split satisfy the FUTO Source First requirement to mark modified copies. |
