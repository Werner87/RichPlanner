# Fails when the packaged app holds a top-level entry that build/installer.nsh does not list.
# That list drives two safety rules (the uninstaller only deletes listed entries, and the installer refuses to update a
# folder that holds unlisted entries), so a new file in the Electron package must be added to it before a release.
# Usage: powershell -File scripts/check-uninstall-list.ps1 [-Unpacked release\win-unpacked]
param([string]$Unpacked = 'release\win-unpacked')

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$nsh = Get-Content 'build\installer.nsh' -Raw
$block = [regex]::Match($nsh, '(?s)!macro richPlannerKnownEntries.*?!macroend').Value
if (-not $block) { throw 'Nie znaleziono listy richPlannerKnownEntries w build\installer.nsh.' }

$listed = [regex]::Matches($block, '\$\{MACRO\}\s+"([^"]+)"') | ForEach-Object { $_.Groups[1].Value }
# Names that come from installer defines: ${APP_EXECUTABLE_FILENAME} and ${UNINSTALL_FILENAME}.
$listed = $listed | ForEach-Object {
    switch ($_) {
        '${APP_EXECUTABLE_FILENAME}' { 'RichPlanner.exe' }
        '${UNINSTALL_FILENAME}' { 'Uninstall RichPlanner.exe' }
        default { $_ }
    }
}

if (-not (Test-Path $Unpacked)) { throw "Brak katalogu $Unpacked. Najpierw uruchom: npm run dist" }
$actual = Get-ChildItem $Unpacked -Force | Select-Object -ExpandProperty Name

$missing = $actual | Where-Object { $listed -notcontains $_ }
$extra = $listed | Where-Object { $_ -ne 'Uninstall RichPlanner.exe' -and $actual -notcontains $_ }

if ($missing) {
    Write-Host 'W paczce są pliki, których nie ma na liście w build\installer.nsh:' -ForegroundColor Red
    $missing | ForEach-Object { Write-Host "  $_" }
}
if ($extra) {
    Write-Host 'Na liście w build\installer.nsh są pozycje, których nie ma w paczce:' -ForegroundColor Yellow
    $extra | ForEach-Object { Write-Host "  $_" }
}
if ($missing) { throw 'Uzupełnij listę w build\installer.nsh, zanim opublikujesz wydanie.' }
Write-Host "Lista deinstalatora zgadza się z paczką ($($actual.Count) pozycji)."
