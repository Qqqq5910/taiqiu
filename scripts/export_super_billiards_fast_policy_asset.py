"""Export the distilled billiards fast policy into Android assets.

Usage:
    python scripts/export_super_billiards_fast_policy_asset.py
    python scripts/export_super_billiards_fast_policy_asset.py --input work/super_billiards_dataset/fast_policy.json
"""

from __future__ import annotations

import argparse
import json
import shutil
import sys
from datetime import datetime, timezone
from pathlib import Path

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8")

REPO_ROOT = Path(__file__).resolve().parents[1]
DEFAULT_INPUT = REPO_ROOT / "work" / "super_billiards_dataset" / "fast_policy.json"
DEFAULT_OUTPUT = REPO_ROOT / "app" / "src" / "main" / "assets" / "game" / "super_billiards_fast_policy.json"


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Export Super Billiards fast policy into app assets")
    parser.add_argument("--input", type=Path, default=DEFAULT_INPUT, help="fast_policy.json path")
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT, help="Android asset output path")
    return parser.parse_args()


def main() -> int:
    args = parse_args()
    input_path = args.input.resolve()
    output_path = args.output.resolve()
    if not input_path.exists():
        raise SystemExit(f"fast policy not found: {input_path}")
    policy = json.loads(input_path.read_text(encoding="utf-8"))
    policy["asset_exported_at"] = datetime.now(timezone.utc).isoformat()
    policy["asset_source"] = str(input_path.relative_to(REPO_ROOT) if input_path.is_relative_to(REPO_ROOT) else input_path)
    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_text(json.dumps(policy, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"exported={output_path}")
    print(f"rows={policy.get('rows')} accuracy={(policy.get('leave_one_out') or {}).get('accuracy')}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
