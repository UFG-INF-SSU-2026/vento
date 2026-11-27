@echo off
rem Atalho do Windows para teste-negativo.sh: usa o bash que vem com o Git for Windows.
rem Uso, dentro de marco-4:  teste-negativo.cmd
setlocal

set "GIT_BASH="
if exist "%ProgramFiles%\Git\bin\bash.exe" set "GIT_BASH=%ProgramFiles%\Git\bin\bash.exe"
if not defined GIT_BASH if exist "%ProgramFiles(x86)%\Git\bin\bash.exe" set "GIT_BASH=%ProgramFiles(x86)%\Git\bin\bash.exe"
if not defined GIT_BASH if exist "%LocalAppData%\Programs\Git\bin\bash.exe" set "GIT_BASH=%LocalAppData%\Programs\Git\bin\bash.exe"

if not defined GIT_BASH (
  echo Git for Windows nao foi encontrado. Instale o Git ou rode teste-negativo.sh em um bash.
  exit /b 1
)

rem mantem a pasta atual quando o bash inicia como shell de login
set "CHERE_INVOKING=1"
chcp 65001 >nul

pushd "%~dp0"
"%GIT_BASH%" -l teste-negativo.sh
set "CODIGO_SAIDA=%ERRORLEVEL%"
popd

exit /b %CODIGO_SAIDA%