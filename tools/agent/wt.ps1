<#
SPDX-License-Identifier: Apache-2.0

Keyboard Constructor project - additions to FUTO Keyboard.
The upstream FUTO Keyboard code in this repository is licensed under the
FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
and are licensed under Apache-2.0.
#>
<#
.SYNOPSIS
    Worktree helper for parallel agent tasks.
.DESCRIPTION
    Creates one git worktree per task so that parallel agents never share a working tree.
    Usage:
      wt.ps1 -Task T10                 # create worktree ../wt/T10 on branch agent/T10
      wt.ps1 -Task T10 -Remove         # remove it
.PARAMETER Task
    Task id, e.g. T10.
.PARAMETER Branch
    Branch name (default: agent/<Task>).
.PARAMETER Repo
    Path to the repository (default: two levels up from this script).
.PARAMETER WorktreeRoot
    Where worktrees are created (default: <repo parent>/wt).
#>
param(
    [Parameter(Mandatory = $true)][string]$Task,
    [string]$Branch,
    [string]$Repo,
    [string]$WorktreeRoot,
    [switch]$Remove
)

$ErrorActionPreference = "Stop"
if (-not $Repo) { $Repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path }
if (-not $WorktreeRoot) { $WorktreeRoot = Join-Path (Split-Path $Repo -Parent) "wt" }
if (-not $Branch) { $Branch = "agent/$Task" }
$wt = Join-Path $WorktreeRoot $Task

if ($Remove) {
    if (Test-Path $wt) {
        git -C $Repo worktree remove --force $wt
        git -C $Repo branch -D $Branch
        Write-Host "REMOVED $wt"
    } else {
        Write-Host "NOT FOUND $wt"
    }
    exit 0
}

if (Test-Path $wt) {
    Write-Host "EXISTS $wt BRANCH $Branch"
    exit 0
}

New-Item -ItemType Directory -Force -Path $WorktreeRoot | Out-Null
git -C $Repo worktree add -b $Branch $wt constructor/main
if ($LASTEXITCODE -ne 0) { Write-Error "worktree add failed"; exit 1 }
Write-Host "WORKTREE $wt BRANCH $Branch"