@echo off
setlocal enabledelayedexpansion

REM ============================================================
REM  ApkClaw 一键授权脚本
REM  包含：文件读写、系统窗口、无障碍、通知、电池优化
REM ============================================================

set PKG=com.apk.claw.android
set SERVICE=%PKG%/com.apk.claw.android.service.ClawAccessibilityService

REM --- 尝试寻找 ADB ---
set ADB=adb
if not "%1"=="" (
    set ADB=%1
) else (
    where adb >nul 2>nul
    if errorlevel 1 (
        if exist "C:\android-sdk\platform-tools\adb.exe" (
            set ADB="C:\android-sdk\platform-tools\adb.exe"
        ) else (
            echo [错误] 未找到 adb，请将 adb 路径作为参数传入，例如: grant_permissions.bat C:\path\to\adb.exe
            pause
            exit /b 1
        )
    )
)

echo [ApkClaw] 正在为 %PKG% 授予权限...
%ADB% get-state >nul 2>nul
if errorlevel 1 (
    echo [错误] 未检测到设备，请确保手机已连接并开启 ADB 调试。
    pause
    exit /b 1
)

echo.
echo [1/5] 授予文件读写权限...
%ADB% shell pm grant %PKG% android.permission.READ_EXTERNAL_STORAGE 2>nul
%ADB% shell pm grant %PKG% android.permission.WRITE_EXTERNAL_STORAGE 2>nul
%ADB% shell appops set %PKG% MANAGE_EXTERNAL_STORAGE allow 2>nul

echo.
echo [2/5] 授予系统窗口权限 (悬浮窗)...
%ADB% shell appops set %PKG% SYSTEM_ALERT_WINDOW allow

echo.
echo [3/5] 重绑无障碍服务...
%ADB% shell settings delete secure enabled_accessibility_services >nul 2>nul
%ADB% shell settings put secure accessibility_enabled 0
ping -n 2 127.0.0.1 >nul
%ADB% shell settings put secure enabled_accessibility_services %SERVICE%
%ADB% shell settings put secure accessibility_enabled 1
%ADB% shell am start -n %PKG%/.ui.splash.SplashActivity >nul 2>nul
ping -n 5 127.0.0.1 >nul

echo.
echo [4/5] 授予通知权限...
%ADB% shell pm grant %PKG% android.permission.POST_NOTIFICATIONS 2>nul

echo.
echo [5/5] 加入电池优化白名单...
%ADB% shell dumpsys deviceidle whitelist +%PKG% 2>nul
%ADB% shell appops set %PKG% REQUEST_IGNORE_BATTERY_OPTIMIZATIONS allow 2>nul

echo.
echo [验证] 权限状态:
%ADB% shell appops get %PKG% SYSTEM_ALERT_WINDOW
%ADB% shell appops get %PKG% MANAGE_EXTERNAL_STORAGE
%ADB% shell settings get secure enabled_accessibility_services | findstr "%PKG%" >nul && echo Accessibility setting: ENABLED || echo Accessibility setting: DISABLED
%ADB% shell dumpsys accessibility | findstr /i /c:"Bound services:{Service" >nul && echo Accessibility service: BOUND || echo Accessibility service: NOT_BOUND

echo.
echo [ApkClaw] 权限授予完成！
if "%2"=="" pause
