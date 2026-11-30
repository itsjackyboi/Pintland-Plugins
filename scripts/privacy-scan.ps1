<#
.SYNOPSIS
  Privacy and security gate for this public repo. Run it before every commit and push.

.DESCRIPTION
  Scans files for anything that must never be published:
    * terms from the LOCAL, gitignored .privacy-denylist.txt (real names, handles, server details)
    * generic patterns: IPv4 addresses, UUIDs, private keys, Windows user paths, webhooks, API tokens
    * risky files: fonts/audio (third-party), jars other than the Gradle wrapper, files over 5 MB,
      server data files (usercache, ops, whitelist, server.properties)

  Denylist format (one term per line, case-insensitive):
      term        -> FAIL on any substring match
      ?term       -> REVIEW only, matched as a whole word (short names that are also common words)
      # comment   -> ignored

  Exit code 1 if any FAIL hit is found, otherwise 0. REVIEW hits are printed but never fail.

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File scripts/privacy-scan.ps1          # staged files
  powershell -ExecutionPolicy Bypass -File scripts/privacy-scan.ps1 -All     # every tracked + unignored file
#>
param(
    [switch]$All
)

$ErrorActionPreference = 'Stop'
$root = (git rev-parse --show-toplevel).Trim()
Set-Location $root

# ---------------------------------------------------------------- files to scan
if ($All) {
    $files = @(git ls-files --cached --others --exclude-standard)
} else {
    $files = @(git diff --cached --name-only --diff-filter=ACMR)
}
$files = $files | Where-Object { $_ -and (Test-Path -LiteralPath $_ -PathType Leaf) }

# ---------------------------------------------------------------- denylist
$failTerms = @()
$reviewTerms = @()
$denyPath = Join-Path $root '.privacy-denylist.txt'
if (Test-Path $denyPath) {
    foreach ($line in Get-Content -LiteralPath $denyPath -Encoding UTF8) {
        $t = $line.Trim()
        if (-not $t -or $t.StartsWith('#')) { continue }
        if ($t.StartsWith('?')) { $reviewTerms += $t.Substring(1).Trim() } else { $failTerms += $t }
    }
} else {
    Write-Host "WARNING: .privacy-denylist.txt not found; only generic patterns are checked." -ForegroundColor Yellow
}
# Never flag the scanner itself or the denylist docs for their own pattern text.
$selfPaths = @('scripts/privacy-scan.ps1')

# ---------------------------------------------------------------- generic patterns
$patterns = @(
    @{ Kind = 'ipv4';        Level = 'FAIL';   Regex = '(?<![\d.])(?:\d{1,3}\.){3}\d{1,3}(?![\d.])' },
    @{ Kind = 'uuid';        Level = 'FAIL';   Regex = '\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b' },
    @{ Kind = 'private-key'; Level = 'FAIL';   Regex = 'BEGIN [A-Z ]*PRIVATE KEY' },
    @{ Kind = 'user-path';   Level = 'FAIL';   Regex = '(?i)(?:[A-Z]:[\\/]+Users[\\/]|/c/Users/|/home/(?!container/)[a-z]|/Users/[a-z])' },  # /home/container is the generic panel path
    @{ Kind = 'webhook';     Level = 'FAIL';   Regex = '(?i)discord(?:app)?\.com/api/webhooks|hooks\.slack\.com' },
    @{ Kind = 'token';       Level = 'FAIL';   Regex = 'ghp_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{20,}|xox[baprs]-[A-Za-z0-9-]{10,}|AKIA[0-9A-Z]{16}|sk-[A-Za-z0-9_-]{24,}' },
    @{ Kind = 'secret';      Level = 'REVIEW'; Regex = '(?i)(?:rcon[._-]?password|password|passwd|secret|api[_-]?key|token)\s*[:=]\s*["'']?[^\s"''#]{3,}' }
)

function Test-AllowedMatch {
    param(
        [string]$Kind,   # 'ipv4' or 'uuid'
        [string]$Value   # the exact matched text, e.g. '127.0.0.1' or '00000000-0000-...'
    )
    # Returns $true for a harmless placeholder that may stay public, $false to flag it.
    if ($Kind -eq 'ipv4') {
        if ($Value.StartsWith('127.')) { return $true }          # loopback
        if ($Value -eq '0.0.0.0') { return $true }               # "listen on every interface"
        if ($Value.StartsWith('203.0.113.')) { return $true }    # TEST-NET-3, documentation only (RFC 5737)
        if ($script:exampleIps -contains $Value) { return $true }
        if ($script:versionLookalikes -contains $Value) { return $true }
        return $false
    }
    if ($Kind -eq 'uuid') {
        $hex = $Value.Replace('-', '').ToLowerInvariant()
        if (($hex.ToCharArray() | Select-Object -Unique).Count -eq 1) { return $true }   # 11111111-1111-...
        if (($hex.ToCharArray() | Where-Object { $_ -eq '0' }).Count -ge 20) { return $true }  # mostly zeros
        return $false
    }
    return $false
}

# Made-up addresses used in tests and docs. Add new ones here only if they are obviously fake.
$script:exampleIps = @('1.2.3.4', '6.6.6.6', '7.7.7.7', '123.45.67.89')
# Library version numbers that happen to look like IPv4 addresses.
$script:versionLookalikes = @('3.46.1.3', '3.47.1.0')

# ---------------------------------------------------------------- file-level rules
$blockedExt  = @('.ttf', '.otf', '.woff', '.woff2', '.ogg', '.wav', '.mp3', '.flac', '.zip', '.pem', '.key', '.db')
$blockedName = @('usercache.json', 'ops.json', 'whitelist.json', 'server.properties', 'tokens.yml', '.env')
$binaryExt   = @('.png', '.jpg', '.jpeg', '.gif', '.webp', '.ico', '.icns', '.pdf', '.jar', '.class', '.bin', '.nbt', '.dat', '.mca', '.schem')
$maxBytes    = 5MB

$hits = New-Object System.Collections.Generic.List[object]
function Add-Hit($level, $kind, $path, $lineNo, $text) {
    $snippet = $text.Trim()
    if ($snippet.Length -gt 140) { $snippet = $snippet.Substring(0, 140) + '...' }
    $hits.Add([pscustomobject]@{ Level = $level; Kind = $kind; Path = $path; Line = $lineNo; Text = $snippet })
}

foreach ($f in $files) {
    $rel  = $f -replace '\\', '/'
    $name = [IO.Path]::GetFileName($rel).ToLowerInvariant()
    $ext  = [IO.Path]::GetExtension($rel).ToLowerInvariant()
    $item = Get-Item -LiteralPath $f

    if ($blockedExt -contains $ext -and $name -notlike '*public*.pem') { Add-Hit 'FAIL' 'blocked-file' $rel 0 "file type $ext is never published" }
    if ($blockedName -contains $name -or $name -like 'banned-*.json') { Add-Hit 'FAIL' 'server-data' $rel 0 'server data file' }
    if ($ext -eq '.jar' -and $rel -notmatch '(^|/)gradle/wrapper/gradle-wrapper\.jar$') { Add-Hit 'FAIL' 'jar' $rel 0 'only the Gradle wrapper jar may be committed' }
    if ($item.Length -gt $maxBytes) { Add-Hit 'FAIL' 'large-file' $rel 0 ('{0:N1} MB' -f ($item.Length / 1MB)) }

    # Denylist terms also apply to file paths (e.g. a profile file named after a player).
    foreach ($t in $failTerms) { if ($rel.IndexOf($t, [StringComparison]::OrdinalIgnoreCase) -ge 0) { Add-Hit 'FAIL' 'denylist-path' $rel 0 "path contains '$t'" } }

    if ($binaryExt -contains $ext) { continue }
    $bytes = [IO.File]::ReadAllBytes($item.FullName)
    if ([Array]::IndexOf($bytes[0..([Math]::Min(8000, $bytes.Length) - 1)], [byte]0) -ge 0 -and $bytes.Length -gt 0) { continue }  # binary
    $lines = [Text.Encoding]::UTF8.GetString($bytes) -split "`r?`n"
    $isSelf = $selfPaths -contains $rel

    for ($i = 0; $i -lt $lines.Length; $i++) {
        $line = $lines[$i]
        if (-not $line) { continue }
        foreach ($t in $failTerms) {
            if ($line.IndexOf($t, [StringComparison]::OrdinalIgnoreCase) -ge 0) { Add-Hit 'FAIL' "denylist:$t" $rel ($i + 1) $line }
        }
        foreach ($t in $reviewTerms) {
            # Whole word, but a word right after an escape like \n or \t (as in "report:\nName") still counts.
            if ($line -match ('(?i)(?:(?<![A-Za-z0-9])|(?<=\\[nrt]))' + [regex]::Escape($t) + '(?![A-Za-z0-9])')) { Add-Hit 'REVIEW' "review:$t" $rel ($i + 1) $line }
        }
        if ($isSelf) { continue }
        foreach ($p in $patterns) {
            foreach ($m in [regex]::Matches($line, $p.Regex)) {
                if (($p.Kind -eq 'ipv4' -or $p.Kind -eq 'uuid') -and (Test-AllowedMatch -Kind $p.Kind -Value $m.Value)) { continue }
                Add-Hit $p.Level $p.Kind $rel ($i + 1) $line
            }
        }
    }
}

# ---------------------------------------------------------------- report
$fail   = @($hits | Where-Object Level -eq 'FAIL')
$review = @($hits | Where-Object Level -eq 'REVIEW')
foreach ($h in ($hits | Sort-Object Level, Path, Line)) {
    $color = if ($h.Level -eq 'FAIL') { 'Red' } else { 'Yellow' }
    Write-Host ("{0,-6} {1,-22} {2}:{3}  {4}" -f $h.Level, $h.Kind, $h.Path, $h.Line, $h.Text) -ForegroundColor $color
}
Write-Host ''
Write-Host ("Scanned {0} files: {1} FAIL, {2} REVIEW" -f $files.Count, $fail.Count, $review.Count)
if ($fail.Count -gt 0) { exit 1 } else { exit 0 }
