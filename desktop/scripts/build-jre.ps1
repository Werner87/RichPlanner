<#
  Builds a small Java runtime (jlink) that ships inside the installer, so the person who installs the app
  does not have to install Java. Output: desktop\build\jre

  Needs a JDK 21 (JAVA_HOME or "java" on PATH) with the jmods folder, e.g. Temurin 21.
#>
param(
    [string]$JavaHome = $env:JAVA_HOME
)

# Native tools write to stderr (java -version does), which must not be treated as an error in Windows PowerShell 5.1.
$ErrorActionPreference = 'Continue'

if (-not $JavaHome) {
    $java = (Get-Command java -ErrorAction Stop).Source
    $JavaHome = Split-Path (Split-Path $java)
}
$jlink = Join-Path $JavaHome 'bin\jlink.exe'
if (-not (Test-Path $jlink) -or -not (Test-Path (Join-Path $JavaHome 'jmods'))) {
    throw "Nie znaleziono JDK z jlink i jmods w '$JavaHome'. Ustaw JAVA_HOME na JDK 21 (np. Temurin 21)."
}
# The "release" file of a JDK names its version, without having to run java.
$releaseFile = Join-Path $JavaHome 'release'
$version = if (Test-Path $releaseFile) { (Select-String -Path $releaseFile -Pattern '^JAVA_VERSION="(.+)"').Matches.Groups[1].Value } else { '' }
if ($version -notmatch '^21\.') {
    throw "Potrzebny jest JDK 21, a w '$JavaHome' znaleziono: '$version'"
}
$output = Join-Path $PSScriptRoot '..\build\jre'
if (Test-Path $output) {
    Remove-Item $output -Recurse -Force
}

# The modules the backend needs at run time (checked by starting the backend and importing a real report):
#  java.sql + java.naming + java.management  sqlite-jdbc, Apache POI
#  java.xml + java.desktop                    XLSX reading (POI)
#  jdk.httpserver                             the local API
#  java.net.http + jdk.crypto.ec              downloading prices over HTTPS (only on request)
#  jdk.unsupported                            libraries that use sun.misc.Unsafe
#  jdk.localedata                             Polish formatting
$modules = 'java.base,java.logging,java.sql,java.naming,java.management,java.xml,java.desktop,java.prefs,java.net.http,jdk.httpserver,jdk.crypto.ec,jdk.unsupported,jdk.localedata'

& $jlink --add-modules $modules --include-locales=en,pl --strip-debug --no-header-files --no-man-pages --compress=zip-6 --output $output
if ($LASTEXITCODE -ne 0) {
    throw "jlink zakończył się błędem ($LASTEXITCODE)."
}

$size = [math]::Round((Get-ChildItem $output -Recurse | Measure-Object Length -Sum).Sum / 1MB, 1)
Write-Host "Gotowe: $output ($size MB)"