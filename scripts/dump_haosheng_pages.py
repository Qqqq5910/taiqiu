"""好省 App 页面 UI 结构 dump 脚本。

交互式逐页 dump 好省 App 各页面的 UI 树，
用于分析节点结构、resource-id、文字标签，指导自动化代码编写。

Usage:
    python scripts/dump_haosheng_pages.py
"""

import subprocess
import sys
from pathlib import Path

PACKAGE = "com.hs.julijuwai.android"
DUMP_DIR = Path(__file__).resolve().parent.parent / "data" / "haosheng_pages"
DUMP_DIR.mkdir(parents=True, exist_ok=True)

SERIAL: str | None = "3029b43c"


def adb_cmd(*args) -> list[str]:
    base = ["adb"]
    if SERIAL:
        base += ["-s", SERIAL]
    return base + list(args)


def detect_device() -> str:
    if SERIAL:
        return SERIAL
    result = subprocess.run(["adb", "devices"], capture_output=True, text=True)
    devices = [
        line.split()[0]
        for line in result.stdout.strip().split("\n")[1:]
        if line.strip() and "device" in line
    ]
    if not devices:
        print("\n❌ 未检测到 adb 设备，请先连接手机并开启 USB 调试")
        sys.exit(1)
    serial = devices[0]
    if len(devices) > 1:
        print(f"检测到 {len(devices)} 台设备，自动选择: {serial}")
    return serial


def launch_app():
    print(f"\n启动好省 App ({PACKAGE}) ...")
    subprocess.run(
        adb_cmd("shell", "monkey", "-p", PACKAGE,
                "-c", "android.intent.category.LAUNCHER", "1"),
        capture_output=True, text=True,
    )
    print("✓ 启动命令已发送，请等待 App 打开\n")


def dump_via_adb(name: str) -> Path:
    remote_path = "/sdcard/window_dump.xml"
    result = subprocess.run(
        adb_cmd("shell", "uiautomator", "dump", "--compressed", remote_path),
        capture_output=True, text=True,
    )
    if result.returncode != 0:
        print("    (--compressed 不支持，回退到普通 dump)")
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
    global SERIAL

    print("\n" + "=" * 60)
    print("  好省 App — 页面 UI 结构 Dump")
    print("  输入页面名称即开始 dump，输入 q 退出")
    print("=" * 60)

    SERIAL = detect_device()
    print(f"使用设备: {SERIAL}")

    launch_app()

    counter = 0
    dumped: list[tuple[str, int]] = []

    while True:
        try:
            name = input("请输入页面名称 (q 退出): ").strip()
        except (EOFError, KeyboardInterrupt):
            print()
            break

        if not name:
            continue
        if name.lower() == "q":
            break

        counter += 1
        filename = f"{counter:03d}_{name}"
        try:
            path = dump_via_adb(filename)
            dumped.append((path.name, path.stat().st_size))
        except Exception as e:
            print(f"    ❌ dump 失败: {e}")
            counter -= 1

    if dumped:
        print(f"\n{'=' * 60}")
        print("  Dump 汇总清单")
        print(f"{'─' * 60}")
        for fname, size in dumped:
            print(f"    {fname:<40s} ({size:,} bytes)")
        print(f"{'─' * 60}")
        print(f"  共 {len(dumped)} 个文件，保存在: {DUMP_DIR}")
        print(f"{'=' * 60}")
    else:
        print("\n未 dump 任何文件。")


if __name__ == "__main__":
    main()
