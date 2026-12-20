# Publishes the installer built by "npm run dist" as a GitHub release, which is where the app looks for updates.
# Usage: npm run release            (asks before publishing)
#        npm run release -- -Yes    (does not ask)
param([switch]$Yes, [string]$Notes = '')

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$gh = (Get-Command gh -ErrorAction SilentlyContinue).Source
if (-not $gh -and (Test-Path "$env:ProgramFiles\GitHub CLI\gh.exe")) { $gh = "$env:ProgramFiles\GitHub CLI\gh.exe" }
if (-not $gh) { throw 'Nie znaleziono GitHub CLI (gh). Zainstaluj: winget install --id GitHub.cli -e' }

& powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'check-uninstall-list.ps1')
if ($LASTEXITCODE -ne 0) { throw 'Lista deinstalatora nie zgadza się z paczką.' }

$version = (Get-Content package.json -Raw | ConvertFrom-Json).version
$tag = "v$version"
$files = @("release\RichPlanner-Setup-$version.exe", "release\RichPlanner-Setup-$version.exe.blockmap", 'release\latest.yml')
foreach ($file in $files) {
    if (-not (Test-Path $file)) { throw "Brak pliku $file. Najpierw uruchom: npm run dist" }
}

# Native commands write to stderr on normal outcomes (e.g. 'release not found'); with 'Stop' PowerShell 5.1 would treat that as an error.
$ErrorActionPreference = 'Continue'
& $gh auth status *> $null
if ($LASTEXITCODE -ne 0) { throw 'Nie jesteś zalogowany w gh. Uruchom: gh auth login' }

& $gh release view $tag *> $null
if ($LASTEXITCODE -eq 0) { throw "Wydanie $tag już istnieje. Podnieś wersję w package.json (i w backendzie), zbuduj ponownie i spróbuj jeszcze raz." }

Write-Host "Opublikuję wydanie $tag z plikami:"
$files | ForEach-Object { Write-Host "  $_ ($([math]::Round((Get-Item $_).Length / 1MB, 1)) MB)" }
if (-not $Yes) {
    $answer = Read-Host 'Opublikować? (t/N)'
    if ($answer -notin @('t', 'T', 'tak', 'Tak')) { Write-Host 'Przerwano, nic nie opublikowano.'; exit 1 }
}

$arguments = @('release', 'create', $tag) + $files + @('--title', "RichPlanner $version")
if ($Notes) { $arguments += @('--notes', $Notes) } else { $arguments += '--generate-notes' }
& $gh @arguments
if ($LASTEXITCODE -ne 0) { throw 'Publikacja się nie powiodła.' }
Write-Host "Gotowe: wydanie $tag jest opublikowane."