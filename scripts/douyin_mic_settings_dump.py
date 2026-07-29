"""抖音连线权限设置 UI 结构 dump 脚本。

逐步 dump 设置连线申请权限流程中每个页面的 UI 树，
用于分析节点结构、resource-id、文字标签，指导自动化代码编写。

Usage:
    python scripts/douyin_mic_settings_dump.py
"""

import subprocess
import sys
import time
from pathlib import Path

DUMP_DIR = Path(__file__).resolve().parent.parent / "data" / "douyin_mic_settings"
DUMP_DIR.mkdir(parents=True, exist_ok=True)

SERIAL = "3029b43c"


def adb_cmd(*args) -> list[str]:
    """构造 adb 命令，多设备时自动加 -s serial。"""
    base = ["adb"]
    if SERIAL:
        base += ["-s", SERIAL]
    return base + list(args)

PAGES = [
    ("1_anchor_live_room", "主播直播间（已开播，底部可见 连线/互动/更多 等按钮）"),
    ("2_connect_panel", "点击「连线」后弹出的面板（顶栏：房间模式 | 申请消息 | 邀请连线 | ⚙设置）"),
    ("3_settings_page", "点击右上角⚙扳手按钮后（顶栏变为「聊天室设置」）"),
    ("4_settings_scrolled", "在设置页向上滑动后（应能看到「连线权限」或「申请权限」相关条目）"),
    ("5_permission_detail", "点击权限条目后（顶栏变为「连线权限申请」，内容有「不需要申请」「需要申请」）"),
    ("6_permission_selected", "选中「需要申请」后（该选项右侧应出现红色对勾）"),
]


def dump_via_adb(name: str) -> Path:
    """通过 adb 获取 UI hierarchy XML。"""
    remote_path = "/sdcard/window_dump.xml"
    result = subprocess.run(
        adb_cmd("shell", "uiautomator", "dump", "--compressed", remote_path),
        capture_output=True, text=True,
    )
    if result.returncode != 0:
        print(f"    (--compressed 不支持，回退到普通 dump)")
        result = subprocess.run(
            adb_cmd("shell", "uiautomator", "dump", remote_path),
            capture_output=True, text=True,
        )
        if result.returncode != 0:
            raise RuntimeError(f"adb dump 失败: {result.stdout} {result.stderr}")
    local_path = DUMP_DIR / f"{name}.xml"
    pull = subprocess.run(
        adb_cmd("pull", remote_path, str(local_path)),
        capture_output=True, text=True,
    )
    if pull.returncode != 0:
        raise RuntimeError(f"adb pull 失败: {pull.stdout} {pull.stderr}")
    size = local_path.stat().st_size
    print(f"    ✓ 已保存 {local_path.name} ({size:,} bytes)")
    return local_path


def main():
    print("\n" + "=" * 60)
    print("  抖音连线权限设置 — UI 结构 Dump")
    print("  每一步会暂停，请手动操作到目标页面后按 Enter")
    print("=" * 60)

    global SERIAL
    # 检查 adb 连接
    result = subprocess.run(["adb", "devices"], capture_output=True, text=True)
    devices = [l.split()[0] for l in result.stdout.strip().split("\n")[1:] if l.strip() and "device" in l]
    if not devices:
        print("\n❌ 未检测到 adb 设备，请先连接手机并开启 USB 调试")
        sys.exit(1)
    if len(devices) > 1 and not SERIAL:
        SERIAL = devices[0]
        print(f"\n检测到多台设备，自动选择: {SERIAL}")
    elif not SERIAL:
        SERIAL = devices[0]
    print(f"使用设备: {SERIAL}")

    for name, description in PAGES:
        print(f"\n{'─' * 50}")
        print(f"  步骤: {description}")
        print(f"  文件: {name}.xml")
        resp = input("  准备好后按 Enter dump | 输入 s 跳过 | 输入 q 退出: ").strip().lower()
        if resp == "q":
            break
        if resp == "s":
            print("    → 已跳过")
            continue
        try:
            dump_via_adb(name)
        except Exception as e:
            print(f"    ❌ dump 失败: {e}")

    print(f"\n{'=' * 60}")
    print(f"  dump 完成！文件保存在: {DUMP_DIR}")
    print(f"{'=' * 60}")


if __name__ == "__main__":
    main()
