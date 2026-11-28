# Starts a NeoForge 1.21.1 dev client with only the Evil Crawling Thing mod loaded.
# Game folder: .\run  (worlds you make stay in .\run\saves)
#
# Needs JDK 21 and Gradle 8.10.x, and finds them itself:
#   JDK 21  - JAVA_HOME if it points at a JDK 21, else the newest jdk-21* folder in the usual
#             install places (Program Files\Java, Eclipse Adoptium, Microsoft; per-user Adoptium).
#   Gradle  - a Gradle 8.10.x already downloaded into your Gradle user home, else `gradle` on PATH.

$ErrorActionPreference = 'Stop'

function Test-Jdk21([string]$dir) {
    $release = Join-Path $dir 'release'
    (Test-Path $release) -and [bool](Select-String -Path $release -Pattern '^JAVA_VERSION="21[".]' -Quiet)
}

$jdk = $env:JAVA_HOME
if (-not $jdk -or -not (Test-Jdk21 $jdk)) {
    $places = "$env:ProgramFiles\Java", "$env:ProgramFiles\Eclipse Adoptium", "$env:ProgramFiles\Microsoft",
              "$env:LOCALAPPDATA\Programs\Eclipse Adoptium"
    $jdk = Get-ChildItem $places -Directory -Filter 'jdk-21*' -ErrorAction SilentlyContinue |
        Where-Object { Test-Jdk21 $_.FullName } |
        Sort-Object Name -Descending | Select-Object -First 1 -ExpandProperty FullName
}
if (-not $jdk) { throw 'JDK 21 not found. Install one, or set JAVA_HOME to it.' }
$env:JAVA_HOME = $jdk

$gradleHome = if ($env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME } else { Join-Path $env:USERPROFILE '.gradle' }
$gradle = Get-ChildItem (Join-Path $gradleHome 'wrapper\dists\gradle-8.10*-bin\*\gradle-8.10*\bin\gradle.bat') -ErrorAction SilentlyContinue |
    Sort-Object FullName -Descending | Select-Object -First 1 -ExpandProperty FullName
if (-not $gradle) { $gradle = (Get-Command gradle -ErrorAction SilentlyContinue).Source }
if (-not $gradle) { throw 'Gradle 8.10.x not found. Install it (https://gradle.org/install/) and put it on PATH.' }

& $gradle -p "$PSScriptRoot" runClient --console=plain
