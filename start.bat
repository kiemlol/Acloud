@echo off
chcp 65001 >nul
cd /d "%~dp0"
where node >nul 2>&1
if errorlevel 1 (
  echo Install Node.js LTS from https://nodejs.org/ then run start.bat again.
  pause
  exit /b 1
)
node start.mjs
pause
