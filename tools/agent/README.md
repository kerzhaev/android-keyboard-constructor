<!--
SPDX-License-Identifier: Apache-2.0

Keyboard Constructor project - additions to FUTO Keyboard.
The upstream FUTO Keyboard code in this repository is licensed under the
FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
and are licensed under Apache-2.0.
-->
# Parallel agent worktree

One task = one worktree = one branch. Rules are in
`04-parallel-work-plan.md` (workspace root) and in the prompts themselves.

```powershell
# create
& tools/agent/wt.ps1 -Task T10
# list
git worktree list
# remove when merged
& tools/agent/wt.ps1 -Task T10 -Remove
```

Branching: `constructor/main` is the integration branch; agent branches are `agent/<ID>`.
Never commit into `constructor/main` or `master` from an agent.

Worktrees live outside the repository, next to it: `<repo parent>/wt/<ID>`.

The `libs` submodule is required for the build (`libs/rime-release.aar`,
`libs/futo-swipe-release.aar`). Until it is present, agents cannot compile and must
report `BLOCKED` for the verification step only.