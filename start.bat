@echo off
REM Starts the whole University ERP (database + backend + frontend) with Docker.
cd /d "%~dp0"

where docker >nul 2>nul
if errorlevel 1 (
  echo Docker is not installed. Install Docker Desktop from https://www.docker.com/products/docker-desktop/ and run this again.
  pause
  exit /b 1
)
docker info >nul 2>nul
if errorlevel 1 (
  echo Docker is installed but not running. Start Docker Desktop, wait until it says it is running, then run this again.
  pause
  exit /b 1
)

echo Building and starting the ERP. The first run downloads images and libraries and can take 5 to 10 minutes...
docker compose up -d --build
if errorlevel 1 (
  pause
  exit /b 1
)

echo Waiting for the ERP to be ready...
for /l %%i in (1,1,90) do (
  for /f %%c in ('curl -s -o nul -w "%%{http_code}" http://localhost:3000/api/auth/me') do (
    if "%%c"=="401" goto ready
  )
  timeout /t 2 /nobreak >nul
)
echo The ERP did not come up within 3 minutes. Recent backend log:
docker compose logs --tail 40 backend
pause
exit /b 1

:ready
echo.
echo The ERP is running at http://localhost:3000
echo Sign in with username: admin   password: Admin@123   (change it after signing in)
start "" http://localhost:3000
pause
