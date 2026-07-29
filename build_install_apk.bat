@echo off
setlocal

set "ROOT=%~dp0"
set "APK_DIR=%ROOT%app\build\outputs\apk\debug"

cd /d "%ROOT%"

echo [1/3] Building debug APK...
call "%ROOT%gradlew.bat" :app:assembleDebug
if errorlevel 1 (
    echo Build failed.
    exit /b %errorlevel%
)

set "APK_FILE="
for /f "delims=" %%F in ('dir /b /a-d /o-d "%APK_DIR%\*.apk" 2^>nul') do (
    set "APK_FILE=%%F"
    goto :found_apk
)

:found_apk
if not defined APK_FILE (
    echo No APK found in "%APK_DIR%".
    exit /b 1
)

set "APK_PATH=%APK_DIR%\%APK_FILE%"
echo [2/3] Installing "%APK_PATH%"...
adb install -r "%APK_PATH%"
if errorlevel 1 (
    echo Install failed.
    exit /b %errorlevel%
)

echo [3/3] Granting permissions and rebinding accessibility...

call "%ROOT%scripts\grant_permissions.bat" adb nopause

if errorlevel 1 (

    echo Permission grant failed.

    exit /b %errorlevel%

)



echo Build and install finished.
endlocal
