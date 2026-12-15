@echo off
setlocal
pushd "%~dp0.."

if not exist "gradlew.bat" (
    echo [GymPro] gradlew.bat not found. Run this script from the source checkout.
    popd
    exit /b 1
)

echo ============================================================
echo  GymPro v1.4.0 - Automated Verification Suite
echo  shared:domain + shared:data + server tests, Desktop/Android/Web builds
echo ============================================================
echo.

call gradlew.bat :shared:domain:jvmTest :shared:data:jvmTest :server:test :composeApp:compileKotlinDesktop :composeApp:assembleDebug :composeApp:wasmJsBrowserDevelopmentWebpack --max-workers=1 --console=plain
set "GYMPRO_TEST_EXIT=%ERRORLEVEL%"
popd

echo.
if "%GYMPRO_TEST_EXIT%"=="0" (
    echo ============================================================
    echo  RESULT: PASS - all tests and builds succeeded.
    echo ============================================================
) else (
    echo ============================================================
    echo  RESULT: FAIL - verification exited with code %GYMPRO_TEST_EXIT%.
    echo ============================================================
)
echo.
exit /b %GYMPRO_TEST_EXIT%
