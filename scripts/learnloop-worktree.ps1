#requires -Version 5.1
# Run from the repository root. No network writes, credential or DB setup.
[CmdletBinding(SupportsShouldProcess)]
param(
    [Parameter(Mandatory)][ValidateRange(1,2147483647)][int]$Issue,
    [ValidateSet('Check','Create','Prepare','Verify')][string]$Action = 'Check',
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

function Test-MainMerge($Pr, $Base) {
    if ($Pr.state -ne 'MERGED' -or $Pr.baseRefName -cne 'main' -or !$Pr.mergeCommit -or
        $Pr.mergeCommit.oid -notmatch '^[0-9a-f]{40}$') { return $false }
    git merge-base --is-ancestor $Pr.mergeCommit.oid $Base
    return $LASTEXITCODE -eq 0
}

function Assert-Merged([int]$Number, $Base) {
    $dep = Get-GitHubJson issue view $Number --repo $repo --json 'state,stateReason,closedByPullRequestsReferences,comments'
    if ($dep.state -ne 'CLOSED' -or $dep.stateReason -ne 'COMPLETED') { throw "Blocked by #$Number (not completed)." }
    if ($VerifyM2Acceptance -and $Number -eq 70 -and @($dep.closedByPullRequestsReferences).Count -eq 0) {
        Assert-M2Acceptance $Base
        return
    }
    foreach ($ref in $dep.closedByPullRequestsReferences) {
        if ($ref.url -ne "https://github.com/$repo/pull/$($ref.number)") { continue }
        $pr = Get-GitHubJson pr view $ref.number --repo $repo --json 'state,baseRefName,mergeCommit'
        if (Test-MainMerge $pr $Base) { return }
    }
    # A "Refs" PR does not populate closing references. Use one explicit maintainer
    # record to locate the PR and independently check its identity and ancestry.
    if ($Number -ne 70 -and @($dep.closedByPullRequestsReferences).Count -eq 0) {
        $records = @(foreach ($comment in $dep.comments) {
            if ($comment.authorAssociation -in 'OWNER','MEMBER','COLLABORATOR' -and
                $comment.body -match '^\s*Merged via PR #([1-9][0-9]{0,8}) \(merge commit ([0-9a-f]{7,40})\)(?:\.|\s|$)') {
                [pscustomobject]@{ Pull = [int]$Matches[1]; Prefix = $Matches[2] }
            }
        })
        if ($records.Count -eq 1) {
            $record = $records[0]
            $pr = Get-GitHubJson pr view $record.Pull --repo $repo --json 'url,isCrossRepository,headRefName,state,baseRefName,mergeCommit'
            if ($pr.url -eq "https://github.com/$repo/pull/$($record.Pull)" -and $pr.isCrossRepository -eq $false -and
                $pr.headRefName -cmatch "^issue-$Number(-|$)" -and (Test-MainMerge $pr $Base) -and
                $pr.mergeCommit.oid -like "$($record.Prefix)*") {
                Write-Verbose "Verified #$Number via PR #$($record.Pull) at $($pr.mergeCommit.oid)."
                return
            }
        }
    }
    throw "No linked merge into the checked main baseline for #$Number. Review manually."
}

if ($Action -eq 'Create' -and !$Slot) { throw 'Create requires an allocated -Slot (1..5).' }
if ($Action -in 'Prepare','Verify' -and !$PlanHead) { throw "$Action requires the full approved -PlanHead." }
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
$detached = $Action -eq 'Prepare' -and !$branch
if ($Action -in 'Prepare','Verify') {
    if ((!$detached -and $branch -notmatch "^issue-$Issue(-|$)") -or $headSha -ne $PlanHead) { throw 'Wrong issue branch or stale plan HEAD.' }
    if (Git-Read status --porcelain) { throw 'Working tree changed. Reconcile before implementation.' }
    if ($detached) {
        $dirs = @(Git-Read rev-parse --path-format=absolute --git-dir --git-common-dir)
        if ($dirs.Count -ne 2 -or $dirs[0] -eq $dirs[1]) { throw 'Prepare requires a linked worktree for detached HEAD.' }
        if ($headSha -ne $base) { throw 'Detached HEAD must match latest main. Recreate from the current base.' }
    } else {
        git merge-base --is-ancestor $base HEAD
        if ($LASTEXITCODE -ne 0) { throw 'Current main is not an ancestor. Reconcile and re-plan.' }
    }
}
if ($Action -eq 'Create' -or $detached) {
    $created = $false
    if (@($ticket.assignees).Count -or @($ticket.closedByPullRequestsReferences).Count) { throw 'Existing assignment or linked PR; review manually.' }
    if ((Git-Read status --porcelain) -or ($trees -match $issuePattern) -or
        ($Action -eq 'Create' -and (Test-Path -LiteralPath $target))) {
        throw 'Dirty coordinator, existing issue worktree or occupied path.'
    }
    $branches = @(Git-Read for-each-ref '--format=%(refname:short)' refs/heads)
    if (($branches -match "^issue-$Issue(-|$)") -or (Git-Read ls-remote --heads origin "refs/heads/issue-$Issue" "refs/heads/issue-$Issue-*")) {
        throw 'Existing issue branch. Do not overwrite.'
    }
    if (($Action -eq 'Create' -and ($trees -match "^branch refs/heads/issue-\d+-slot-$Slot$")) -or
        @($trees -match '^branch refs/heads/issue-\d+').Count -ge 5) {
        throw 'Slot busy or local issue worktree limit reached.'
    }
}
if ($detached) {
    $newBranch = "issue-$Issue"
    if ($PSCmdlet.ShouldProcess($root, "Create $newBranch at detached HEAD $headSha")) {
        if ((Git-Read branch --show-current) -or (Git-Read rev-parse HEAD) -ne $PlanHead -or (Git-Read status --porcelain)) {
            throw 'Worktree changed during preparation. Re-check the plan.'
        }
        git switch -c $newBranch
        if ($LASTEXITCODE -ne 0) { throw 'Branch creation failed. Inspect the current worktree.' }
        $branch = Git-Read branch --show-current
        $trees = @(Git-Read worktree list --porcelain)
    }
}
if ($Action -eq 'Create') {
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
    Next = switch ($Action) {
        'Prepare' { 'Verify with the original PlanHead before any implementation.' }
        'Verify'  { 'Proceed only within the scope authorized for this session.' }
        default   { 'Check discussion, file ownership, environment allocation and session authorization separately.' }
    }
}
if ($Action -eq 'Create') {
    [pscustomobject]@{
        Created = $created; Path = $target; Branch = $newBranch
        Database = "learnloop_$Issue"; TestDatabase = "learnloop_${Issue}_test"
        Redis = $Slot; Backend = 18080 + $Slot; Web = 15170 + $Slot; H5 = 19000 + $Slot }
}
