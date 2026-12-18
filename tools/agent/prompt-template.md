<!--
SPDX-License-Identifier: Apache-2.0

Keyboard Constructor project - additions to FUTO Keyboard.
The upstream FUTO Keyboard code in this repository is licensed under the
FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
and are licensed under Apache-2.0.
-->
# Prompt template for a parallel task agent

Fill in the placeholders. The agent sees only this prompt plus the worktree.

```
You are working in a fork of the FUTO keyboard. Task: <ID> <TITLE>.

Your working copy (the ONLY place you may write): <WORKTREE_PATH>
Branch: agent/<ID>. Never commit to constructor/main or master.

FROZEN CONTRACTS (do not change their signatures):
<CONTRACT_EXCERPT>

FILES YOU OWN (create/modify only these):
<FILE_LIST>

FORBIDDEN:
- editing any file outside your list;
- changing gradle/CMake/dependency versions;
- git stash / checkout / reset --hard on anything but your own branch;
- touching other worktrees;
- inventing new public APIs outside the contract (describe them in the report instead).

ACCEPTANCE CRITERIA:
<CRITERIA>

VERIFICATION (run it, paste the real output into the report):
<COMMAND>

REPORT FORMAT:
## Task <ID> result
- Status: DONE | PARTIAL | BLOCKED
- Files: <path> (<lines changed>)
- Verification: <command> -> <result>
- Not done: <item> (reason)
- Needed in files you do not own: <path> -> <what exactly>
- Risks: <...>

Do not fabricate command output. If the build cannot run in this environment, say so explicitly
and mark the status accordingly.
```