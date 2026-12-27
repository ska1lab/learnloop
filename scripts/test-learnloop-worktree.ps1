#requires -Version 5.1
# Offline: real throwaway Git repository, local remote, synthetic gh responses.
$ErrorActionPreference = 'Stop'
$entry = Join-Path $PSScriptRoot 'learnloop-worktree.ps1'
$sandbox = Join-Path ([IO.Path]::GetTempPath()) ('learnloop test ' + [guid]::NewGuid())
$gitExe = (Get-Command git -CommandType Application | Select-Object -First 1).Source
if ($env:GIT_DIR -or $env:GIT_WORK_TREE -or $env:GIT_INDEX_FILE -or $env:GIT_COMMON_DIR) {
    throw 'Run outside git hooks, without Git directory overrides.'
}
$script:checks = 0
function Expect-Stop($Message, [scriptblock]$Call) {
    try { & $Call | Out-Null } catch {
        if ($_.Exception.Message -notlike "*$Message*") { throw }
        $script:checks++
        return
    }
    throw "Expected stop: $Message"
}
function Assert-True($Value, $Label) {
    if (!$Value) { throw "Failed: $Label" }
    $script:checks++
}
function git {
    if ($args[0] -eq 'remote' -and $args[1] -eq 'get-url') {
        $global:LASTEXITCODE = 0
        return 'https://github.com/ska1lab/learnloop.git'
    }
    & $gitExe @args
}
function gh {
    $global:LASTEXITCODE = 0
    $n = [int]$args[2]
    if ($fixture.offline) { $global:LASTEXITCODE = 1; return }
    if ($args[0] -eq 'pr') {
        $row = @{state=$fixture.prState;baseRefName='main';mergeCommit=@{oid=$fixture.sha}}
    } elseif ($n -eq 20 -or $n -eq 21) {
        $row = @{number=$n;state='OPEN';blockedBy=@{nodes=$fixture.nodes;totalCount=$fixture.count};body=$fixture.body
            subIssues=@{totalCount=$fixture.children};assignees=$fixture.owners;closedByPullRequestsReferences=@()}
    } elseif ($n -eq 10 -or $n -eq 11) {
        $row = @{state='CLOSED';stateReason='COMPLETED';closedByPullRequestsReferences=@(@{number=32;url='https://github.com/ska1lab/learnloop/pull/32'})}
        if ($n -eq $fixture.open) { $row.state = 'OPEN' }
    } else { throw 'Unknown fixture.' }
    $row | ConvertTo-Json -Depth 6 -Compress
}

New-Item -ItemType Directory -Path $sandbox | Out-Null
Push-Location $sandbox
try {
    git init -q -b main repo
    if ($LASTEXITCODE -ne 0 -or !(Test-Path ./repo/.git)) { throw 'Could not create test repository.' }
    Set-Location repo
    git -c user.name=Fixture -c user.email=test@example.invalid -c commit.gpgsign=false commit -q --allow-empty -m 'repo: fixture'
    $baseline = git rev-parse HEAD
    git remote add origin .
    git update-ref refs/remotes/origin/main $baseline
    $fixture = @{offline=$false;prState='MERGED';children=0;owners=@()
        nodes=@(@{number=10;url='https://github.com/ska1lab/learnloop/issues/10'});count=1
        body="Part of #1`nBlocked by: #10, #11";open=10;sha=$baseline}
    Expect-Stop 'Blocked by #10' { & $entry -Issue 20 -Action Create -Slot 1 }
    $fixture.open = 11
    Expect-Stop 'Blocked by #11' { & $entry -Issue 20 }
    $fixture.open = 0
    $fixture.offline = $true
    Expect-Stop 'GitHub check failed' { & $entry -Issue 20 -Action Create -Slot 1 }
    $fixture.offline = $false
    $fixture.children = 1
    Expect-Stop 'parent specification' { & $entry -Issue 20 }
    $fixture.children = 0
    $fixture.prState = 'OPEN'
    Expect-Stop 'No linked merge' { & $entry -Issue 20 }
    $fixture.prState = 'MERGED'
    $fixture.owners = @(@{login='worker'})
    Expect-Stop 'Existing assignment' { & $entry -Issue 20 -Action Create -Slot 1 }
    $fixture.owners = @()
    $fixture.count = 2
    Expect-Stop 'Truncated' { & $entry -Issue 20 }
    $fixture.count = 1
    $fixture.body = 'Blocked by: unknown'
    Expect-Stop 'Ambiguous' { & $entry -Issue 20 }
    $fixture.body = 'Blocked by: #10, #11'
    git -c user.name=Fixture -c user.email=test@example.invalid -c commit.gpgsign=false commit -q --allow-empty -m 'repo: new head'
    Expect-Stop 'Stale origin/main' { & $entry -Issue 20 }
    $fixture.sha = git rev-parse HEAD
    git branch other
    git switch -q other
    git branch -f main $baseline
    Expect-Stop 'No linked merge' { & $entry -Issue 20 }
    $fixture.sha = $baseline
    $check = & $entry -Issue 20
    Assert-True ($check.Dependencies -eq '10,11') 'combined blockers'
    Expect-Stop 'requires the full' { & $entry -Issue 20 -Action Verify }
    Expect-Stop 'Wrong issue' { & $entry -Issue 20 -Action Verify -PlanHead $baseline }
    & $entry -Issue 20 -Action Create -Slot 1 -WhatIf | Out-Null
    Assert-True (!(Test-Path ../learnloop-20)) 'preview is read-only'
    $result = & $entry -Issue 20 -Action Create -Slot 1
    Assert-True ($result[-1].Backend -eq 18081 -and $result[-1].TestDatabase -eq 'learnloop_20_test') 'resource plan'
    Expect-Stop 'occupied path' { & $entry -Issue 20 -Action Create -Slot 2 }
    Expect-Stop 'Slot busy' { & $entry -Issue 21 -Action Create -Slot 1 }
    Set-Location ../learnloop-20
    $verify = & $entry -Issue 20 -Action Verify -PlanHead $baseline
    Assert-True ($verify.CurrentBranch -eq 'issue-20-slot-1') 'correct planned branch'
    Expect-Stop 'stale plan' { & $entry -Issue 20 -Action Verify -PlanHead ('1' * 40) }
    New-Item -ItemType File -Path local.txt | Out-Null
    Expect-Stop 'Working tree changed' { & $entry -Issue 20 -Action Verify -PlanHead $baseline }
    "Passed $script:checks worktree checks."
} finally {
    Pop-Location
    Remove-Item -LiteralPath $sandbox -Recurse -Force
}
