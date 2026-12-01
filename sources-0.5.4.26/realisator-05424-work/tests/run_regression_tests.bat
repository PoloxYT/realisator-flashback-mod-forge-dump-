@echo off
setlocal
cd /d "%~dp0.."
set "BUILD_DIR=%TEMP%\realisator-interpolation-test"
if not exist "%BUILD_DIR%" mkdir "%BUILD_DIR%"
javac -encoding UTF-8 -d "%BUILD_DIR%" ^
  tests\standalone\Mth.java ^
  tests\standalone\BlockOverrides.java ^
  src\main\java\dev\replayforge\edit\Fov.java ^
  src\main\java\dev\replayforge\edit\Keyframe.java ^
  src\main\java\dev\replayforge\edit\Interp.java ^
  src\main\java\dev\replayforge\edit\CameraPath.java ^
  src\main\java\dev\replayforge\edit\ScalarKey.java ^
  src\main\java\dev\replayforge\edit\ScalarTrack.java ^
  src\main\java\dev\replayforge\edit\Timeline.java ^
  tests\standalone\CameraPathRegressionTest.java ^
  tests\standalone\FovRegressionTest.java ^
  tests\standalone\TimelineUndoRegressionTest.java ^
  tests\standalone\TimelineRangeRegressionTest.java ^
  src\main\java\dev\replayforge\playback\RecordedSkinProfiles.java ^
  tests\standalone\RecordedSkinProfilesTest.java
if errorlevel 1 exit /b 1
java -cp "%BUILD_DIR%" test.CameraPathRegressionTest
if errorlevel 1 exit /b 1
java -cp "%BUILD_DIR%" test.FovRegressionTest
if errorlevel 1 exit /b 1
java -cp "%BUILD_DIR%" test.TimelineUndoRegressionTest
if errorlevel 1 exit /b 1
java -cp "%BUILD_DIR%" test.TimelineRangeRegressionTest
if errorlevel 1 exit /b 1
java -cp "%BUILD_DIR%" test.RecordedSkinProfilesTest
exit /b %ERRORLEVEL%
