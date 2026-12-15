@echo off
setlocal
title Mini-SWG - Reparar/Instalar
echo ================================================
echo   Mini-SWG - Instalar / Reparar / Ejecutar
echo ================================================
echo.
net session >nul 2>&1
if %errorLevel% neq 0 (
  echo Solicitando permisos de administrador...
  powershell -NoProfile -ExecutionPolicy Bypass -Command "Start-Process -FilePath '%~f0' -Verb RunAs"
  exit /b
)
cd /d "%~dp0installers"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0installers\install-windows-simple.ps1"
echo.
echo Si hubo error, revisa: %USERPROFILE%\mini-swg\logs\
pause
