$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"

$Repo = if ($env:MANA_UPDATE_REPO) { $env:MANA_UPDATE_REPO } else { "arcanite24/mana-at-home" }
$InstallDir = if ($env:MANA_INSTALL_DIR) { $env:MANA_INSTALL_DIR } else { Join-Path $env:LOCALAPPDATA "ManaAtHome" }
$PubKey = if ($env:MANA_UPDATE_PUBKEY) { $env:MANA_UPDATE_PUBKEY } else { "6f6dfe3870e00761d4af3bed5a4f658d4f6f3fd99aec687096593912dec1c298" }
$Asset = "playmat-worker-windows-amd64.exe"
$Base = "https://github.com/$Repo/releases/latest/download"

$Tmp = Join-Path ([System.IO.Path]::GetTempPath()) ("mana-install-" + [System.Guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Path $Tmp | Out-Null

try {
    Write-Host "Downloading $Asset and signed checksums from $Repo..."
    Invoke-WebRequest -Uri "$Base/SHA256SUMS.txt" -OutFile (Join-Path $Tmp "SHA256SUMS.txt")
    Invoke-WebRequest -Uri "$Base/SHA256SUMS.txt.sig" -OutFile (Join-Path $Tmp "SHA256SUMS.txt.sig")
    Invoke-WebRequest -Uri "$Base/$Asset" -OutFile (Join-Path $Tmp $Asset)

    $Sums = Get-Content (Join-Path $Tmp "SHA256SUMS.txt")
    $Line = $Sums | Where-Object { $_ -match "\s+\*?$([regex]::Escape($Asset))$" } | Select-Object -First 1
    if (-not $Line) { throw "Asset $Asset missing from SHA256SUMS.txt" }
    $Expected = ($Line -split "\s+")[0].ToLower()
    $Actual = (Get-FileHash -Algorithm SHA256 (Join-Path $Tmp $Asset)).Hash.ToLower()
    if ($Actual -ne $Expected) { throw "SHA-256 mismatch: expected $Expected, got $Actual" }

    & (Join-Path $Tmp $Asset) verify-sig --sums (Join-Path $Tmp "SHA256SUMS.txt") --sig (Join-Path $Tmp "SHA256SUMS.txt.sig") --pubkey $PubKey
    if ($LASTEXITCODE -ne 0) { throw "Ed25519 signature verification failed" }

    New-Item -ItemType Directory -Force -Path $InstallDir | Out-Null
    $Dest = Join-Path $InstallDir "playmat-worker.exe"
    Move-Item -Force (Join-Path $Tmp $Asset) $Dest

    $RepoDir = if ($env:MANA_REPO_DIR) { $env:MANA_REPO_DIR } else { Join-Path $InstallDir "repo" }
    Write-Host "Downloading pinned card suites (mana-repo-suites.tar.gz)..."
    $SuitesTgz = Join-Path $Tmp "mana-repo-suites.tar.gz"
    Invoke-WebRequest -Uri "$Base/mana-repo-suites.tar.gz" -OutFile $SuitesTgz
    $SuiteLine = $Sums | Where-Object { $_ -match "\s+\*?mana-repo-suites\.tar\.gz$" } | Select-Object -First 1
    if ($SuiteLine) {
        $ExpSuite = ($SuiteLine -split "\s+")[0].ToLower()
        $ActSuite = (Get-FileHash -Algorithm SHA256 $SuitesTgz).Hash.ToLower()
        if ($ActSuite -ne $ExpSuite) { throw "Suite archive SHA-256 mismatch" }
    }
    New-Item -ItemType Directory -Force -Path $RepoDir | Out-Null
    tar -xzf $SuitesTgz -C $RepoDir

    Write-Host "Installed verified playmat-worker.exe to $Dest (suites in $RepoDir)"
    Write-Host ""
    Write-Host "Next step: install as a logon background service with local UI (http://127.0.0.1:17195):"
    Write-Host "  `"$Dest`" install-service --coordinator https://mana.deimos.studio --name $env:COMPUTERNAME --token-file `"$env:USERPROFILE\.config\mana\worker.token`" --repo `"$RepoDir`" --when idle --ui --auto-update"
} finally {
    Remove-Item -Recurse -Force $Tmp -ErrorAction SilentlyContinue
}
