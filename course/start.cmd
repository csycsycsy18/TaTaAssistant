@echo off
cd /d "%~dp0"
setlocal
set "PYTHONUTF8=1"
if exist deps set "PYTHONPATH=%CD%\deps"
set "EDITOR_KEY="
set "TATA_KEY_FILE=TaTaGuide\admin.dpapi"
if exist "%LOCALAPPDATA%\%TATA_KEY_FILE%" for /f "delims=" %%K in ('pwsh.exe -NoProfile -Command "$s=ConvertTo-SecureString (Get-Content -LiteralPath (Join-Path $env:LOCALAPPDATA $env:TATA_KEY_FILE) -Raw).Trim(); [System.Net.NetworkCredential]::new([string]::Empty, $s).Password"') do set "EDITOR_KEY=%%K"
if not defined EDITOR_KEY set /p "EDITOR_KEY=Enter demo key (8+ letters or digits): "
if not defined EDITOR_KEY exit /b 1
if exist .venv\Scripts\python.exe (
.venv\Scripts\python.exe -m uvicorn main:app --host 127.0.0.1 --port 8000
) else (
python -m uvicorn main:app --host 127.0.0.1 --port 8000
)
pause
