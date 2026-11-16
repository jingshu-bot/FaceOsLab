param([string]$Adb = "adb")
$ErrorActionPreference = "Stop"
Set-Location (Split-Path $PSScriptRoot -Parent)
New-Item -ItemType Directory -Force results | Out-Null
& $Adb devices
if ($LASTEXITCODE -ne 0) { throw 'ADB could not run. Supply -Adb with the full adb.exe path.' }
& $Adb shell ps -A | Select-String 'com.faceoslab.app' | Set-Content -Encoding utf8 results/processes.txt
$FaceMainPid = ([string](& $Adb shell pidof com.faceoslab.app)).Trim()
$FaceAiPid = ([string](& $Adb shell pidof com.faceoslab.app:ai)).Trim()
if ($FaceMainPid) {
    & $Adb shell ps -T -p $FaceMainPid | Set-Content -Encoding utf8 results/main_threads.txt
    & $Adb shell dumpsys meminfo com.faceoslab.app | Set-Content -Encoding utf8 results/main_memory.txt
}
if ($FaceAiPid) { & $Adb shell ps -T -p $FaceAiPid | Set-Content -Encoding utf8 results/ai_threads.txt }
& $Adb logcat -d -s FaceOsLab:I '*:S' | Set-Content -Encoding utf8 results/events_logcat.txt
& $Adb pull /sdcard/Android/data/com.faceoslab.app/files/ results/device_files
Write-Host 'Saved results. On the phone, export CSV before running this command.'
