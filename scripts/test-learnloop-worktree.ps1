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
    throw "Expected stop at line $($MyInvocation.ScriptLineNumber): $Message"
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
    if ($args[0] -eq 'merge-base' -and $args[2] -eq '203835fef51320ffad44173ab910b48442571304') {
        # Substitute the fixture's acceptance commit, still checking real ancestry.
        $args[2] = $fixture.archive
    }
    & $gitExe @args
}
function gh {
    $global:LASTEXITCODE = 0
    if ($fixture.offline) { $global:LASTEXITCODE = 1; return }
    if ($args[0] -eq 'api' -and $args[1] -eq 'repos/ska1lab/learnloop/issues/70/sub_issues?per_page=100') {
        return ConvertTo-Json -InputObject $fixture.m2 -Compress
    }
    $n = [int]$args[2]
    if ($args[0] -eq 'pr') {
        $row = @{state=$fixture.prState;baseRefName=$fixture.base;mergeCommit=@{oid=$fixture.sha}
            headRefName=$fixture.head;isCrossRepository=$fixture.fork;url="https://github.com/ska1lab/learnloop/pull/$n"}
    } elseif ($n -eq 20 -or $n -eq 21) {
        $row = @{number=$n;state='OPEN';blockedBy=@{nodes=$fixture.nodes;totalCount=$fixture.count};body=$fixture.body
            subIssues=@{totalCount=$fixture.children};assignees=$fixture.owners;closedByPullRequestsReferences=@()}
    } elseif ($n -eq 70) {
        $row = @{state='CLOSED';stateReason='COMPLETED';closedByPullRequestsReferences=@();comments=@()}
        if ($fixture.open -eq 70) { $row.state = 'OPEN' }
    } elseif ($n -eq 10 -or $n -eq 11) {
        $row = @{state='CLOSED';stateReason='COMPLETED';closedByPullRequestsReferences=@(@{number=32;url='https://github.com/ska1lab/learnloop/pull/32'})}
        if ($n -eq 11 -and $fixture.manual) {
            $row.closedByPullRequestsReferences = @()
            $row.comments = $fixture.notes
        }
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
    $fixture = @{offline=$false;prState='MERGED';children=0;owners=@();base='main';head='issue-11-slot-2';fork=$false;manual=$false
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
    $fixture.body = 'Blocked by: #70'
    Expect-Stop 'No linked merge' { & $entry -Issue 20 -VerifyM2Acceptance }
    $fixture.archive = $fixture.sha
    $fixture.sha = $baseline
    Expect-Stop 'M2 acceptance commit' { & $entry -Issue 20 -VerifyM2Acceptance }
    $fixture.archive = $baseline
    $fixture.m2 = @(71..82 | ForEach-Object {
        @{number=$_;html_url="https://github.com/ska1lab/learnloop/issues/$_";state='closed';state_reason='completed'}
    })
    Expect-Stop 'No linked merge' { & $entry -Issue 20 }
    $fixture.open = 70
    Expect-Stop 'Blocked by #70' { & $entry -Issue 20 -VerifyM2Acceptance }
    $fixture.open = 0
    $fixture.m2[0].state_reason = 'not_planned'
    Expect-Stop 'M2' { & $entry -Issue 20 -VerifyM2Acceptance }
    $fixture.m2[0].state_reason = 'completed'
    $result = & $entry -Issue 20 -VerifyM2Acceptance
    Assert-True ($result.Dependencies -eq '10,70') 'verified M2 archive plus ordinary blocker'
    $fixture.m2 = $fixture.m2[0..10]
    Expect-Stop 'M2' { & $entry -Issue 20 -VerifyM2Acceptance }
    $fixture.body = 'Blocked by: #10, #11'
    $check = & $entry -Issue 20
    Assert-True ($check.Dependencies -eq '10,11') 'combined blockers'
    # Manual closure after a Refs PR. The comment supplies a candidate, never proof by itself.
    $fixture.manual = $true
    $note = @{authorAssociation='OWNER';body="Merged via PR #33 (merge commit $($baseline.Substring(0,7))). Tests passed."}
    $fixture.notes = @($note)
    $check = & $entry -Issue 20
    Assert-True ($check.Dependencies -eq '10,11') 'verified manually closed dependency'
    $note.authorAssociation = 'NONE'
    Expect-Stop 'No linked merge' { & $entry -Issue 20 }
    $note.authorAssociation = 'OWNER'
    $fixture.head = 'issue-110'
    Expect-Stop 'No linked merge' { & $entry -Issue 20 }
    $fixture.head = 'issue-11'
    $fixture.fork = $true
    Expect-Stop 'No linked merge' { & $entry -Issue 20 }
    $fixture.fork = $false
    $fixture.notes = @($note,$note)
    Expect-Stop 'No linked merge' { & $entry -Issue 20 }
    $newHead = git rev-parse other
    $fixture.notes = @(@{authorAssociation='OWNER';body="Merged via PR #33 (merge commit $newHead)."})
    Expect-Stop 'No linked merge' { & $entry -Issue 20 }
    $fixture.manual = $false
    Expect-Stop 'requires the full' { & $entry -Issue 20 -Action Verify }
    Expect-Stop 'Wrong issue' { & $entry -Issue 20 -Action Verify -PlanHead $baseline }
    Expect-Stop 'Wrong issue' { & $entry -Issue 21 -Action Prepare -PlanHead $newHead }
    git switch -q --detach $baseline
    Expect-Stop 'linked worktree' { & $entry -Issue 21 -Action Prepare -PlanHead $baseline }
    git switch -q other
    & $entry -Issue 20 -Action Create -Slot 1 -WhatIf | Out-Null
    Assert-True (!(Test-Path ../learnloop-20)) 'preview is read-only'
    $result = & $entry -Issue 20 -Action Create -Slot 1
    Assert-True ($result[-1].Backend -eq 18081 -and $result[-1].TestDatabase -eq 'learnloop_20_test') 'resource plan'
    Expect-Stop 'occupied path' { & $entry -Issue 20 -Action Create -Slot 2 }
    Expect-Stop 'Slot busy' { & $entry -Issue 21 -Action Create -Slot 1 }
    git worktree add -q --detach '../OpenCode tree' $newHead
    if ($LASTEXITCODE) { throw 'Could not simulate OpenCode worktree.' }
    Push-Location '../OpenCode tree'
    try {
        Expect-Stop 'latest main' { & $entry -Issue 21 -Action Prepare -PlanHead $newHead }
        git switch -q --detach $baseline
        Expect-Stop 'stale plan' { & $entry -Issue 21 -Action Prepare -PlanHead $newHead }
        Expect-Stop 'existing issue worktree' { & $entry -Issue 20 -Action Prepare -PlanHead $baseline }
        $fixture.owners = @(@{login='worker'})
        Expect-Stop 'Existing assignment' { & $entry -Issue 21 -Action Prepare -PlanHead $baseline }
        $fixture.owners = @()
        $fixture.open = 11
        Expect-Stop 'Blocked by #11' { & $entry -Issue 21 -Action Prepare -PlanHead $baseline }
        $fixture.open = 0
        & $entry -Issue 21 -Action Prepare -PlanHead $baseline -WhatIf | Out-Null
        Assert-True (!(git branch --show-current) -and !(git branch --list 'issue-21')) 'preview leaves HEAD detached'
        $fixture.manual = $true
        $fixture.notes = @($note)
        $prepared = & $entry -Issue 21 -Action Prepare -PlanHead $baseline
        Assert-True ($prepared.CurrentBranch -eq 'issue-21' -and (git rev-parse HEAD) -eq $baseline) 'prepared at original HEAD'
        $again = & $entry -Issue 21 -Action Prepare -PlanHead $baseline
        Assert-True ($again.CurrentBranch -eq 'issue-21') 'idempotent preparation'
        $checked = & $entry -Issue 21 -Action Verify -PlanHead $baseline
        Assert-True ($checked.CurrentBranch -eq 'issue-21') 'verify on native worktree'
        git switch -q --detach $baseline
        Expect-Stop 'Existing issue branch' { & $entry -Issue 21 -Action Prepare -PlanHead $baseline }
        New-Item -ItemType File -Path local.txt | Out-Null
        Expect-Stop 'Working tree changed' { & $entry -Issue 21 -Action Prepare -PlanHead $baseline }
        Assert-True (!(git branch --show-current) -and (Test-Path local.txt)) 'preserve dirty detached worktree'
    } finally {
        Pop-Location
    }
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
