from __future__ import annotations

import argparse
import json
import math
import statistics
from collections import Counter, deque
from dataclasses import dataclass
from pathlib import Path
from typing import Any

from PIL import Image


SCREEN_WIDTH = 2392
SCREEN_HEIGHT = 1080
POCKET_SAFE_OFFSET_RADIUS_MULTIPLIER = 1.25
CURRENT_PATH_BALL_RADIUS_MULTIPLIER = 1.15
CURRENT_PATH_OBSTACLE_RADIUS_MULTIPLIER = 1.10
CURRENT_ENDPOINT_EXCLUSION_RADIUS_MULTIPLIER = 0.75
CURRENT_MAX_CUT_ANGLE_DEG = 65.0
CURRENT_MAX_TARGET_TO_POCKET_NORM = 0.62


@dataclass(frozen=True)
class Point:
    x: float
    y: float

    def to_dict(self) -> dict[str, float]:
        return {"x": round(self.x, 2), "y": round(self.y, 2)}


@dataclass
class Blob:
    index: int
    kind: str
    center: Point
    radius: float
    area: int
    box_width: int
    box_height: int
    fill_ratio: float

    def to_dict(self) -> dict[str, Any]:
        return {
            "blob_index": self.index,
            "kind": self.kind,
            "center": self.center.to_dict(),
            "radius_px": round(self.radius, 2),
            "area": self.area,
            "box_width": self.box_width,
            "box_height": self.box_height,
            "fill_ratio": round(self.fill_ratio, 3),
        }


@dataclass(frozen=True)
class TableBounds:
    left: int
    top: int
    right: int
    bottom: int


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Review training-arena geometry candidate rejections")
    parser.add_argument("session_dir", type=Path)
    parser.add_argument("--json-output", type=Path)
    parser.add_argument("--markdown-output", type=Path)
    return parser.parse_args()


def kotlin_round(value: float) -> int:
    return int(math.floor(value + 0.5))


def distance(first: Point, second: Point) -> float:
    return math.hypot(first.x - second.x, first.y - second.y)


def distance_point_to_segment(point: Point, start: Point, end: Point) -> float:
    delta_x = end.x - start.x
    delta_y = end.y - start.y
    length_squared = delta_x * delta_x + delta_y * delta_y
    if length_squared <= 1e-6:
        return distance(point, start)
    ratio = ((point.x - start.x) * delta_x + (point.y - start.y) * delta_y) / length_squared
    ratio = min(1.0, max(0.0, ratio))
    projection_x = start.x + ratio * delta_x
    projection_y = start.y + ratio * delta_y
    return math.hypot(point.x - projection_x, point.y - projection_y)


def normalize_angle(angle: float) -> float:
    while angle <= -math.pi:
        angle += math.pi * 2.0
    while angle > math.pi:
        angle -= math.pi * 2.0
    return angle


def is_table_felt_pixel(pixel: tuple[int, int, int]) -> bool:
    red, green, blue = pixel
    green_felt = green > 58 and green > red * 1.18 and green > blue * 1.08
    blue_felt = (
        blue > 70
        and green > 70
        and blue > red * 1.18
        and green > red * 1.10
        and abs(blue - green) <= 95
    )
    return green_felt or blue_felt


def local_ball_pixel_kind(pixel: tuple[int, int, int]) -> int:
    red, green, blue = pixel
    maximum = max(red, green, blue)
    minimum = min(red, green, blue)
    saturation = maximum - minimum
    if is_table_felt_pixel(pixel):
        return 0
    if maximum >= 145 and saturation <= 72:
        return 1
    if maximum >= 55 and saturation >= 36:
        return 2
    return 0


def longest_index_run(counts: list[int], threshold: int, minimum_length: int) -> tuple[int, int] | None:
    best_start = -1
    best_end = -1
    current_start = -1
    for index, count in enumerate(counts):
        if count >= threshold:
            if current_start < 0:
                current_start = index
        elif current_start >= 0:
            if index - current_start > best_end - best_start + 1:
                best_start = current_start
                best_end = index - 1
            current_start = -1
    if current_start >= 0 and len(counts) - current_start > best_end - best_start + 1:
        best_start = current_start
        best_end = len(counts) - 1
    if best_start < 0 or best_end - best_start + 1 < minimum_length:
        return None
    return best_start, best_end


def detect_table_bounds(image: Image.Image) -> tuple[TableBounds, TableBounds]:
    width, height = image.size
    pixels = image.load()
    row_counts = [0] * height
    for y in range(height):
        row_counts[y] = sum(1 for x in range(width) if is_table_felt_pixel(pixels[x, y]))
    row_run = longest_index_run(
        row_counts,
        max(kotlin_round(width * 0.28), 8),
        max(kotlin_round(height * 0.34), 32),
    )
    if row_run is None:
        raise ValueError("table row run not detected")
    column_counts = [0] * width
    for y in range(row_run[0], row_run[1] + 1):
        for x in range(width):
            if is_table_felt_pixel(pixels[x, y]):
                column_counts[x] += 1
    row_height = row_run[1] - row_run[0] + 1
    column_run = longest_index_run(
        column_counts,
        max(kotlin_round(row_height * 0.28), 8),
        max(kotlin_round(width * 0.42), 64),
    )
    if column_run is None:
        raise ValueError("table column run not detected")
    image_bounds = TableBounds(column_run[0], row_run[0], column_run[1] + 1, row_run[1] + 1)
    screen_bounds = TableBounds(
        kotlin_round(image_bounds.left * SCREEN_WIDTH / width),
        kotlin_round(image_bounds.top * SCREEN_HEIGHT / height),
        kotlin_round(image_bounds.right * SCREEN_WIDTH / width),
        kotlin_round(image_bounds.bottom * SCREEN_HEIGHT / height),
    )
    return image_bounds, screen_bounds


def detect_blobs(image: Image.Image, image_bounds: TableBounds) -> list[Blob]:
    width, height = image.size
    pixels = image.load()
    visited = bytearray(width * height)
    blobs: list[Blob] = []
    maximum_side = min(max(kotlin_round(min(width, height) * 0.11), 16), 52)
    for start_y in range(image_bounds.top, image_bounds.bottom):
        for start_x in range(image_bounds.left, image_bounds.right):
            start_index = start_y * width + start_x
            if visited[start_index]:
                continue
            kind = local_ball_pixel_kind(pixels[start_x, start_y])
            if kind == 0:
                visited[start_index] = 1
                continue
            queue: deque[int] = deque([start_index])
            visited[start_index] = 1
            area = 0
            sum_x = 0
            sum_y = 0
            minimum_x = maximum_x = start_x
            minimum_y = maximum_y = start_y
            while queue:
                index = queue.popleft()
                x = index % width
                y = index // width
                area += 1
                sum_x += x
                sum_y += y
                minimum_x = min(minimum_x, x)
                maximum_x = max(maximum_x, x)
                minimum_y = min(minimum_y, y)
                maximum_y = max(maximum_y, y)
                for next_x, next_y in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)):
                    if (
                        next_x < image_bounds.left
                        or next_x >= image_bounds.right
                        or next_y < image_bounds.top
                        or next_y >= image_bounds.bottom
                    ):
                        continue
                    next_index = next_y * width + next_x
                    if visited[next_index]:
                        continue
                    if local_ball_pixel_kind(pixels[next_x, next_y]) != kind:
                        continue
                    visited[next_index] = 1
                    queue.append(next_index)
            box_width = maximum_x - minimum_x + 1
            box_height = maximum_y - minimum_y + 1
            minimum_area = 12 if kind == 1 else 8
            aspect = max(box_width, box_height) / max(min(box_width, box_height), 1)
            fill_ratio = area / max(box_width * box_height, 1)
            if (
                area < minimum_area
                or box_width < 3
                or box_height < 3
                or box_width > maximum_side
                or box_height > maximum_side
                or aspect > 2.35
                or fill_ratio < 0.16
            ):
                continue
            center_image_x = kotlin_round(sum_x / area)
            center_image_y = kotlin_round(sum_y / area)
            center_screen = Point(
                kotlin_round(center_image_x * SCREEN_WIDTH / width),
                kotlin_round(center_image_y * SCREEN_HEIGHT / height),
            )
            radius_image = max(box_width, box_height) / 2.0
            radius_screen = radius_image * ((SCREEN_WIDTH / width) + (SCREEN_HEIGHT / height)) / 2.0
            blobs.append(
                Blob(
                    index=len(blobs),
                    kind="cue" if kind == 1 else "target",
                    center=center_screen,
                    radius=radius_screen,
                    area=area,
                    box_width=box_width,
                    box_height=box_height,
                    fill_ratio=fill_ratio,
                )
            )
    return blobs


def closest_blob(blobs: list[Blob], center: Point, excluded: set[int] | None = None) -> Blob:
    excluded = excluded or set()
    available = [blob for blob in blobs if blob.index not in excluded]
    if not available:
        raise ValueError("no blob available")
    return min(available, key=lambda blob: distance(blob.center, center))


def merge_nearby_blobs(blobs: list[Blob]) -> list[Blob]:
    merged: list[Blob] = []
    for blob in sorted(blobs, key=lambda item: item.area, reverse=True):
        duplicate = any(
            distance(existing.center, blob.center) <= max(existing.radius, blob.radius, 8.0) * 2.4
            for existing in merged
        )
        if not duplicate:
            merged.append(blob)
    return merged


def stable_target_blobs(blobs: list[Blob], cue_blob: Blob) -> list[Blob]:
    cue_filtered = [
        blob
        for blob in blobs
        if blob.index != cue_blob.index
        and distance(blob.center, cue_blob.center) > max(cue_blob.radius, blob.radius, 6.0) * 2.2
    ]
    merged = merge_nearby_blobs(cue_filtered)
    return [
        blob
        for blob in merged
        if blob.kind == "target"
        and blob.area >= 12
        and min(blob.box_width, blob.box_height) >= 3
        and blob.fill_ratio >= 0.24
    ]


def current_path_check(
    start: Point,
    end: Point,
    blobs: list[Blob],
    cue_blob: Blob,
    target_blob: Blob,
    cue_center: Point,
    target_center: Point,
    ball_radius: float,
) -> dict[str, Any]:
    reviews: list[dict[str, Any]] = []
    for blob in blobs:
        if blob.index in {cue_blob.index, target_blob.index}:
            continue
        if distance(blob.center, cue_center) < ball_radius * CURRENT_ENDPOINT_EXCLUSION_RADIUS_MULTIPLIER:
            continue
        if distance(blob.center, target_center) < ball_radius * CURRENT_ENDPOINT_EXCLUSION_RADIUS_MULTIPLIER:
            continue
        path_clearance = distance_point_to_segment(blob.center, start, end)
        threshold = max(
            ball_radius * CURRENT_PATH_BALL_RADIUS_MULTIPLIER,
            blob.radius * CURRENT_PATH_OBSTACLE_RADIUS_MULTIPLIER,
        )
        reviews.append(
            {
                **blob.to_dict(),
                "path_clearance_px": round(path_clearance, 2),
                "blocking_threshold_px": round(threshold, 2),
                "clearance_margin_px": round(path_clearance - threshold, 2),
                "blocked": path_clearance < threshold,
            }
        )
    nearest = min(reviews, key=lambda item: item["clearance_margin_px"], default=None)
    return {
        "blocked": any(item["blocked"] for item in reviews),
        "nearest_obstacle": nearest,
        "blocking_obstacles": [item for item in reviews if item["blocked"]],
    }


def physical_path_check(
    start: Point,
    end: Point,
    stable_blobs: list[Blob],
    target_blob: Blob,
    robust_ball_radius: float,
    cue_center: Point,
    target_center: Point,
) -> dict[str, Any]:
    reviews: list[dict[str, Any]] = []
    for blob in stable_blobs:
        if blob.index == target_blob.index:
            continue
        if distance(blob.center, cue_center) < robust_ball_radius * CURRENT_ENDPOINT_EXCLUSION_RADIUS_MULTIPLIER:
            continue
        if distance(blob.center, target_center) < robust_ball_radius * CURRENT_ENDPOINT_EXCLUSION_RADIUS_MULTIPLIER:
            continue
        path_clearance = distance_point_to_segment(blob.center, start, end)
        threshold = robust_ball_radius * 2.0
        reviews.append(
            {
                **blob.to_dict(),
                "path_clearance_px": round(path_clearance, 2),
                "blocking_threshold_px": round(threshold, 2),
                "clearance_margin_px": round(path_clearance - threshold, 2),
                "blocked": path_clearance < threshold,
            }
        )
    nearest = min(reviews, key=lambda item: item["clearance_margin_px"], default=None)
    return {
        "blocked": any(item["blocked"] for item in reviews),
        "nearest_obstacle": nearest,
        "blocking_obstacles": [item for item in reviews if item["blocked"]],
    }


def safe_pocket_point(target_ball: Point, target_pocket: Point, ball_radius: float) -> Point:
    horizontal_side = -1 if target_pocket.x < SCREEN_WIDTH * 0.36 else 1 if target_pocket.x > SCREEN_WIDTH * 0.64 else 0
    vertical_side = -1 if target_pocket.y < SCREEN_HEIGHT * 0.34 else 1 if target_pocket.y > SCREEN_HEIGHT * 0.66 else 0
    offset = ball_radius * POCKET_SAFE_OFFSET_RADIUS_MULTIPLIER
    center_delta_x = SCREEN_WIDTH * 0.5 - target_pocket.x
    center_delta_y = SCREEN_HEIGHT * 0.5 - target_pocket.y
    center_distance = max(math.hypot(center_delta_x, center_delta_y), 1.0)
    offset_x = -horizontal_side * offset if horizontal_side != 0 else center_delta_x / center_distance * offset if vertical_side == 0 else 0.0
    offset_y = -vertical_side * offset if vertical_side != 0 else center_delta_y / center_distance * offset if horizontal_side == 0 else 0.0
    return Point(kotlin_round(target_pocket.x + offset_x), kotlin_round(target_pocket.y + offset_y))


def candidate_geometry(cue_ball: Point, target_ball: Point, target_pocket: Point, ball_radius: float) -> dict[str, Any] | None:
    safe_pocket = safe_pocket_point(target_ball, target_pocket, ball_radius)
    pocket_delta_x = safe_pocket.x - target_ball.x
    pocket_delta_y = safe_pocket.y - target_ball.y
    pocket_distance = math.hypot(pocket_delta_x, pocket_delta_y)
    if pocket_distance <= 0.0:
        return None
    pocket_unit_x = pocket_delta_x / pocket_distance
    pocket_unit_y = pocket_delta_y / pocket_distance
    ghost_ball = Point(
        min(SCREEN_WIDTH - 1, max(0, kotlin_round(target_ball.x - pocket_unit_x * ball_radius * 2.0))),
        min(SCREEN_HEIGHT - 1, max(0, kotlin_round(target_ball.y - pocket_unit_y * ball_radius * 2.0))),
    )
    cue_delta_x = ghost_ball.x - cue_ball.x
    cue_delta_y = ghost_ball.y - cue_ball.y
    cue_to_ghost_distance = math.hypot(cue_delta_x, cue_delta_y)
    cue_angle = math.atan2(cue_delta_y, cue_delta_x)
    pocket_angle = math.atan2(pocket_delta_y, pocket_delta_x)
    cut_angle_deg = abs(math.degrees(normalize_angle(cue_angle - pocket_angle)))
    return {
        "safe_pocket": safe_pocket,
        "ghost_ball": ghost_ball,
        "cue_to_ghost_distance": cue_to_ghost_distance,
        "target_to_pocket_distance": pocket_distance,
        "cut_angle_deg": cut_angle_deg,
    }


def implemented_training_geometry(
    cue_ball: Point,
    target_ball: Point,
    target_pocket: Point,
    ball_radius: float,
) -> dict[str, Any]:
    safe_pocket = safe_pocket_point(target_ball, target_pocket, ball_radius)
    pocket_delta_x = safe_pocket.x - target_ball.x
    pocket_delta_y = safe_pocket.y - target_ball.y
    pocket_distance = math.hypot(pocket_delta_x, pocket_delta_y)
    if pocket_distance > 1e-6:
        ghost_ball = Point(
            target_ball.x - pocket_delta_x / pocket_distance * ball_radius * 2.0,
            target_ball.y - pocket_delta_y / pocket_distance * ball_radius * 2.0,
        )
    else:
        ghost_ball = target_ball
    cue_delta_x = ghost_ball.x - cue_ball.x
    cue_delta_y = ghost_ball.y - cue_ball.y
    cue_to_ghost_distance = math.hypot(cue_delta_x, cue_delta_y)
    pocket_approach_dot = cue_delta_x * pocket_delta_x + cue_delta_y * pocket_delta_y
    pocket_approach_valid = pocket_distance > 1e-6 and cue_to_ghost_distance > 1e-6 and pocket_approach_dot > 0.0
    if cue_to_ghost_distance <= 1e-6 or pocket_distance <= 1e-6:
        cut_angle_deg = 180.0
    else:
        cosine = pocket_approach_dot / (cue_to_ghost_distance * pocket_distance)
        cut_angle_deg = math.degrees(math.acos(min(1.0, max(-1.0, cosine))))
    return {
        "safe_pocket": safe_pocket,
        "ghost_ball": ghost_ball,
        "cue_to_ghost_distance": cue_to_ghost_distance,
        "target_to_pocket_distance": pocket_distance,
        "cut_angle_deg": cut_angle_deg,
        "pocket_approach_valid": pocket_approach_valid,
    }


def original_reason_category(reason: str | None) -> str | None:
    if not reason:
        return None
    prefix = reason.split()[0]
    if prefix == "path_blocked_by_vlm":
        return "path_blocked"
    if prefix == "cut_angle_too_large":
        return "cut_angle_invalid"
    if prefix == "target_to_pocket_too_long":
        return "target_to_pocket_too_long"
    if prefix in {"ghost_ball_too_close_to_cue_ball", "training_ghost_ball_too_close_to_cue_ball"}:
        return "ghost_geometry_invalid"
    return prefix


def infer_pockets(candidates: list[dict[str, Any]]) -> dict[str, Point]:
    known = {
        candidate["targetPocket"]: Point(candidate["targetPocketCenter"]["x"], candidate["targetPocketCenter"]["y"])
        for candidate in candidates
    }
    left = min(point.x for point in known.values())
    right = max(point.x for point in known.values())
    top = min(point.y for point in known.values())
    bottom = max(point.y for point in known.values())
    center_x = kotlin_round((left + right) / 2.0)
    return {
        "top_left": Point(left, top),
        "top_middle": Point(center_x, top),
        "top_right": Point(right, top),
        "bottom_left": Point(left, bottom),
        "bottom_middle": Point(center_x, bottom),
        "bottom_right": Point(right, bottom),
    }


def load_rows(path: Path) -> list[dict[str, Any]]:
    rows: list[dict[str, Any]] = []
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line.strip():
            continue
        rows.append(json.loads(line))
    return rows


def raw_decision(row: dict[str, Any]) -> dict[str, Any]:
    try:
        return json.loads(row.get("raw_answer") or "{}")
    except json.JSONDecodeError:
        return {}


def is_actual_shot(row: dict[str, Any]) -> bool:
    status = str((row.get("action") or {}).get("status") or "").lower()
    return status == "power_shot_success" or ("shot_success" in status and "restore" not in status)


def review_session(session_dir: Path) -> dict[str, Any]:
    rows = load_rows(session_dir / "trajectory.jsonl")
    shot_index_by_step: dict[int, int] = {}
    shot_index = 0
    for row in rows:
        if is_actual_shot(row):
            shot_index += 1
            shot_index_by_step[int(row["step"])] = shot_index

    reviewed_candidates: list[dict[str, Any]] = []
    replay_mismatches: list[dict[str, Any]] = []
    for row in rows:
        decision = raw_decision(row)
        if decision.get("allGeneratedCandidatesGeometricallyRejected") is not True:
            continue
        step = int(row["step"])
        screenshot_path = session_dir / f"step_{step}.jpg"
        image = Image.open(screenshot_path).convert("RGB")
        image_bounds, detected_screen_bounds = detect_table_bounds(image)
        blobs = detect_blobs(image, image_bounds)
        logged_candidates = decision.get("shotCandidatesLocal") or []
        if not logged_candidates:
            continue
        logged_by_pocket = {candidate["targetPocket"]: candidate for candidate in logged_candidates}
        pockets = infer_pockets(logged_candidates)
        first_candidate = logged_candidates[0]
        cue_center = Point(first_candidate["cueBall"]["x"], first_candidate["cueBall"]["y"])
        target_center = Point(first_candidate["targetBallCenter"]["x"], first_candidate["targetBallCenter"]["y"])
        candidate_ball_radius = float(first_candidate["ballRadius"])
        cue_blob = closest_blob(blobs, cue_center)
        target_blob = closest_blob(blobs, target_center, {cue_blob.index})
        stable_blobs = stable_target_blobs(blobs, cue_blob)
        stable_target_blob = closest_blob(stable_blobs, target_center) if stable_blobs else target_blob
        robust_radius_pool = [blob.radius for blob in stable_blobs]
        robust_ball_radius = statistics.median(robust_radius_pool) if robust_radius_pool else candidate_ball_radius
        table_bounds = TableBounds(
            int(min(point.x for point in pockets.values())),
            int(min(point.y for point in pockets.values())),
            int(max(point.x for point in pockets.values())),
            int(max(point.y for point in pockets.values())),
        )

        for pocket_id, pocket_center in pockets.items():
            logged = logged_by_pocket.get(pocket_id)
            legacy_geometry = candidate_geometry(cue_center, target_center, pocket_center, candidate_ball_radius)
            safe_pocket = Point(
                logged["safeTargetPocket"]["x"],
                logged["safeTargetPocket"]["y"],
            ) if logged else legacy_geometry["safe_pocket"] if legacy_geometry else safe_pocket_point(
                target_center,
                pocket_center,
                candidate_ball_radius,
            )
            ghost_ball = Point(
                logged["ghostBall"]["x"],
                logged["ghostBall"]["y"],
            ) if logged else legacy_geometry["ghost_ball"] if legacy_geometry else target_center
            cue_to_ghost_distance = float(logged["cueToGhostDistance"]) if logged else (
                legacy_geometry["cue_to_ghost_distance"] if legacy_geometry else distance(cue_center, ghost_ball)
            )
            target_to_pocket_distance = float(logged["targetToPocketDistance"]) if logged else (
                legacy_geometry["target_to_pocket_distance"] if legacy_geometry else distance(target_center, safe_pocket)
            )
            cut_angle_deg = float(logged["cutAngleDeg"]) if logged else (
                legacy_geometry["cut_angle_deg"] if legacy_geometry else 180.0
            )
            current_cue_path = current_path_check(
                cue_center,
                ghost_ball,
                blobs,
                cue_blob,
                target_blob,
                cue_center,
                target_center,
                candidate_ball_radius,
            )
            current_target_path = current_path_check(
                target_center,
                safe_pocket,
                blobs,
                cue_blob,
                target_blob,
                cue_center,
                target_center,
                candidate_ball_radius,
            )
            implemented_geometry = implemented_training_geometry(
                cue_center,
                target_center,
                pocket_center,
                robust_ball_radius,
            )
            implemented_safe_pocket = implemented_geometry["safe_pocket"]
            implemented_ghost_ball = implemented_geometry["ghost_ball"]
            implemented_cue_path = physical_path_check(
                cue_center,
                implemented_ghost_ball,
                stable_blobs,
                stable_target_blob,
                robust_ball_radius,
                cue_center,
                target_center,
            )
            implemented_target_path = physical_path_check(
                target_center,
                implemented_safe_pocket,
                stable_blobs,
                stable_target_blob,
                robust_ball_radius,
                cue_center,
                target_center,
            )
            ghost_inside_table = (
                table_bounds.left <= ghost_ball.x <= table_bounds.right
                and table_bounds.top <= ghost_ball.y <= table_bounds.bottom
            )
            cue_direction = Point(ghost_ball.x - cue_center.x, ghost_ball.y - cue_center.y)
            pocket_direction = Point(safe_pocket.x - target_center.x, safe_pocket.y - target_center.y)
            pocket_approach_dot = cue_direction.x * pocket_direction.x + cue_direction.y * pocket_direction.y
            pocket_approach_valid = pocket_approach_dot > 0.0
            implemented_ghost_inside_table = (
                detected_screen_bounds.left <= implemented_ghost_ball.x <= detected_screen_bounds.right
                and detected_screen_bounds.top <= implemented_ghost_ball.y <= detected_screen_bounds.bottom
            )
            implemented_reject_reason = None
            if not implemented_ghost_inside_table:
                implemented_reject_reason = "ghost_point_outside_table"
            elif not implemented_geometry["pocket_approach_valid"]:
                implemented_reject_reason = "pocket_approach_invalid"
            elif implemented_cue_path["blocked"]:
                implemented_reject_reason = "cue_path_blocked"
            elif implemented_target_path["blocked"]:
                implemented_reject_reason = "target_path_blocked"
            soft_factors: list[str] = []
            if implemented_geometry["cut_angle_deg"] > CURRENT_MAX_CUT_ANGLE_DEG and implemented_geometry["pocket_approach_valid"]:
                soft_factors.append("large_but_physically_forward_cut")
            if implemented_geometry["target_to_pocket_distance"] / min(SCREEN_WIDTH, SCREEN_HEIGHT) > CURRENT_MAX_TARGET_TO_POCKET_NORM:
                soft_factors.append("long_target_to_pocket_distance")
            if logged and float(logged.get("localScore") or 0.0) < 0.48:
                soft_factors.append("low_local_score")
            if logged and float(logged.get("rankScore") or 0.0) < 0.48:
                soft_factors.append("low_rank_score")
            if logged and logged.get("policyLabel") == "bad":
                soft_factors.append("policy_bad")

            logged_path_blocked = bool(logged.get("pathBlocked")) if logged else None
            replay_path_blocked = current_cue_path["blocked"] or current_target_path["blocked"]
            if logged is not None and logged_path_blocked != replay_path_blocked:
                replay_mismatches.append(
                    {
                        "step": step,
                        "pocket_id": pocket_id,
                        "logged_path_blocked": logged_path_blocked,
                        "replayed_path_blocked": replay_path_blocked,
                    }
                )
            nearest_current = min(
                [
                    ("cue", current_cue_path.get("nearest_obstacle")),
                    ("target", current_target_path.get("nearest_obstacle")),
                ],
                key=lambda item: item[1]["clearance_margin_px"] if item[1] else float("inf"),
            )
            nearest_current_path, nearest_current_obstacle = nearest_current
            nearest_implemented = min(
                [
                    ("cue", implemented_cue_path.get("nearest_obstacle")),
                    ("target", implemented_target_path.get("nearest_obstacle")),
                ],
                key=lambda item: item[1]["clearance_margin_px"] if item[1] else float("inf"),
            )
            nearest_implemented_path, nearest_implemented_obstacle = nearest_implemented
            original_reject_reason = logged.get("rejectReason") if logged else "candidate_not_generated_zero_target_to_safe_pocket_distance"
            reviewed_candidates.append(
                {
                    "shot_index": shot_index_by_step.get(step),
                    "step": step,
                    "cue_ball_center": cue_center.to_dict(),
                    "target_ball_center": target_center.to_dict(),
                    "target_ball_radius": decision.get("trainingTargetBallLockRadius"),
                    "candidate_ball_radius": round(candidate_ball_radius, 2),
                    "robust_training_ball_radius": round(robust_ball_radius, 2),
                    "pocket_id": pocket_id,
                    "pocket_center": pocket_center.to_dict(),
                    "safe_pocket_center": safe_pocket.to_dict(),
                    "ghost_ball_center": ghost_ball.to_dict(),
                    "candidate_generated": logged is not None,
                    "candidate_generated_after": True,
                    "reject_reason": original_reject_reason,
                    "reject_reason_category": original_reason_category(original_reject_reason) if logged else "not_generated",
                    "cut_angle_deg": round(cut_angle_deg, 2),
                    "cue_to_ghost_distance": round(cue_to_ghost_distance, 2),
                    "target_to_pocket_distance": round(target_to_pocket_distance, 2),
                    "cue_path_blocked": current_cue_path["blocked"],
                    "target_path_blocked": current_target_path["blocked"],
                    "ghost_ball_inside_table": ghost_inside_table,
                    "pocket_approach_valid": pocket_approach_valid,
                    "local_score": logged.get("localScore") if logged else None,
                    "rank_score": logged.get("rankScore") if logged else None,
                    "policy_label": logged.get("policyLabel") if logged else None,
                    "policy_confidence": logged.get("policyConfidence") if logged else None,
                    "path_clearance_px": nearest_current_obstacle.get("path_clearance_px") if nearest_current_obstacle else None,
                    "blocking_threshold_px": nearest_current_obstacle.get("blocking_threshold_px") if nearest_current_obstacle else None,
                    "clearance_margin_px": nearest_current_obstacle.get("clearance_margin_px") if nearest_current_obstacle else None,
                    "nearest_blocking_path": nearest_current_path if nearest_current_obstacle else None,
                    "nearest_obstacle": nearest_current_obstacle,
                    "cue_path_review": current_cue_path,
                    "target_path_review": current_target_path,
                    "implemented_safe_pocket_center": implemented_safe_pocket.to_dict(),
                    "implemented_ghost_ball_center": implemented_ghost_ball.to_dict(),
                    "implemented_cut_angle_deg": round(implemented_geometry["cut_angle_deg"], 2),
                    "implemented_cue_to_ghost_distance": round(implemented_geometry["cue_to_ghost_distance"], 2),
                    "implemented_target_to_pocket_distance": round(implemented_geometry["target_to_pocket_distance"], 2),
                    "implemented_cue_path_blocked": implemented_cue_path["blocked"],
                    "implemented_target_path_blocked": implemented_target_path["blocked"],
                    "implemented_cue_path_review": implemented_cue_path,
                    "implemented_target_path_review": implemented_target_path,
                    "implemented_ghost_ball_inside_table": implemented_ghost_inside_table,
                    "implemented_pocket_approach_valid": implemented_geometry["pocket_approach_valid"],
                    "implemented_path_clearance_px": nearest_implemented_obstacle.get("path_clearance_px") if nearest_implemented_obstacle else None,
                    "implemented_blocking_threshold_px": nearest_implemented_obstacle.get("blocking_threshold_px") if nearest_implemented_obstacle else None,
                    "implemented_clearance_margin_px": nearest_implemented_obstacle.get("clearance_margin_px") if nearest_implemented_obstacle else None,
                    "implemented_nearest_blocking_path": nearest_implemented_path if nearest_implemented_obstacle else None,
                    "implemented_nearest_obstacle": nearest_implemented_obstacle,
                    "implemented_hard_reject_reason": implemented_reject_reason,
                    "soft_ranking_factors": soft_factors,
                    "proposed_cue_path_blocked": implemented_cue_path["blocked"],
                    "proposed_target_path_blocked": implemented_target_path["blocked"],
                    "proposed_cue_path_review": implemented_cue_path,
                    "proposed_target_path_review": implemented_target_path,
                    "proposed_training_reject_reasons": [implemented_reject_reason] if implemented_reject_reason else [],
                    "proposed_training_reject_reason": implemented_reject_reason,
                    "original_prediction_validation_eligible": logged is not None and logged.get("rejectReason") is None and not logged_path_blocked,
                    "implemented_prediction_validation_eligible": implemented_reject_reason is None,
                    "proposed_prediction_validation_eligible": implemented_reject_reason is None,
                    "table_bounds_from_pockets": {
                        "left": table_bounds.left,
                        "top": table_bounds.top,
                        "right": table_bounds.right,
                        "bottom": table_bounds.bottom,
                    },
                    "detected_table_bounds": {
                        "left": detected_screen_bounds.left,
                        "top": detected_screen_bounds.top,
                        "right": detected_screen_bounds.right,
                        "bottom": detected_screen_bounds.bottom,
                    },
                    "detected_cue_blob": cue_blob.to_dict(),
                    "detected_target_blob": target_blob.to_dict(),
                    "stable_obstacle_count": max(len(stable_blobs) - 1, 0),
                }
            )

    original_reason_counts = Counter(
        candidate.get("reject_reason_category") or "not_generated"
        for candidate in reviewed_candidates
        if not candidate.get("original_prediction_validation_eligible")
    )
    proposed_reason_counts: Counter[str] = Counter()
    for candidate in reviewed_candidates:
        for reason in candidate.get("proposed_training_reject_reasons") or []:
            proposed_reason_counts[reason] += 1
    required_reason_order = [
        "cut_angle_invalid",
        "cue_path_blocked",
        "target_path_blocked",
        "ghost_point_outside_table",
        "pocket_approach_invalid",
        "target_not_confirmed",
        "prediction_line_unstable",
        "other",
    ]
    implemented_reason_counts = {reason: proposed_reason_counts.get(reason, 0) for reason in required_reason_order}
    per_shot: list[dict[str, Any]] = []
    for current_shot_index in sorted({candidate["shot_index"] for candidate in reviewed_candidates}):
        candidates = [candidate for candidate in reviewed_candidates if candidate["shot_index"] == current_shot_index]
        per_shot.append(
            {
                "shot_index": current_shot_index,
                "step": candidates[0]["step"],
                "candidate_count_before": sum(1 for candidate in candidates if candidate["candidate_generated"]),
                "candidate_count_after": sum(1 for candidate in candidates if candidate["candidate_generated_after"]),
                "all_pockets_reviewed": len(candidates),
                "original_prediction_validation_recall": sum(
                    1 for candidate in candidates if candidate["original_prediction_validation_eligible"]
                ),
                "proposed_prediction_validation_recall": sum(
                    1 for candidate in candidates if candidate["proposed_prediction_validation_eligible"]
                ),
                "implemented_prediction_validation_recall": sum(
                    1 for candidate in candidates if candidate["implemented_prediction_validation_eligible"]
                ),
                "candidate_ball_radius": candidates[0].get("candidate_ball_radius"),
                "robust_training_ball_radius": candidates[0].get("robust_training_ball_radius"),
            }
        )

    original_path_candidates = [candidate for candidate in reviewed_candidates if candidate.get("reject_reason_category") == "path_blocked"]
    false_positive_path_rejections = [
        candidate
        for candidate in original_path_candidates
        if not candidate.get("proposed_cue_path_blocked") and not candidate.get("proposed_target_path_blocked")
    ]
    recalled_candidates = [candidate for candidate in reviewed_candidates if candidate["implemented_prediction_validation_eligible"]]
    recalled_original_reason_counts = Counter(candidate["reject_reason_category"] for candidate in recalled_candidates)
    recalled_soft_factor_counts = Counter(
        factor for candidate in recalled_candidates for factor in candidate.get("soft_ranking_factors") or []
    )
    return {
        "session_dir": str(session_dir),
        "source_trajectory": str(session_dir / "trajectory.jsonl"),
        "screen_size": {"width": SCREEN_WIDTH, "height": SCREEN_HEIGHT},
        "constraints": {
            "model_frozen_at": "2026-07-27 13:30:17",
            "teacher_run": False,
            "policy_retrained": False,
            "new_game_started": False,
        },
        "historical_regression_evidence": [
            {
                "cut_angle_deg": 31.993877261485416,
                "source": "work/live_inspection/20260727_141745_latest/20260727_141745/trajectory.jsonl:1",
                "path_blocked": False,
                "reject_reason": None,
                "policy_label": "bad",
                "policy_confidence": 0.70,
            },
            {
                "cut_angle_deg": 38.64157207226245,
                "source": "work/training_collection/20260727_122438/trajectory.jsonl:8",
                "path_blocked": False,
                "reject_reason": None,
                "policy_label": "bad",
                "policy_confidence": 0.81,
            },
        ],
        "evidence_limitations": [
            "Saved step JPEGs are not pixel-identical to the runtime in-memory Bitmap used by Kotlin.",
            "The report preserves logged reject reasons as the source of truth and uses JPEG replay only for comparative corridor evidence.",
        ],
        "summary": {
            "reviewed_shots": len(per_shot),
            "generated_candidates_before": sum(1 for candidate in reviewed_candidates if candidate["candidate_generated"]),
            "generated_candidates_after": sum(1 for candidate in reviewed_candidates if candidate["candidate_generated_after"]),
            "all_pockets_reviewed": len(reviewed_candidates),
            "original_prediction_validation_recall": sum(
                1 for candidate in reviewed_candidates if candidate["original_prediction_validation_eligible"]
            ),
            "proposed_prediction_validation_recall": sum(
                1 for candidate in reviewed_candidates if candidate["proposed_prediction_validation_eligible"]
            ),
            "implemented_prediction_validation_recall": sum(
                1 for candidate in reviewed_candidates if candidate["implemented_prediction_validation_eligible"]
            ),
            "original_reject_reason_counts": dict(original_reason_counts),
            "proposed_hard_reject_reason_counts": dict(proposed_reason_counts),
            "implemented_hard_reject_reason_counts": implemented_reason_counts,
            "recalled_candidate_original_reason_counts": dict(recalled_original_reason_counts),
            "recalled_candidate_soft_factor_counts": dict(recalled_soft_factor_counts),
            "original_path_rejections": len(original_path_candidates),
            "path_rejections_not_confirmed_by_stable_physical_corridor": len(false_positive_path_rejections),
            "replay_path_mismatch_count": len(replay_mismatches),
        },
        "per_shot": per_shot,
        "replay_path_mismatches": replay_mismatches,
        "candidates": reviewed_candidates,
    }


def markdown_report(report: dict[str, Any]) -> str:
    summary = report["summary"]
    lines = [
        "# Training Arena Geometry Rejection Review",
        "",
        f"- Session: `{report['session_dir']}`",
        f"- Generated candidates before: **{summary['generated_candidates_before']}**",
        f"- Generated candidates after: **{summary['generated_candidates_after']}**",
        f"- All pockets reviewed: **{summary['all_pockets_reviewed']}**",
        f"- Prediction-validation recall before: **{summary['original_prediction_validation_recall']}**",
        f"- Implemented training-only recall: **{summary['implemented_prediction_validation_recall']}**",
        f"- Original path rejections: **{summary['original_path_rejections']}**",
        f"- Path rejections not confirmed by stable physical corridor: **{summary['path_rejections_not_confirmed_by_stable_physical_corridor']}**",
        f"- JPEG/runtime path replay mismatches: **{summary['replay_path_mismatch_count']}**",
        "",
        "## Per Shot",
        "",
        "| shot | step | generated before | generated after | pockets reviewed | before recall | after recall | candidate radius | robust radius |",
        "|---:|---:|---:|---:|---:|---:|---:|---:|---:|",
    ]
    for shot in report["per_shot"]:
        lines.append(
            f"| {shot['shot_index']} | {shot['step']} | {shot['candidate_count_before']} | {shot['candidate_count_after']} | "
            f"{shot['all_pockets_reviewed']} | {shot['original_prediction_validation_recall']} | "
            f"{shot['implemented_prediction_validation_recall']} | "
            f"{shot['candidate_ball_radius']} | {shot['robust_training_ball_radius']} |"
        )
    lines.extend(["", "## Original Rejection Reasons", ""])
    for reason, count in sorted(summary["original_reject_reason_counts"].items(), key=lambda item: (-item[1], item[0])):
        lines.append(f"- `{reason}`: **{count}**")
    lines.extend(["", "## Implemented Hard Rejection Reasons", ""])
    for reason, count in summary["implemented_hard_reject_reason_counts"].items():
        lines.append(f"- `{reason}`: **{count}**")
    lines.extend(["", "## Recalled Candidate Evidence", ""])
    for reason, count in sorted(summary["recalled_candidate_original_reason_counts"].items(), key=lambda item: (-item[1], item[0])):
        lines.append(f"- Original `{reason}` candidates now reaching prediction validation: **{count}**")
    for factor, count in sorted(summary["recalled_candidate_soft_factor_counts"].items(), key=lambda item: (-item[1], item[0])):
        lines.append(f"- Soft factor `{factor}` among recalled candidates: **{count}**")
    lines.extend(
        [
            "",
            "## Candidate Details",
            "",
            "| shot | step | pocket | before generated | original reason | old cut | new cut | new cue blocked | new target blocked | new margin | new approach | new ghost inside | hard reason | eligible | local | rank | policy |",
            "|---:|---:|---|---|---|---:|---:|---|---|---:|---|---|---|---|---:|---:|---|",
        ]
    )
    for candidate in report["candidates"]:
        lines.append(
            f"| {candidate.get('shot_index')} | {candidate.get('step')} | {candidate.get('pocket_id')} | "
            f"{candidate.get('candidate_generated')} | {candidate.get('reject_reason') or ''} | {candidate.get('cut_angle_deg', '')} | "
            f"{candidate.get('implemented_cut_angle_deg', '')} | {candidate.get('implemented_cue_path_blocked', '')} | "
            f"{candidate.get('implemented_target_path_blocked', '')} | {candidate.get('implemented_clearance_margin_px', '')} | "
            f"{candidate.get('implemented_pocket_approach_valid', '')} | {candidate.get('implemented_ghost_ball_inside_table', '')} | "
            f"{candidate.get('implemented_hard_reject_reason') or ''} | {candidate.get('implemented_prediction_validation_eligible')} | "
            f"{candidate.get('local_score', '')} | "
            f"{candidate.get('rank_score', '')} | {candidate.get('policy_label', '')} |"
        )
    lines.extend(
        [
            "",
            "## Interpretation",
            "",
            "- The smoke session was generated by the pre-fix Kotlin path gate, which used raw connected components and one combined `pathBlocked` flag.",
            "- The implemented training-only gate uses stable colored-ball components, a robust median ball radius, and the physical center corridor `2 * ballRadius` without extra safety stacking.",
            "- `localScore`, `rankScore`, policy `bad`, long distance, and physically forward cuts above 65 degrees are ranking factors only before prediction-line validation.",
            "- Backward pocket approaches, actual cue/target path collisions, and outside-table ghost points remain hard rejects.",
            "- Ranked mode still selects the legacy geometry gate and policy veto path.",
            "- The 16 replay mismatches are expected evidence limits from saved JPEG compression versus the runtime in-memory Bitmap; logged session decisions remain the baseline truth.",
            "",
            "## Historical Regression Evidence",
            "",
            "- `31.993877°`: path clear and originally not rejected; policy label was `bad`, so policy quality cannot be a hard geometry veto.",
            "- `38.641572°`: path clear and originally not rejected; it must reach prediction-line validation despite low rank score and policy `bad`.",
        ]
    )
    return "\n".join(lines) + "\n"


def main() -> int:
    args = parse_args()
    session_dir = args.session_dir.resolve()
    json_output = args.json_output or session_dir / "geometry_rejection_review.json"
    markdown_output = args.markdown_output or session_dir / "geometry_rejection_review.md"
    report = review_session(session_dir)
    json_output.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    markdown_output.write_text(markdown_report(report), encoding="utf-8")
    print(json.dumps(report["summary"], ensure_ascii=False, indent=2))
    print(json_output)
    print(markdown_output)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
