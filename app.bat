@echo off
rem Proliferate desktop app (formerly Stackwise): play against Forge's AI and build/test decks in one window.
rem Starts the local server (http://127.0.0.1:7778/app/) and opens it in an Edge/Chrome app window.
rem This console shows the start and closes by itself once the app window is open. The server keeps running with
rem no window (see app.vbs) and stops by itself about 2.5 minutes after the app window is closed. Its output goes to
rem a log in %TEMP%, which opens in Notepad if the start fails.
rem   app.bat --here   runs it all in this console instead (closing the console stops it).
cd /d "%~dp0"
set "JAVA=java"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA=%JAVA_HOME%\bin\java.exe"
if "%~1"=="--hidden" goto hidden

rem Before starting, bring this branch up to date with the original project (sync-upstream.bat).
rem   app.bat --no-sync   skips it. If the sync fails (no network, uncommitted changes, conflicts) the app starts anyway.
rem The sync may rewrite this very file, so it all runs in one ( ) block, which cmd reads whole before running it,
rem and the start itself runs in a new cmd that reads the file afresh.
if not "%~1"=="--no-sync" if not "%~2"=="--no-sync" (
  title Proliferate
  echo Checking for updates of the original project...
  call "%~dp0sync-upstream.bat"
  if errorlevel 1 (
    echo.
    echo [!] Could not sync. Starting the current version anyway...
    timeout /t 5 >nul
  )
  echo.
  cmd /c ""%~f0" %* --no-sync"
  exit /b
)

if "%~1"=="--here" goto here

set "LOG=%TEMP%\proliferate-app-%RANDOM%%RANDOM%.log"
title Proliferate
echo Starting Proliferate... this window closes when the app opens.
echo.
wscript //nologo "%~dp0app.vbs" "%LOG%"
rem Show the server's output until it says the window is open, or that it stopped.
powershell -NoProfile -ExecutionPolicy Bypass -Command ^
  "$log = $env:LOG; while (-not (Test-Path -LiteralPath $log)) { Start-Sleep -Milliseconds 200 };" ^
  "Get-Content -LiteralPath $log -Wait -Encoding UTF8 | ForEach-Object { $_; if ($_ -match '^Opened |^Open http|^PROLIFERATE-STOPPED') { break } }"
exit /b

:hidden
set "LOG=%~2"
if "%LOG%"=="" set "LOG=%TEMP%\proliferate-app.log"
"%JAVA%" bridge\Launcher.java app >> "%LOG%" 2>&1
if errorlevel 1 (
  echo PROLIFERATE-STOPPED with an error>> "%LOG%"
  start "" notepad "%LOG%"
) else (
  echo PROLIFERATE-STOPPED>> "%LOG%"
)
exit /b

:here
"%JAVA%" bridge\Launcher.java app
if errorlevel 1 pause
