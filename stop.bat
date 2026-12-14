@echo off
REM Stops the University ERP. Your data is kept. To also delete all data: docker compose down -v
cd /d "%~dp0"
docker compose down
pause
