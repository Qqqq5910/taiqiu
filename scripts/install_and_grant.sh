#!/bin/bash

# ============================================================
#  ApkClaw 自动安装、启动、授权脚本
#  交互式选择设备 → 安装 Debug APK → 启动应用 → 授权权限
#  支持 USB + 无线 ADB（mDNS 自动发现）
# ============================================================

PKG="com.apk.claw.android"
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_DIR="$(dirname "$SCRIPT_DIR")"

echo "============================================"
echo "  ApkClaw 一键安装 & 授权脚本"
echo "============================================"
echo ""

# ============================================================
#  Step 1: 检测设备列表（mDNS 自动发现）
# ============================================================
echo "[Step 1/6] 检测已连接的 Android 设备..."

# ---- 1a: 通过 mDNS 自动发现同一 WiFi 下的无线设备 ----
echo "[无线] 正在通过 mDNS 扫描同一 WiFi 下的设备..."
MDNS_OUTPUT=$(adb mdns services 2>&1)
MDNS_COUNT=0

if echo "$MDNS_OUTPUT" | grep -q '_adb-tls-connect._tcp'; then
    while IFS=$'\t' read -r service_name service_type addr; do
        [[ -z "$addr" ]] && continue
        [[ "$addr" != *:* ]] && continue
        if ! adb devices 2>/dev/null | grep -q "${addr}[[:space:]]*device"; then
            echo "  -> 连接 $addr ..."
            adb connect "$addr" 2>/dev/null
            MDNS_COUNT=$((MDNS_COUNT + 1))
        fi
    done <<< "$(echo "$MDNS_OUTPUT" | grep '_adb-tls-connect._tcp')"
    [ "$MDNS_COUNT" -gt 0 ] && echo "[无线] mDNS 自动发现并连接了 $MDNS_COUNT 台设备"
fi

echo ""

DEVICES=$(adb devices | awk 'NR>1 && /device$/ {print $1}')

# ---- 1b: 无设备时的手动连接 ----
if [ -z "$DEVICES" ]; then
    echo "[提示] 未检测到任何设备，尝试手动连接..."
    echo "（提示：确保手机已开启无线调试，并在同一局域网内）"
    echo ""

    read -p "请输入设备 IP 地址: " WIFI_IP
    read -p "请输入端口: " WIFI_PORT

    echo "正在连接 $WIFI_IP:$WIFI_PORT ..."
    adb connect "$WIFI_IP:$WIFI_PORT"

    echo ""
    DEVICES=$(adb devices | awk 'NR>1 && /device$/ {print $1}')
fi

if [ -z "$DEVICES" ]; then
    echo "[错误] 未检测到任何设备，请确保:"
    echo "  1. USB 调试/无线调试已开启"
    echo "  2. 设备与电脑在同一网络"
    echo "  3. 已授权此电脑的 ADB 调试"
    exit 1
fi

# ============================================================
#  Step 2: 按 ro.serialno 去重，选择设备（支持多选）
#  同一物理设备只显示一条，保留最优连接
# ============================================================
echo "[Step 2/6] 选择目标设备（按物理设备去重）..."
echo ""

# ---- 2a: 收集所有连接信息，按 ro.serialno 去重 ----
ALL_ADB=()
ALL_PHYS=()
ALL_MODEL=()
ALL_IS_USB=()
ALL_PORT=()

while IFS= read -r adb_serial; do
    phys_serial=$(adb -s "$adb_serial" shell getprop ro.serialno 2>/dev/null < /dev/null | tr -d '\r' || true)
    [ -z "$phys_serial" ] && continue

    model=$(adb -s "$adb_serial" shell getprop ro.product.model 2>/dev/null < /dev/null | tr -d '\r' || true)

    ALL_ADB+=("$adb_serial")
    ALL_PHYS+=("$phys_serial")
    ALL_MODEL+=("$model")

    if [[ "$adb_serial" == *:* ]]; then
        ALL_IS_USB+=(0)
        ALL_PORT+=("${adb_serial##*:}")
    else
        ALL_IS_USB+=(1)
        ALL_PORT+=(0)
    fi
done <<< "$DEVICES"

TOTAL_CONNS=${#ALL_ADB[@]}

# ---- 2b: 构建去重后的设备列表（按 ro.serialno 唯一） ----
# 去重策略：USB 优先于 WiFi；WiFi 中端口号小的优先
DEDUP_PHYS=()
DEDUP_BEST_ADB=()
DEDUP_MODEL=()
DEDUP_CONN_TYPE=()

for ((i=0; i<TOTAL_CONNS; i++)); do
    phys="${ALL_PHYS[$i]}"
    adb_sn="${ALL_ADB[$i]}"
    is_usb="${ALL_IS_USB[$i]}"
    port="${ALL_PORT[$i]}"

    found_idx=-1
    for ((j=0; j<${#DEDUP_PHYS[@]}; j++)); do
        if [ "${DEDUP_PHYS[$j]}" = "$phys" ]; then
            found_idx=$j
            break
        fi
    done

    if [ "$found_idx" -ge 0 ]; then
        if [ "$is_usb" -eq 1 ]; then
            DEDUP_BEST_ADB[$found_idx]="$adb_sn"
            if [ "${DEDUP_CONN_TYPE[$found_idx]}" = "WiFi" ]; then
                DEDUP_CONN_TYPE[$found_idx]="USB+WiFi"
            fi
        else
            if [ "${DEDUP_CONN_TYPE[$found_idx]}" = "WiFi" ]; then
                existing_port="${ALL_PORT[$found_idx]:-99999}"
                for ((k=0; k<TOTAL_CONNS; k++)); do
                    if [ "${ALL_PHYS[$k]}" = "$phys" ] && [ "${ALL_ADB[$k]}" = "${DEDUP_BEST_ADB[$found_idx]}" ]; then
                        existing_port="${ALL_PORT[$k]}"
                        break
                    fi
                done
                if [ "$port" -lt "$existing_port" ] 2>/dev/null; then
                    DEDUP_BEST_ADB[$found_idx]="$adb_sn"
                fi
            elif [ "${DEDUP_CONN_TYPE[$found_idx]}" = "USB" ]; then
                DEDUP_CONN_TYPE[$found_idx]="USB+WiFi"
            fi
        fi
    else
        DEDUP_PHYS+=("$phys")
        DEDUP_BEST_ADB+=("$adb_sn")
        DEDUP_MODEL+=("${ALL_MODEL[$i]}")
        if [ "$is_usb" -eq 1 ]; then
            DEDUP_CONN_TYPE+=("USB")
        else
            DEDUP_CONN_TYPE+=("WiFi")
        fi
    fi
done

DEVICE_COUNT=${#DEDUP_PHYS[@]}

# ---- 2c: 显示去重后的设备列表 ----
if [ "$DEVICE_COUNT" -eq 0 ]; then
    echo "[错误] 无法获取任何设备的 ro.serialno"
    exit 1
fi

echo "检测到 $DEVICE_COUNT 台物理设备 (共 $TOTAL_CONNS 个连接):"
echo ""
for ((i=0; i<DEVICE_COUNT; i++)); do
    idx=$((i + 1))
    echo "  [$idx] ${DEDUP_PHYS[$i]}  (${DEDUP_MODEL[$i]}) [${DEDUP_CONN_TYPE[$i]}]"
done
echo ""

echo "选择方式:"
echo "  - 单选: 输入编号，如 2"
echo "  - 多选: 逗号分隔，如 1,3"
echo "  - 范围: 如 2-5"
echo "  - 全选: 输入 all 或 a"
echo ""

read -p "请输入设备编号: " SELECTION

# ---- 2d: 解析选择，使用最优 ADB 序列号（同时记录连接类型） ----
SELECTED_SERIALS=()
SELECTED_CONN_TYPES=()

add_selected() {
    local phys_idx=$1
    SELECTED_SERIALS+=("${DEDUP_BEST_ADB[$phys_idx]}")
    SELECTED_CONN_TYPES+=("${DEDUP_CONN_TYPE[$phys_idx]}")
}

if [[ "$SELECTION" =~ ^[Aa][Ll][Ll]$ ]] || [[ "$SELECTION" == "a" ]] || [[ "$SELECTION" == "A" ]]; then
    for ((i=0; i<DEVICE_COUNT; i++)); do
        add_selected "$i"
    done
    echo "已选择全部 $DEVICE_COUNT 台设备"
else
    # 先按逗号分割
    IFS=',' read -ra RAW_ITEMS <<< "$SELECTION"
    for raw_item in "${RAW_ITEMS[@]}"; do
        raw_item=$(echo "$raw_item" | tr -d ' ')
        # 处理范围格式，如 2-5
        if [[ "$raw_item" =~ ^([0-9]+)-([0-9]+)$ ]]; then
            range_start="${BASH_REMATCH[1]}"
            range_end="${BASH_REMATCH[2]}"
            if [ "$range_start" -lt 1 ] || [ "$range_end" -gt "$DEVICE_COUNT" ] || [ "$range_start" -gt "$range_end" ]; then
                echo "[错误] 无效的范围: $raw_item"
                exit 1
            fi
            for ((r=range_start; r<=range_end; r++)); do
                add_selected "$((r - 1))"
            done
        elif [[ "$raw_item" =~ ^[0-9]+$ ]]; then
            if [ "$raw_item" -lt 1 ] || [ "$raw_item" -gt "$DEVICE_COUNT" ]; then
                echo "[错误] 无效的设备编号: $raw_item"
                exit 1
            fi
            add_selected "$((raw_item - 1))"
        else
            echo "[错误] 无效的输入: $raw_item"
            exit 1
        fi
    done
fi

echo ""
echo "已选择 ${#SELECTED_SERIALS[@]} 台设备:"
for ((i=0; i<${#SELECTED_SERIALS[@]}; i++)); do
    echo "  - ${SELECTED_SERIALS[$i]}  [${SELECTED_CONN_TYPES[$i]}]"
done
echo ""

# ============================================================
#  Step 3: 一次性构建 APK
# ============================================================
echo "[Step 3/6] 构建 Debug APK ..."

cd "$PROJECT_DIR"
./gradlew assembleDebug

BUILD_EXIT_CODE=$?
if [ $BUILD_EXIT_CODE -ne 0 ]; then
    echo "[错误] gradlew assembleDebug 构建失败，退出码: $BUILD_EXIT_CODE"
    exit 1
fi

# 找到生成的 APK
APK_FILE=$(find "$PROJECT_DIR/app/build/outputs/apk/debug" -name "*.apk" 2>/dev/null | head -1)
if [ -z "$APK_FILE" ]; then
    echo "[错误] 找不到 Debug APK 文件"
    exit 1
fi
echo "APK: $APK_FILE"
echo ""

# ============================================================
#  Step 4-6: 对每台设备依次安装、验证、启动、授权
# ============================================================
TOTAL=${#SELECTED_SERIALS[@]}
CURRENT=0

for i in "${!SELECTED_SERIALS[@]}"; do
    SERIAL="${SELECTED_SERIALS[$i]}"
    CONN_TYPE="${SELECTED_CONN_TYPES[$i]}"
    CURRENT=$((CURRENT + 1))
    echo "============================================"
    echo "  [$CURRENT/$TOTAL] 处理设备: $SERIAL"
    echo "============================================"
    echo ""

    # Step 4: 安装 APK
    echo "[Step 4/6] 安装 APK 到设备 $SERIAL ..."

    adb -s "$SERIAL" install -r "$APK_FILE"

    INSTALL_EXIT_CODE=$?
    if [ $INSTALL_EXIT_CODE -ne 0 ]; then
        echo "[错误] adb install 执行失败，退出码: $INSTALL_EXIT_CODE"
        echo "[跳过] 设备 $SERIAL 安装失败，继续处理下一台..."
        echo ""
        continue
    fi

    # Step 5: 轮询检查安装是否成功
    echo "[Step 5/6] 验证安装状态..."

    MAX_WAIT=60
    WAIT_INTERVAL=2
    ELAPSED=0

    while [ $ELAPSED -lt $MAX_WAIT ]; do
        PACKAGE_LIST=$(adb -s "$SERIAL" shell pm list packages "$PKG" 2>/dev/null | tr -d '\r' || true)
        if echo "$PACKAGE_LIST" | grep -q "$PKG"; then
            echo "安装验证成功: $PKG 已安装"
            break
        fi
        echo "等待安装完成... ($ELAPSED s / $MAX_WAIT s)"
        sleep $WAIT_INTERVAL
        ELAPSED=$((ELAPSED + WAIT_INTERVAL))
    done

    if [ $ELAPSED -ge $MAX_WAIT ]; then
        echo "[错误] 安装超时，未检测到 $PKG"
        echo "[跳过] 设备 $SERIAL 安装验证失败，继续处理下一台..."
        echo ""
        continue
    fi

    echo ""

    # Step 6: 使用 monkey 启动应用
    echo "[Step 6/6] 启动应用..."

    adb -s "$SERIAL" shell monkey -p "$PKG" 1

    echo "应用已启动，等待 3 秒..."
    sleep 3

    echo ""

    # Step 7: 授权权限
    echo "[Step 7/6] 授予权限..."

    GRANT_SCRIPT="$SCRIPT_DIR/grant_permissions.sh"

    if [ ! -f "$GRANT_SCRIPT" ]; then
        echo "[错误] 找不到授权脚本: $GRANT_SCRIPT"
        echo "[跳过] 设备 $SERIAL 授权失败，继续处理下一台..."
        echo ""
        continue
    fi

    bash "$GRANT_SCRIPT" "$SERIAL"

    echo ""

    # Step 8: 纯 USB 设备自动开启无线调试
    if [ "$CONN_TYPE" = "USB" ]; then
        echo "============================================"
        echo "  纯 USB 连接，自动开启无线调试..."
        echo "============================================"
        echo ""

        WIFI_IP=$(adb -s "$SERIAL" shell ip route 2>/dev/null | awk '{print $9}' | head -1 || true)
        if [ -z "$WIFI_IP" ]; then
            WIFI_IP=$(adb -s "$SERIAL" shell ifconfig wlan0 2>/dev/null | grep 'inet addr' | cut -d: -f2 | awk '{print $1}' || true)
        fi
        if [ -z "$WIFI_IP" ]; then
            WIFI_IP=$(adb -s "$SERIAL" shell ip addr show wlan0 2>/dev/null | grep 'inet ' | awk '{print $2}' | cut -d/ -f1 | head -1 || true)
        fi

        if [ -n "$WIFI_IP" ]; then
            echo "设备 IP: $WIFI_IP"
            echo "正在开启无线调试 (端口 5555) ..."
            adb -s "$SERIAL" tcpip 5555 2>/dev/null
            sleep 2
            echo "正在连接 $WIFI_IP:5555 ..."
            adb connect "$WIFI_IP:5555"
            echo ""
            echo "[无线] 无线调试已开启 ($WIFI_IP:5555)"
            echo "[无线] 下次 mDNS 会自动发现此设备，无需插 USB 线！"
        else
            echo "[提示] 无法获取设备 IP，已跳过无线调试。"
        fi
    fi

    echo ""
done

echo "============================================"
echo "  安装 & 授权完成！"
echo "  共处理 ${TOTAL} 台设备"
echo "  包名: $PKG"
echo "============================================"