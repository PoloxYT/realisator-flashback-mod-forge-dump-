@echo off
setlocal
cd /d "%~dp0.."
set "DIR=%TEMP%\realisator-offline-frame-tests"
if not exist "%DIR%" mkdir "%DIR%"
javac --release 17 -encoding UTF-8 -d "%DIR%" ^
  src\main\java\dev\replayforge\export\VideoClock.java ^
  src\main\java\dev\replayforge\export\OfflineFramePlan.java ^
  tests\standalone\VideoClockRegressionTest.java ^
  tests\standalone\OfflineFramePlanRegressionTest.java
if errorlevel 1 exit /b 1
java -cp "%DIR%" VideoClockRegressionTest
if errorlevel 1 exit /b 1
java -cp "%DIR%" OfflineFramePlanRegressionTest
exit /b %ERRORLEVEL%
