$ErrorActionPreference = "Stop"
Set-Location (Split-Path $PSScriptRoot -Parent)
py -3.11 -m venv .venv
if ($LASTEXITCODE -ne 0) { throw "Install Python 3.11 (64-bit) with the Python launcher first." }
$FacePython = Join-Path $PWD '.venv\Scripts\python.exe'
& $FacePython -m pip install --upgrade pip
if ($LASTEXITCODE -ne 0) { throw "pip failed" }
& $FacePython -m pip install torch==2.5.1 torchvision==0.20.1 --index-url https://download.pytorch.org/whl/cpu
if ($LASTEXITCODE -ne 0) { throw "CPU PyTorch download failed. Re-run this script; no CUDA is needed." }
& $FacePython -m pip install -r tools/requirements-models.txt
if ($LASTEXITCODE -ne 0) { throw "Model dependencies failed" }
& $FacePython tools/prepare_models.py --accept-research-license
if ($LASTEXITCODE -ne 0) { throw "Model preparation failed; inspect last Preparing line and retry --only step." }
& $FacePython tools/check_models.py
if ($LASTEXITCODE -ne 0) { throw "Model protocol check failed" }
