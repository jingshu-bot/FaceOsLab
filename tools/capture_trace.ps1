param([string]$Adb = "adb")
$ErrorActionPreference = "Stop"
Set-Location (Split-Path $PSScriptRoot -Parent)
New-Item -ItemType Directory -Force results | Out-Null
& $Adb push tools/trace_config.pbtxt /data/local/tmp/faceos_trace.pbtxt
& $Adb shell perfetto --txt -c /data/local/tmp/faceos_trace.pbtxt -o /data/misc/perfetto-traces/faceos.perfetto-trace
& $Adb pull /data/misc/perfetto-traces/faceos.perfetto-trace results/
Write-Host 'Open results/faceos.perfetto-trace at https://ui.perfetto.dev . Some OEMs restrict kernel tracing; use Android Studio System Trace if needed.'
