param([string]$Adb = "adb", [string]$Serial = "")
$ErrorActionPreference = "Stop"
Set-Location (Split-Path $PSScriptRoot -Parent)
New-Item -ItemType Directory -Force results | Out-Null
$target = @()
if ($Serial) { $target = @('-s', $Serial) }
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss-fff'
$trace = "faceos-$stamp.perfetto-trace"
Get-Content -Raw -Encoding ASCII tools/trace_config.pbtxt | & $Adb @target shell -T perfetto --txt -c - -o "/data/misc/perfetto-traces/$trace"
if ($LASTEXITCODE) { throw 'Trace unavailable. Use Android Studio System Trace.' }
& $Adb @target pull "/data/misc/perfetto-traces/$trace" "results/$trace"
if ($LASTEXITCODE -or !(Test-Path "results/$trace") -or (Get-Item "results/$trace").Length -eq 0) { throw 'No trace was retrieved.' }
Write-Host "Saved results/$trace. Check camera, sched and app threads in Perfetto."
