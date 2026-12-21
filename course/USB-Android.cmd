@echo off
setlocal
cd /d "%~dp0"
set "ADB=adb.exe"
if exist "C:\Android\Sdk\platform-tools\adb.exe" set "ADB=C:\Android\Sdk\platform-tools\adb.exe"
"%ADB%" reverse tcp:8012 tcp:8012
if errorlevel 1 goto failed
echo USB ready. Open the Android guide sync screen.
set "PYTHONUTF8=1"
if exist deps set "PYTHONPATH=%CD%\deps"
if exist .venv\Scripts\python.exe set "PATH=%CD%\.venv\Scripts;%PATH%"
python -c "import urllib.request as h;assert h.urlopen('http://127.0.0.1:8012/api/guides',timeout=2).status==200" >nul 2>&1
if not errorlevel 1 goto ready
set "EDITOR_KEY="
set "TATA_KEY_FILE=TaTaGuide\admin.dpapi"
if exist "%LOCALAPPDATA%\%TATA_KEY_FILE%" for /f "delims=" %%K in ('pwsh.exe -NoProfile -Command "$s=ConvertTo-SecureString (Get-Content -LiteralPath (Join-Path $env:LOCALAPPDATA $env:TATA_KEY_FILE) -Raw).Trim(); [System.Net.NetworkCredential]::new([string]::Empty, $s).Password"') do set "EDITOR_KEY=%%K"
if not defined EDITOR_KEY set /p "EDITOR_KEY=New editor key (8+ letters or digits): "
if not defined EDITOR_KEY goto failed
python -m uvicorn main:app --host 127.0.0.1 --port 8012
goto end
:ready
echo Server ready: http://127.0.0.1:8012/
goto end
:failed
echo Check USB debugging authorization and installed dependencies.
:end
pause
