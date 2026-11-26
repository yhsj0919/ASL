$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
& (Join-Path $projectRoot 'gradlew.bat') -p $projectRoot :app:testDebugUnitTest --tests 'dev.alr.runtime.*' --console plain
if ($LASTEXITCODE -ne 0) { throw 'Runtime checks failed' }
