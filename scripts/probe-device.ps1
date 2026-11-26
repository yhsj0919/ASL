param([Parameter(Mandatory=$true)][string]$Serial)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$outputDir = Join-Path $projectRoot 'evidence\local'
New-Item -ItemType Directory -Force -Path $outputDir | Out-Null
$outputPath = Join-Path $outputDir ((Get-Date -Format 'yyyyMMdd-HHmmss-fff') + '-device.txt')
$commands = @(
    'getprop ro.product.model',
    'getprop ro.build.fingerprint',
    'getprop ro.build.version.release',
    'getprop ro.build.version.security_patch',
    'getprop ro.product.cpu.abilist',
    'pm list features',
    'ls -ld /apex/com.android.virt',
    'getprop ro.boot.hypervisor.vm.supported',
    'getprop ro.boot.hypervisor.protected_vm.supported'
)
"Read-only capability inventory; not proof of AVF usability.`nCollected: $(Get-Date -Format o)" | Set-Content -LiteralPath $outputPath -Encoding UTF8
foreach ($command in $commands) {
    "`n$command" | Add-Content -LiteralPath $outputPath -Encoding UTF8
    $result = & adb -s $Serial shell $command 2>&1
    $code = $LASTEXITCODE
    $result | Add-Content -LiteralPath $outputPath -Encoding UTF8
    "exitCode=$code" | Add-Content -LiteralPath $outputPath -Encoding UTF8
    if ($code -ne 0) { Write-Warning "Probe failed: $command" }
}
Write-Output $outputPath
