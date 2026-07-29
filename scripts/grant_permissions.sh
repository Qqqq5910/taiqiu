#!/bin/bash

# ============================================================
#  ApkClaw 一键授权脚本 (macOS/Linux)
#  包含：文件读写、系统窗口、无障碍、通知、电池优化
# ============================================================

PKG="com.apk.claw.android"
SERVICE="$PKG/com.apk.claw.android.service.ClawAccessibilityService"

# 默认设备
SERIAL=$1

if [ -z "$SERIAL" ]; then
    # 如果没传参数，尝试获取第一个设备
    SERIAL=$(adb devices | grep -v "List" | head -n 1 | cut -f 1)
fi

if [ -z "$SERIAL" ]; then
    echo "[错误] 未检测到设备，请确保手机已连接并开启 ADB 调试。"
    exit 1
fi

echo "[ApkClaw] 正在为设备 $SERIAL 上的 $PKG 授予权限..."

echo "[1/5] 授予文件读写权限..."
adb -s $SERIAL shell pm grant $PKG android.permission.READ_EXTERNAL_STORAGE 2>/dev/null
adb -s $SERIAL shell pm grant $PKG android.permission.WRITE_EXTERNAL_STORAGE 2>/dev/null
adb -s $SERIAL shell appops set $PKG MANAGE_EXTERNAL_STORAGE allow 2>/dev/null

echo "[2/5] 授予系统窗口权限 (悬浮窗)..."
adb -s $SERIAL shell appops set $PKG SYSTEM_ALERT_WINDOW allow

echo "[3/5] 重绑无障碍服务..."
adb -s $SERIAL shell settings delete secure enabled_accessibility_services >/dev/null 2>&1
adb -s $SERIAL shell settings put secure accessibility_enabled 0
sleep 1
adb -s $SERIAL shell settings put secure enabled_accessibility_services $SERVICE
adb -s $SERIAL shell settings put secure accessibility_enabled 1
adb -s $SERIAL shell am start -n $PKG/.ui.splash.SplashActivity >/dev/null 2>&1
sleep 4

echo "[4/5] 授予通知权限..."
adb -s $SERIAL shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null

echo "[5/5] 加入电池优化白名单..."
adb -s $SERIAL shell dumpsys deviceidle whitelist +$PKG 2>/dev/null
adb -s $SERIAL shell appops set $PKG REQUEST_IGNORE_BATTERY_OPTIMIZATIONS allow 2>/dev/null

echo ""
echo "[验证] 权限状态:"
adb -s $SERIAL shell appops get $PKG SYSTEM_ALERT_WINDOW
adb -s $SERIAL shell appops get $PKG MANAGE_EXTERNAL_STORAGE
ACC_STATUS=$(adb -s $SERIAL shell settings get secure enabled_accessibility_services)
if [[ $ACC_STATUS == *"$PKG"* ]]; then
    echo "Accessibility setting: ENABLED"
else
    echo "Accessibility setting: DISABLED"
fi
if adb -s $SERIAL shell dumpsys accessibility | grep -qi "Bound services:{Service"; then
    echo "Accessibility service: BOUND"
else
    echo "Accessibility service: NOT_BOUND"
fi

echo ""
echo "[ApkClaw] 权限授予完成！"
