@echo off
setlocal

rem Run both services in this one visible terminal. Ctrl+C stops both.
set "AI_DIR=%~dp0.."
for %%I in ("%AI_DIR%") do set "AI_DIR=%%~fI"
set "PYTHON=%LOCALAPPDATA%\LearnWeave\ai-service-venv\Scripts\python.exe"
set "CONFIG=config/application-local.yaml"

if not exist "%PYTHON%" (
  echo [ERROR] Python environment not found: "%PYTHON%"
  echo Install dependencies following the S3 tutorial first.
  exit /b 1
)
if not exist "%AI_DIR%\%CONFIG%" (
  echo [ERROR] Local config not found: "%AI_DIR%\%CONFIG%"
  echo Create application-local.yaml following the tutorial first.
  exit /b 1
)

pushd "%AI_DIR%"
"%PYTHON%" -m app.local_supervisor --config "%CONFIG%"
set "RESULT=%ERRORLEVEL%"
popd
exit /b %RESULT%
