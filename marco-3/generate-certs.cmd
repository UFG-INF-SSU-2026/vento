@echo off
rem Windows wrapper for generate-certs.sh: finds the bash that ships with Git for Windows and runs the script.
rem Usage (from the marco-3 folder):  generate-certs.cmd
rem To regenerate everything:         generate-certs.cmd --force
setlocal

set "GIT_BASH="
if exist "%ProgramFiles%\Git\bin\bash.exe" set "GIT_BASH=%ProgramFiles%\Git\bin\bash.exe"
if not defined GIT_BASH if exist "%ProgramFiles(x86)%\Git\bin\bash.exe" set "GIT_BASH=%ProgramFiles(x86)%\Git\bin\bash.exe"
if not defined GIT_BASH if exist "%LocalAppData%\Programs\Git\bin\bash.exe" set "GIT_BASH=%LocalAppData%\Programs\Git\bin\bash.exe"

if not defined GIT_BASH (
  echo Git for Windows was not found. Install Git or run generate-certs.sh from a bash shell.
  exit /b 1
)

rem keep the current folder when bash starts as a login shell
set "CHERE_INVOKING=1"

pushd "%~dp0"
"%GIT_BASH%" -l generate-certs.sh %*
set "EXIT_CODE=%ERRORLEVEL%"
popd

exit /b %EXIT_CODE%