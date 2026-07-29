"""Run VLM teacher review for Super Billiards Master samples.

Reads `llm_review_queue.jsonl`, sends each item plus local before/after
screenshots to an OpenAI-compatible Chat Completions endpoint, and writes
`llm_reviews.jsonl` that can be merged by `apply_super_billiards_reviews.py`.

Usage:
    python scripts/run_super_billiards_llm_review.py path/to/llm_review_queue.jsonl
    python scripts/run_super_billiards_llm_review.py path/to/llm_review_queue.jsonl --max-items 8
"""

from __future__ import annotations

import argparse
import base64
import json
import mimetypes
import os
import re
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8")
if hasattr(sys.stderr, "reconfigure"):
    sys.stderr.reconfigure(encoding="utf-8")

DEFAULT_BASE_URL = "https://api.yuanliapi.com/v1"
DEFAULT_MODEL = "gpt-5.5"
REVIEW_KEYS = {
    "label_status",
    "trainable",
    "outcome",
    "failure_reason",
    "angle_label",
    "power_label",
    "strategy_label",
    "detected_issues",
    "correct_action",
    "correct_power",
    "should_aim",
    "should_keep_current_direction",
    "direction_label",
    "target_lock_label",
    "should_lock_target",
    "aim_adjustment_required_but_skipped",
    "target_prediction_confirmed",
    "best_candidate_id",
    "candidate_rankings",
    "correct_delta_angle_deg",
    "final_angle_error_deg",
    "aim_control_trainable",
    "aim_control_feedback",
    "trainable_role",
    "target_quality",
    "confidence",
    "teacher_notes",
}

ISSUE_LABELS = [
    "ranked_should_not_safety",
    "power_too_light",
    "unnecessary_turn",
    "turn_failed_no_pot",
    "missed_start_button",
    "llm_timeout_hurt_timing",
    "fallback_spam",
    "wrong_pocket",
    "wrong_target_or_illegal",
    "cue_control_failed",
    "not_trainable_fallback",
    "target_lock_broken",
    "aim_adjustment_skipped",
    "target_prediction_unconfirmed",
    "non_target_ball_potted",
    "none",
    "unknown",
]

DIRECTION_LABELS = ["keep_current_direction", "aim_required", "aim_unnecessary", "aim_failed", "no_shot", "unknown"]
TARGET_LOCK_LABELS = ["same_target", "switched_target", "no_target", "unknown"]


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Run gpt-5.5 teacher labels for Super Billiards Master review queue")
    parser.add_argument("queue", type=Path, help="llm_review_queue.jsonl path")
    parser.add_argument("--output", type=Path, default=None, help="output reviews JSONL; default: llm_reviews.jsonl next to queue")
    parser.add_argument("--base-url", default=os.getenv("LLM_BASE_URL") or DEFAULT_BASE_URL)
    parser.add_argument("--model", default=os.getenv("LLM_REVIEW_MODEL") or DEFAULT_MODEL)
    parser.add_argument("--api-key", default=None, help="API key; default from env or local.properties")
    parser.add_argument("--max-items", type=int, default=0, help="max queue items to process; 0 means all")
    parser.add_argument("--image-limit", type=int, default=3, help="max existing local images per item")
    parser.add_argument("--timeout", type=int, default=90, help="HTTP timeout seconds")
    parser.add_argument("--retries", type=int, default=3, help="retry attempts per item")
    parser.add_argument("--temperature", type=float, default=0.0)
    parser.add_argument("--max-output-tokens", type=int, default=700)
    parser.add_argument("--no-resume", action="store_true", help="do not skip rows already in output")
    parser.add_argument("--dry-run", action="store_true", help="build payloads but do not call API")
    return parser.parse_args()


def read_local_properties(path: Path = Path("local.properties")) -> dict[str, str]:
    values: dict[str, str] = {}
    if not path.exists():
        return values
    for line in path.read_text(encoding="utf-8", errors="ignore").splitlines():
        text = line.strip()
        if not text or text.startswith("#") or "=" not in text:
            continue
        key, value = text.split("=", 1)
        values[key.strip()] = value.strip()
    return values


def resolve_api_key(explicit: str | None) -> str:
    if explicit:
        return explicit.strip()
    for key in ["OPENAI_API_KEY", "YUANLI_API_KEY", "LLM_API_KEY"]:
        value = os.getenv(key)
        if value:
            return value.strip()
    local = read_local_properties()
    for key in ["llmApiKey", "openaiApiKey", "yuanliApiKey"]:
        value = local.get(key)
        if value:
            return value.strip()
    raise RuntimeError("API key not found. Set OPENAI_API_KEY/YUANLI_API_KEY/LLM_API_KEY or local.properties llmApiKey.")


def read_jsonl(path: Path) -> list[dict[str, Any]]:
    rows: list[dict[str, Any]] = []
    with path.open("r", encoding="utf-8") as handle:
        for line_number, line in enumerate(handle, 1):
            text = line.strip()
            if not text:
                continue
            row = json.loads(text)
            if isinstance(row, dict):
                row["_queue_line"] = line_number
                rows.append(row)
    return rows


def append_jsonl(path: Path, row: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("a", encoding="utf-8", newline="\n") as handle:
        handle.write(json.dumps(row, ensure_ascii=False, separators=(",", ":")))
        handle.write("\n")


def output_path_for(queue: Path, explicit: Path | None) -> Path:
    if explicit:
        return explicit.resolve()
    return queue.resolve().with_name("llm_reviews.jsonl")


def item_key(row: dict[str, Any]) -> tuple[str, int, str] | None:
    try:
        return str(row.get("session_id") or ""), int(row.get("step")), str(row.get("sample_type") or "")
    except (TypeError, ValueError):
        return None


def reviewed_keys(output: Path) -> set[tuple[str, int, str]]:
    if not output.exists():
        return set()
    keys: set[tuple[str, int, str]] = set()
    for row in read_jsonl(output):
        key = item_key(row)
        if key:
            keys.add(key)
    return keys


def existing_image_paths(row: dict[str, Any], limit: int) -> list[Path]:
    paths: list[Path] = []
    for value in row.get("image_paths") or []:
        path = Path(str(value))
        if path.exists() and path.is_file() and path not in paths:
            paths.append(path)
        if len(paths) >= limit:
            break
    return paths


def image_content_item(path: Path) -> dict[str, Any]:
    mime_type = mimetypes.guess_type(path.name)[0] or "image/jpeg"
    encoded = base64.b64encode(path.read_bytes()).decode("ascii")
    return {
        "type": "image_url",
        "image_url": {
            "url": f"data:{mime_type};base64,{encoded}",
            "detail": "low",
        },
    }


def normalized_game_mode(row: dict[str, Any]) -> str:
    mode: Any = row.get("game_mode")
    prompt = row.get("prompt") if isinstance(row.get("prompt"), dict) else {}
    if not mode and isinstance(prompt, dict):
        current = prompt.get("current_sample")
        if isinstance(current, dict):
            mode = current.get("game_mode")
    return str(mode or "").strip().lower().replace("-", "_").replace(" ", "_")


def mode_review_guidance(row: dict[str, Any]) -> str:
    mode = normalized_game_mode(row)
    if mode in {"8_ball_ranked", "8ball_ranked", "ranked_8_ball"}:
        return "8 球排位不是斯诺克：不要把防守/safety 当成目标；outcome 不要用 safety_ok，strategy_label 不要用 safety，按进球、走位、合法性和明显犯规风险评价。"
    if "snooker" in mode:
        return "斯诺克可以考虑防守、不犯规和下一杆位置。"
    return "8 球/9 球优先进球和走位；只有斯诺克额外考虑防守。"


def compact_for_prompt(row: dict[str, Any]) -> dict[str, Any]:
    prompt = row.get("prompt") if isinstance(row.get("prompt"), dict) else {}
    current = prompt.get("current_sample") if isinstance(prompt, dict) else None
    prompt_summary = {
        key: prompt[key]
        for key in ["task", "mode_guidance", "allowed_labels", "output_schema"]
        if isinstance(prompt, dict) and key in prompt
    }
    return {
        "session_id": row.get("session_id"),
        "step": row.get("step"),
        "sample_type": row.get("sample_type"),
        "game_mode": row.get("game_mode"),
        "priority": row.get("priority"),
        "current_sample": current,
        "prompt_summary": prompt_summary or None,
        "expected_output": row.get("expected_output"),
    }


def build_messages(row: dict[str, Any], images: list[Path]) -> list[dict[str, Any]]:
    mode_guidance = mode_review_guidance(row)
    text = "\n".join([
        "你是台球游戏智能体的复盘老师。只输出一个合法 JSON 对象，不要 Markdown。",
        "根据图片顺序判断：第 1 张是击球前，后续通常是击球后/下一帧/结算页。",
        mode_guidance,
        "重点判断是否目标球进袋、是否选错目标/袋口、是否有遮挡、角度过大、力度不合适、黑 8 犯规风险、点击转向是否失效。",
        "必须主动发现人工容易看到的问题：不该防守、力度太轻、明明能直接打却转向、转向后没进、开始/弹窗没点、VLM 超时影响节奏、fallback 连续刷杆、锁定目标后中途换球。",
        "detected_issues 只能从这些标签选择：" + ",".join(ISSUE_LABELS) + "。没有明确问题用 none，不确定用 unknown。",
        "direction_label 只能从这些标签选择：" + ",".join(DIRECTION_LABELS) + "。当前线能进或够好就 keep_current_direction；当前线不行但目标三点清楚才 aim_required；明明能直接打却转向用 aim_unnecessary；转向后没进/没变线用 aim_failed；非击球流程用 no_shot。",
        "target_lock_label 只能从这些标签选择：" + ",".join(TARGET_LOCK_LABELS) + "。observed/selected/executable 候选同一目标球和袋口用 same_target；同一杆内改成别的目标球或袋口用 switched_target；没有目标用 no_target。",
        "选定目标后只针对这个目标判断 cue->ghost/contact point 和 target->pocket 预测线；不要奖励换到另一个更容易的球。",
        "如果有 current_sample.features.aim_control_data_chain，按“相对几何 -> signed delta_angle_deg -> 触控校准 -> 闭环剩余误差”复盘；correct_delta_angle_deg 只写几何修正角，不写屏幕拖动坐标。拖动像素只作为校准层证据。",
        "如果有 current_sample.features.power_result_log，只把 requested_power/executed_power、alignment_confirmed、final_angle_error_deg、target_potted、cue_ball_potted 等作为力度结果证据；现阶段先记录不训练、不接管，不新增 teacher 输出字段。",
        "如果选定目标需要调方向但实际没有 localAimScan/geometry_aim，标 aim_adjustment_skipped 和 aim_adjustment_required_but_skipped=true；如果该目标无任何可确认一杆进洞轨迹，保持当前方向满力打是允许的。",
        "如果 confirmation.targetPotPathConfirmed=false 或 action_status/detail 含 unconfirmed，标 target_prediction_unconfirmed，target_prediction_confirmed=false，不要把随机进球当正样本。",
        "球数减少只代表有球进袋。必须对照选定目标球与前后截图；如果选定目标球仍在、只是另一颗球进袋，标 non_target_ball_potted，outcome=miss，trainable_role=correction。",
        "如果 current_sample.features.shot_candidates 存在，必须输出 candidate_rankings 数组并给 best_candidate_id；按合法性、切角、遮挡、进攻价值排序，reject/犯规候选低分。",
        "correct_action/correct_power/should_aim/should_keep_current_direction/direction_label 要描述老师认为当时更应该执行的动作，而不是照抄原动作。",
        "trainable_role：positive=可学正样本，negative=失败负样本，correction=可学纠正动作，flow_only=只学流程点击，not_trainable=不进训练。",
        "如果几何线看起来正确但下一帧没明显变线或没打到目标球，优先考虑 cue_control_failed。",
        "如果目标袋口不是六个合法袋口，标 wrong_pocket。8 球未到最后阶段却主动选黑 8，标 foul_risk 或 strategy_error。",
        "严格遵守 queue_item.expected_output 和 prompt_summary.allowed_labels，不要输出未允许的 outcome 或 strategy_label。",
        "输出字段必须完全符合 expected_output 中的 schema，confidence 和 correct_power 用 0~1 数字；无法判断 correct_power、correct_delta_angle_deg 或 final_angle_error_deg 时用 null。",
        "",
        "queue_item=",
        json.dumps(compact_for_prompt(row), ensure_ascii=False, separators=(",", ":")),
    ])
    content: list[dict[str, Any]] = [{"type": "text", "text": text}]
    for image in images:
        content.append(image_content_item(image))
    return [{"role": "user", "content": content}]


def response_to_text(response: dict[str, Any]) -> str:
    output_text = response.get("output_text")
    if isinstance(output_text, str) and output_text.strip():
        return output_text.strip()
    choices = response.get("choices")
    if isinstance(choices, list) and choices:
        message = (choices[0] or {}).get("message") or {}
        content = message.get("content")
        if isinstance(content, str) and content.strip():
            return content.strip()
        if isinstance(content, list):
            parts: list[str] = []
            for item in content:
                if isinstance(item, dict):
                    text = item.get("text")
                    if isinstance(text, str):
                        parts.append(text)
            joined = "\n".join(parts).strip()
            if joined:
                return joined
    return ""


def parse_json_from_text(text: str) -> dict[str, Any] | None:
    cleaned = text.strip()
    if cleaned.startswith("```"):
        cleaned = re.sub(r"^```(?:json)?\s*", "", cleaned, flags=re.IGNORECASE)
        cleaned = re.sub(r"\s*```$", "", cleaned)
    try:
        value = json.loads(cleaned)
        return value if isinstance(value, dict) else None
    except json.JSONDecodeError:
        pass
    match = re.search(r"\{.*\}", cleaned, flags=re.DOTALL)
    if not match:
        return None
    try:
        value = json.loads(match.group(0))
        return value if isinstance(value, dict) else None
    except json.JSONDecodeError:
        return None


def validate_review(payload: dict[str, Any] | None) -> dict[str, Any] | None:
    if not payload or not REVIEW_KEYS.intersection(payload.keys()):
        return None
    payload.setdefault("label_status", "reviewed")
    payload.setdefault("trainable", True)
    return payload


def post_chat_completion(
    base_url: str,
    api_key: str,
    model: str,
    messages: list[dict[str, Any]],
    temperature: float,
    max_output_tokens: int,
    timeout: int,
) -> dict[str, Any]:
    endpoint = base_url.rstrip("/") + "/chat/completions"
    body = {
        "model": model,
        "messages": messages,
        "temperature": temperature,
        "max_tokens": max_output_tokens,
        "response_format": {"type": "json_object"},
    }
    request = urllib.request.Request(
        endpoint,
        data=json.dumps(body, ensure_ascii=False).encode("utf-8"),
        headers={
            "Authorization": f"Bearer {api_key}",
            "Content-Type": "application/json",
        },
        method="POST",
    )
    with urllib.request.urlopen(request, timeout=timeout) as response:
        return json.loads(response.read().decode("utf-8"))


def review_item(args: argparse.Namespace, api_key: str, row: dict[str, Any]) -> dict[str, Any]:
    images = existing_image_paths(row, args.image_limit)
    messages = build_messages(row, images)
    if args.dry_run:
        return {
            "session_id": row.get("session_id"),
            "step": row.get("step"),
            "source_file": row.get("source_file"),
            "source_line": row.get("source_line"),
            "image_paths": [str(path) for path in images],
            "dry_run": True,
        }

    last_error = ""
    for attempt in range(1, args.retries + 1):
        try:
            raw = post_chat_completion(
                base_url=args.base_url,
                api_key=api_key,
                model=args.model,
                messages=messages,
                temperature=args.temperature,
                max_output_tokens=args.max_output_tokens,
                timeout=args.timeout,
            )
            content = response_to_text(raw)
            review = validate_review(parse_json_from_text(content))
            if review:
                return {
                    "session_id": row.get("session_id"),
                    "step": row.get("step"),
                    "sample_type": row.get("sample_type"),
                    "source_file": row.get("source_file"),
                    "source_line": row.get("source_line"),
                    "model": args.model,
                    "image_paths": [str(path) for path in images],
                    "review": review,
                    "llm_output": content,
                    "usage": raw.get("usage"),
                    "attempts": attempt,
                }
            last_error = f"empty_or_unparseable_content: {content[:200]!r}"
        except urllib.error.HTTPError as exc:
            body = exc.read().decode("utf-8", errors="replace")
            last_error = f"http_{exc.code}: {body[:500]}"
        except Exception as exc:  # noqa: BLE001 - CLI should keep going and log the reason.
            last_error = f"{type(exc).__name__}: {exc}"
        if attempt < args.retries:
            time.sleep(1.5 * attempt)
    return {
        "session_id": row.get("session_id"),
        "step": row.get("step"),
        "sample_type": row.get("sample_type"),
        "source_file": row.get("source_file"),
        "source_line": row.get("source_line"),
        "model": args.model,
        "image_paths": [str(path) for path in images],
        "error": last_error,
        "attempts": args.retries,
    }


def main() -> int:
    args = parse_args()
    if not args.queue.exists():
        print(f"queue not found: {args.queue}", file=sys.stderr)
        return 1
    output = output_path_for(args.queue, args.output)
    rows = read_jsonl(args.queue)
    if args.max_items > 0:
        rows = rows[: args.max_items]
    done = set() if args.no_resume else reviewed_keys(output)
    pending = [row for row in rows if item_key(row) not in done]
    print(f"queue_items={len(rows)} pending={len(pending)} output={output}")
    api_key = "" if args.dry_run else resolve_api_key(args.api_key)
    ok = 0
    failed = 0
    for index, row in enumerate(pending, 1):
        key = item_key(row)
        print(f"[{index}/{len(pending)}] reviewing session={row.get('session_id')} step={row.get('step')} images={len(existing_image_paths(row, args.image_limit))}")
        result = review_item(args, api_key, row)
        append_jsonl(output, result)
        if result.get("dry_run"):
            ok += 1
            print("  dry_run ok")
        elif "review" in result:
            ok += 1
            review = result["review"]
            print(f"  ok outcome={review.get('outcome')} reason={review.get('failure_reason')} confidence={review.get('confidence')}")
        else:
            failed += 1
            print(f"  failed key={key} error={result.get('error')}")
    print(f"done ok={ok} failed={failed} output={output}")
    return 0 if failed == 0 else 2


if __name__ == "__main__":
    raise SystemExit(main())
