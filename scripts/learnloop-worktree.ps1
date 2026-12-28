#requires -Version 5.1
# Run from the repository root. No network writes, credential or DB setup.
[CmdletBinding(SupportsShouldProcess)]
param(
    [Parameter(Mandatory)][ValidateRange(1,2147483647)][int]$Issue,
    [ValidateSet('Check','Create','Verify')][string]$Action = 'Check',
    [ValidateRange(1,5)][int]$Slot,
    [ValidatePattern('^[a-fA-F0-9]{40}$')][string]$PlanHead,
    [switch]$VerifyM2Acceptance
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$repo = 'ska1lab/learnloop'

function Git-Read {
    $value = & git @args
    if ($LASTEXITCODE -ne 0) { throw 'Git check failed. Verify repository, refs and network.' }
    $value
}

function Get-GitHubJson {
    # gh emits UTF-8 even in a Windows PowerShell 5.1 console using a legacy code page.
    $previous = [Console]::OutputEncoding
    try {
        [Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
        $value = & gh @args
        if ($LASTEXITCODE -ne 0 -or !$value) { throw 'GitHub check failed. Verify gh version, login and permissions.' }
        try { ($value -join [Environment]::NewLine) | ConvertFrom-Json }
        catch { throw 'Invalid GitHub JSON. No dependency decision made.' }
    } finally {
        [Console]::OutputEncoding = $previous
    }
}

function Get-Blockers($Ticket) {
    if ($Ticket.blockedBy.totalCount -ne @($Ticket.blockedBy.nodes).Count) {
        throw 'Truncated dependency list. Check all pages before dispatch.'
    }
    foreach ($item in $Ticket.blockedBy.nodes) {
        if ($item.url -ne "https://github.com/$repo/issues/$($item.number)") { throw 'Unexpected blocker repository.' }
        [int]$item.number
    }
    foreach ($line in ($Ticket.body -split '\r?\n')) {
        if ($line -notmatch '(?i)Blocked\s+by\b') { continue }
        if ($line -notmatch '^\s*Blocked\s+by\s*:\s*(#\d+(?:\s*[, \u3001]\s*#\d+)*)\s*$') {
            throw 'Ambiguous dependency. Use Blocked by: #123, #456 on one line.'
        }
        foreach ($match in [regex]::Matches($Matches[1], '#(\d+)')) { [int]$match.Groups[1].Value }
    }
}

function Assert-M2Acceptance($Base) {
    # Parent #70 was closed after the #82 acceptance commit on main, without a closing PR.
    $archive = '203835fef51320ffad44173ab910b48442571304'
    git merge-base --is-ancestor $archive $Base
    if ($LASTEXITCODE -ne 0) { throw 'M2 acceptance commit is absent from the checked main baseline.' }
    # PowerShell 5.1 emits a single array object from ConvertFrom-Json.
    $children = Get-GitHubJson api "repos/$repo/issues/70/sub_issues?per_page=100"
    if (@($children).Count -ne 12) { throw 'Unexpected M2 child count.' }
    foreach ($number in 71..82) {
        $match = @($children | Where-Object { $_.html_url -eq "https://github.com/$repo/issues/$number" })
        if ($match.Count -ne 1 -or $match[0].state -ne 'closed' -or $match[0].state_reason -ne 'completed') {
            throw "M2 child #$number is missing or not completed."
        }
    }
}

function Assert-Merged([int]$Number, $Base) {
    $dep = Get-GitHubJson issue view $Number --repo $repo --json 'state,stateReason,closedByPullRequestsReferences'
    if ($dep.state -ne 'CLOSED' -or $dep.stateReason -ne 'COMPLETED') { throw "Blocked by #$Number (not completed)." }
    if ($VerifyM2Acceptance -and $Number -eq 70 -and @($dep.closedByPullRequestsReferences).Count -eq 0) {
        Assert-M2Acceptance $Base
        return
    }
    foreach ($ref in $dep.closedByPullRequestsReferences) {
        if ($ref.url -ne "https://github.com/$repo/pull/$($ref.number)") { continue }
        $pr = Get-GitHubJson pr view $ref.number --repo $repo --json 'state,baseRefName,mergeCommit'
        if ($pr.state -eq 'MERGED' -and $pr.baseRefName -eq 'main' -and $pr.mergeCommit -and $pr.mergeCommit.oid -match '^[0-9a-f]{40}$') {
            git merge-base --is-ancestor $pr.mergeCommit.oid $Base
            if ($LASTEXITCODE -eq 0) { return }
        }
    }
    throw "No linked merge into the checked main baseline for #$Number. Review manually."
}

if ($Action -eq 'Create' -and !$Slot) { throw 'Create requires an allocated -Slot (1..5).' }
if ($Action -eq 'Verify' -and !$PlanHead) { throw 'Verify requires the full approved -PlanHead.' }
$root = (Resolve-Path (Git-Read rev-parse --show-toplevel)).Path
if ($root -ne (Get-Location).Path) { throw 'Run from the worktree root.' }
$origin = Git-Read remote get-url origin
if ($origin -notmatch '^(https://github\.com/|git@github\.com:|ssh://git@github\.com/)ska1lab/learnloop(\.git)?/?$') {
    throw 'Expected origin ska1lab/learnloop.'
}
$base = Git-Read rev-parse --verify refs/remotes/origin/main
$live = Git-Read ls-remote --exit-code origin refs/heads/main
if (($live -split '\s+')[0] -ne $base) { throw 'Stale origin/main. Ask the coordinator to run git fetch origin main.' }
$ticket = Get-GitHubJson issue view $Issue --repo $repo --json 'number,state,body,blockedBy,subIssues,assignees,closedByPullRequestsReferences'
if ($ticket.number -ne $Issue -or $ticket.state -ne 'OPEN' -or $ticket.subIssues.totalCount -ne 0) {
    throw 'Expected an open, single delivery issue, not a parent specification.'
}
$deps = @(Get-Blockers $ticket | Sort-Object -Unique)
foreach ($number in $deps) { Assert-Merged $number $base }
$headSha = Git-Read rev-parse HEAD
$branch = Git-Read branch --show-current
$trees = @(Git-Read worktree list --porcelain)
$issuePattern = "^branch refs/heads/issue-$Issue(-|$)"
$target = Join-Path (Split-Path $root -Parent) "learnloop-$Issue"
if ($Action -eq 'Verify') {
    if ($branch -notmatch "^issue-$Issue(-|$)" -or $headSha -ne $PlanHead) { throw 'Wrong issue branch or stale plan HEAD.' }
    if (Git-Read status --porcelain) { throw 'Working tree changed. Reconcile before implementation.' }
    git merge-base --is-ancestor $base HEAD
    if ($LASTEXITCODE -ne 0) { throw 'Current main is not an ancestor. Reconcile and re-plan.' }
}
if ($Action -eq 'Create') {
    $created = $false
    if (@($ticket.assignees).Count -or @($ticket.closedByPullRequestsReferences).Count) { throw 'Existing assignment or linked PR; review manually.' }
    if ((Git-Read status --porcelain) -or ($trees -match $issuePattern) -or (Test-Path -LiteralPath $target)) {
        throw 'Dirty coordinator, existing issue worktree or occupied path.'
    }
    $branches = @(Git-Read for-each-ref '--format=%(refname:short)' refs/heads)
    if (($branches -match "^issue-$Issue(-|$)") -or (Git-Read ls-remote --heads origin "refs/heads/issue-$Issue" "refs/heads/issue-$Issue-*")) {
        throw 'Existing issue branch. Do not overwrite.'
    }
    if (($trees -match "^branch refs/heads/issue-\d+-slot-$Slot$") -or @($trees -match '^branch refs/heads/issue-\d+').Count -ge 5) {
        throw 'Slot busy or local issue worktree limit reached.'
    }
    $newBranch = "issue-$Issue-slot-$Slot"
    if ($PSCmdlet.ShouldProcess($target, "Create $newBranch at $base")) {
        git worktree add -b $newBranch $target $base
        if ($LASTEXITCODE -ne 0) { throw 'Worktree creation failed; inspect git worktree list.' }
        $created = $true
    }
}
[pscustomobject]@{
    Action = $Action; Issue = $Issue; Dependencies = $deps -join ','; Main = $base
    CurrentBranch = $branch; CurrentHead = $headSha
    Assignees = @($ticket.assignees | ForEach-Object { $_.login }) -join ','
    LinkedPRs = @($ticket.closedByPullRequestsReferences | ForEach-Object { $_.number }) -join ','
    ExistingTrees = ($trees -match $issuePattern) -join ','
    Next = 'Check discussion, file ownership, environment allocation and human approval separately.'
}
if ($Action -eq 'Create') {
    [pscustomobject]@{
        Created = $created; Path = $target; Branch = $newBranch
        Database = "learnloop_$Issue"; TestDatabase = "learnloop_${Issue}_test"
        Redis = $Slot; Backend = 18080 + $Slot; Web = 15170 + $Slot; H5 = 19000 + $Slot }
}
