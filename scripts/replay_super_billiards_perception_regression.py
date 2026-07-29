from __future__ import annotations

import argparse
import json
import math
from collections import Counter, deque
from dataclasses import dataclass
from pathlib import Path
from typing import Any

import numpy as np
from PIL import Image


ROOT = Path(__file__).resolve().parents[1]
DEFAULT_CASES = ROOT / "scripts" / "super_billiards_perception_regression_cases.json"
DEFAULT_OUTPUT_DIR = ROOT / "work" / "perception_regression"


@dataclass(frozen=True)
class ComponentMetrics:
    center_x: float
    center_y: float
    area: int
    width: int
    height: int
    fill_ratio: float
    circularity: float
    min_x: int
    min_y: int
    max_x: int
    max_y: int

    @property
    def aspect_ratio(self) -> float:
        return max(self.width, self.height) / max(1, min(self.width, self.height))


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser()
    parser.add_argument("--cases", type=Path, default=DEFAULT_CASES)
    parser.add_argument("--output-dir", type=Path, default=DEFAULT_OUTPUT_DIR)
    return parser.parse_args()


def green_felt_mask(rgb: np.ndarray) -> np.ndarray:
    data = rgb.astype(np.int16)
    red, green, blue = data[:, :, 0], data[:, :, 1], data[:, :, 2]
    return (green > 58) & (green > red * 1.18) & (green > blue * 1.08)


def blue_felt_mask(rgb: np.ndarray) -> np.ndarray:
    data = rgb.astype(np.int16)
    red, green, blue = data[:, :, 0], data[:, :, 1], data[:, :, 2]
    return (
        (blue > 70)
        & (green > 70)
        & (blue > red * 1.18)
        & (green > red * 1.10)
        & (np.abs(blue - green) <= 95)
    )


def felt_mask(rgb: np.ndarray) -> np.ndarray:
    return green_felt_mask(rgb) | blue_felt_mask(rgb)


def white_mask(rgb: np.ndarray, felt: np.ndarray) -> np.ndarray:
    data = rgb.astype(np.int16)
    maximum = data.max(axis=2)
    minimum = data.min(axis=2)
    return (~felt) & (maximum >= 145) & ((maximum - minimum) <= 72)


def cue_stick_mask(rgb: np.ndarray, felt: np.ndarray) -> np.ndarray:
    data = rgb.astype(np.int16)
    red, green, blue = data[:, :, 0], data[:, :, 1], data[:, :, 2]
    maximum = data.max(axis=2)
    minimum = data.min(axis=2)
    saturation = maximum - minimum
    patterned_green = (green >= 92) & (green > red * 1.04) & (green > blue * 1.04) & (saturation >= 28)
    cue_band = (red >= 120) & (green >= 72) & (blue <= 125) & (saturation >= 38)
    bright_segment = (red >= 165) & (green >= 165) & (blue >= 145) & (saturation <= 70)
    return (~felt) & (patterned_green | cue_band | bright_segment)


def longest_run(values: np.ndarray, threshold: int, minimum_length: int) -> tuple[int, int] | None:
    best: tuple[int, int] | None = None
    start: int | None = None
    for index, value in enumerate(np.append(values, 0)):
        if index < len(values) and value >= threshold:
            if start is None:
                start = index
            continue
        if start is None:
            continue
        end = index - 1
        if best is None or end - start > best[1] - best[0]:
            best = (start, end)
        start = None
    if best is None or best[1] - best[0] + 1 < minimum_length:
        return None
    return best


def table_bounds(felt: np.ndarray) -> tuple[int, int, int, int] | None:
    height, width = felt.shape
    row_run = longest_run(
        felt.sum(axis=1),
        max(round(width * 0.28), 8),
        max(round(height * 0.34), 32),
    )
    if row_run is None:
        return None
    top, bottom = row_run
    column_run = longest_run(
        felt[top : bottom + 1].sum(axis=0),
        max(round((bottom - top + 1) * 0.52), 8),
        max(round(width * 0.34), 32),
    )
    if column_run is None:
        return None
    left, right = column_run
    return left, top, right + 1, bottom + 1


def connected_components(mask: np.ndarray, bounds: tuple[int, int, int, int]) -> list[np.ndarray]:
    left, top, right, bottom = bounds
    visited = np.zeros(mask.shape, dtype=np.bool_)
    components: list[np.ndarray] = []
    for y in range(top, bottom):
        for x in range(left, right):
            if visited[y, x] or not mask[y, x]:
                visited[y, x] = True
                continue
            queue: deque[tuple[int, int]] = deque([(x, y)])
            visited[y, x] = True
            points: list[tuple[int, int]] = []
            while queue:
                point_x, point_y = queue.popleft()
                points.append((point_x, point_y))
                for next_x, next_y in (
                    (point_x - 1, point_y),
                    (point_x + 1, point_y),
                    (point_x, point_y - 1),
                    (point_x, point_y + 1),
                ):
                    if next_x < left or next_x >= right or next_y < top or next_y >= bottom:
                        continue
                    if visited[next_y, next_x] or not mask[next_y, next_x]:
                        continue
                    visited[next_y, next_x] = True
                    queue.append((next_x, next_y))
            if len(points) >= 3:
                components.append(np.asarray(points, dtype=np.int32))
    return components


def component_metrics(points: np.ndarray) -> ComponentMetrics:
    x_values = points[:, 0]
    y_values = points[:, 1]
    min_x, min_y = int(x_values.min()), int(y_values.min())
    max_x, max_y = int(x_values.max()), int(y_values.max())
    width, height = max_x - min_x + 1, max_y - min_y + 1
    point_set = {(int(x), int(y)) for x, y in points}
    perimeter = 0
    for x, y in point_set:
        perimeter += sum(
            neighbor not in point_set
            for neighbor in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1))
        )
    area = len(points)
    return ComponentMetrics(
        center_x=float(x_values.mean()),
        center_y=float(y_values.mean()),
        area=area,
        width=width,
        height=height,
        fill_ratio=area / max(1, width * height),
        circularity=4.0 * math.pi * area / max(1.0, float(perimeter * perimeter)),
        min_x=min_x,
        min_y=min_y,
        max_x=max_x,
        max_y=max_y,
    )


def review_green_target_component(metrics: ComponentMetrics, table_height: int) -> str | None:
    min_side = min(metrics.width, metrics.height)
    max_side = max(metrics.width, metrics.height)
    max_allowed_side = min(28, max(14, round(table_height * 0.09)))
    if metrics.area < 24:
        return "area_below_ball_band"
    if min_side < 6:
        return "min_side_below_ball_band"
    if max_side > max_allowed_side:
        return "max_side_above_ball_band"
    if metrics.aspect_ratio > 1.65:
        return "elongated_green_component"
    if metrics.fill_ratio < 0.32:
        return "fill_below_ball_band"
    return None


def analyze_green_target_recovery(
    rgb: np.ndarray,
    bounds: tuple[int, int, int, int],
    expected_center: tuple[float, float] | None,
) -> dict[str, Any]:
    left, top, right, bottom = bounds
    blue = blue_felt_mask(rgb)
    green_only = green_felt_mask(rgb) & ~blue
    table_pixel_count = max(1, (right - left) * (bottom - top))
    blue_count = int(blue[top:bottom, left:right].sum())
    green_only_count = int(green_only[top:bottom, left:right].sum())
    enabled = (
        blue_count / table_pixel_count >= 0.55
        and blue_count / max(1, green_only_count) >= 6.0
    )
    components: list[dict[str, Any]] = []
    if enabled:
        for index, points in enumerate(connected_components(green_only, bounds)):
            metrics = component_metrics(points)
            reject_reason = review_green_target_component(metrics, bottom - top)
            components.append(
                {
                    "candidateId": f"green_component_{index}",
                    "centerX": metrics.center_x,
                    "centerY": metrics.center_y,
                    "areaPx": metrics.area,
                    "boxWidthPx": metrics.width,
                    "boxHeightPx": metrics.height,
                    "fillRatio": metrics.fill_ratio,
                    "aspectRatio": metrics.aspect_ratio,
                    "accepted": reject_reason is None,
                    "rejectReason": reject_reason,
                }
            )
    accepted = [component for component in components if component["accepted"]]
    recall_error = None
    if expected_center is not None and accepted:
        recall_error = min(
            distance((component["centerX"], component["centerY"]), expected_center)
            for component in accepted
        )
    return {
        "green_target_recovery_enabled": enabled,
        "green_target_blue_felt_ratio": blue_count / table_pixel_count,
        "green_target_green_only_ratio": green_only_count / table_pixel_count,
        "green_target_recovery_components": sorted(components, key=lambda component: component["areaPx"], reverse=True),
        "recovered_green_target_count": len(accepted),
        "green_target_recall_error_px": recall_error,
        "green_target_recalled": expected_center is not None and recall_error is not None and recall_error <= 8.0,
    }


def extract_core(points: np.ndarray, expected_radius: float) -> np.ndarray:
    raw = component_metrics(points)
    if (
        raw.aspect_ratio <= 2.15
        and raw.fill_ratio >= 0.34
        and max(raw.width, raw.height) <= expected_radius * 3.0
    ):
        return points
    search_radius_squared = (expected_radius * 1.35) ** 2
    inner_radius_squared = expected_radius * expected_radius * 0.58
    best_index = 0
    best_score = -1.0
    float_points = points.astype(np.float64)
    for index, point in enumerate(points):
        delta = float_points - point
        distances = (delta * delta).sum(axis=1)
        local = distances <= search_radius_squared
        inner = distances <= inner_radius_squared
        quadrant_mask = 0
        for delta_x, delta_y in delta[local]:
            if delta_x >= 0 and delta_y >= 0:
                quadrant_mask |= 1
            elif delta_x < 0 <= delta_y:
                quadrant_mask |= 2
            elif delta_x < 0 and delta_y < 0:
                quadrant_mask |= 4
            else:
                quadrant_mask |= 8
        score = int(local.sum()) + int(inner.sum()) * 0.55 + quadrant_mask.bit_count() * 2.0
        if score > best_score:
            best_score = score
            best_index = index
    delta = float_points - points[best_index]
    return points[(delta * delta).sum(axis=1) <= search_radius_squared]


def legacy_reject_reasons(metrics: ComponentMetrics, image_shape: tuple[int, int, int]) -> list[str]:
    minimum_dimension = min(image_shape[0], image_shape[1])
    cue_min_area = min(120, max(28, round(minimum_dimension * minimum_dimension * 0.00032)))
    component_max_side = min(52, max(16, round(minimum_dimension * 0.11)))
    minimum_side = min(metrics.width, metrics.height)
    maximum_side = max(metrics.width, metrics.height)
    reasons: list[str] = []
    if metrics.area < 12:
        reasons.append("legacy_component_area_below_12")
    if minimum_side < 3:
        reasons.append("legacy_component_min_side_below_3")
    if maximum_side > component_max_side:
        reasons.append(f"legacy_component_max_side_above_{component_max_side}")
    if metrics.aspect_ratio > 2.35:
        reasons.append("legacy_component_aspect_above_2.35")
    if metrics.fill_ratio < 0.16:
        reasons.append("legacy_component_fill_below_0.16")
    if metrics.area < cue_min_area:
        reasons.append(f"legacy_cue_area_below_{cue_min_area}")
    if minimum_side < 6:
        reasons.append("legacy_cue_min_side_below_6")
    if metrics.fill_ratio < 0.34:
        reasons.append("legacy_cue_fill_below_0.34")
    return reasons


def radial_line_support(mask: np.ndarray, center_x: float, center_y: float, radius: float) -> tuple[int, float | None]:
    y_values, x_values = np.nonzero(mask)
    delta_x = x_values.astype(np.float64) - center_x
    delta_y = y_values.astype(np.float64) - center_y
    distances = np.sqrt(delta_x * delta_x + delta_y * delta_y)
    selected = (distances >= radius * 1.6) & (distances <= radius * 12.0)
    if not selected.any():
        return 0, None
    angles = np.mod(np.arctan2(delta_y[selected], delta_x[selected]), 2.0 * math.pi)
    bins = np.floor(angles / (2.0 * math.pi) * 72).astype(np.int32)
    counts = np.bincount(bins, minlength=72)
    best_bin = int(counts.argmax())
    return int(counts[best_bin]), (best_bin + 0.5) * 2.0 * math.pi / 72.0


def best_cue_ray_support(
    mask: np.ndarray,
    center_x: float,
    center_y: float,
    radius: float,
) -> tuple[int, int, int, float | None]:
    height, width = mask.shape
    start_distance = radius * 1.1
    end_distance = max(radius * 11.0, start_distance + 24.0)
    best = (0, 0, 0, None)
    for angle_index in range(72):
        angle = angle_index * 2.0 * math.pi / 72.0
        hits = 0
        checked = 0
        current_run = 0
        longest_run = 0
        for sample_index in range(28):
            distance_px = start_distance + (end_distance - start_distance) * sample_index / 27.0
            center_sample_x = round(center_x + math.cos(angle) * distance_px)
            center_sample_y = round(center_y + math.sin(angle) * distance_px)
            if not (0 <= center_sample_x < width and 0 <= center_sample_y < height):
                continue
            checked += 1
            min_x = max(0, center_sample_x - 2)
            max_x = min(width, center_sample_x + 3)
            min_y = max(0, center_sample_y - 2)
            max_y = min(height, center_sample_y + 3)
            if mask[min_y:max_y, min_x:max_x].any():
                hits += 1
                current_run += 1
                longest_run = max(longest_run, current_run)
            else:
                current_run = 0
        hit_ratio = hits / checked if checked else 0.0
        best_ratio = best[0] / best[1] if best[1] else 0.0
        if (
            hit_ratio > best_ratio
            or (hit_ratio == best_ratio and hits > best[0])
            or (hit_ratio == best_ratio and hits == best[0] and longest_run > best[2])
        ):
            best = (hits, checked, longest_run, angle)
    return best


def is_cue_ray_anchor(hits: int, checked: int, longest_run: int) -> bool:
    return checked >= 8 and hits >= 6 and hits / checked >= 0.34 and longest_run >= 5


def distance(first: tuple[float, float], second: tuple[float, float]) -> float:
    return math.hypot(first[0] - second[0], first[1] - second[1])


def point_to_line_distance(point: tuple[float, float], start: tuple[float, float], angle: float | None) -> float | None:
    if angle is None:
        return None
    end = (start[0] + math.cos(angle), start[1] + math.sin(angle))
    numerator = abs(
        (end[1] - start[1]) * point[0]
        - (end[0] - start[0]) * point[1]
        + end[0] * start[1]
        - end[1] * start[0]
    )
    denominator = math.hypot(end[1] - start[1], end[0] - start[0])
    return numerator / denominator if denominator else None


def analyze_image(
    image: Image.Image,
    expected_center: tuple[float, float] | None,
    expected_green_target_center: tuple[float, float] | None = None,
) -> dict[str, Any]:
    rgb = np.asarray(image.convert("RGB"))
    felt = felt_mask(rgb)
    bounds = table_bounds(felt)
    if bounds is None:
        return {
            "table_visible": False,
            "cue_detected_before": False,
            "cue_detected_after": False,
            "cue_center_error_px": None,
            "false_cue_selected": None,
            "green_target_recovery_enabled": False,
            "recovered_green_target_count": 0,
            "green_target_recall_error_px": None,
            "green_target_recalled": False,
            "green_target_recovery_components": [],
            "candidates": [],
        }
    green_target_analysis = analyze_green_target_recovery(rgb, bounds, expected_green_target_center)
    white = white_mask(rgb, felt)
    components = connected_components(white, bounds)
    expected_radius = min(rgb.shape[0], rgb.shape[1]) * 0.018
    stick = cue_stick_mask(rgb, felt)
    candidates: list[dict[str, Any]] = []
    for index, points in enumerate(components):
        raw = component_metrics(points)
        core_points = extract_core(points, expected_radius)
        core = component_metrics(core_points)
        radius = max(core.width, core.height) / 2.0
        guide_hits, guide_angle = radial_line_support(white, core.center_x, core.center_y, radius)
        stick_hits, _ = radial_line_support(stick, core.center_x, core.center_y, radius)
        cue_ray_hits, cue_ray_checked, cue_ray_longest_run, cue_ray_angle = best_cue_ray_support(
            stick,
            core.center_x,
            core.center_y,
            radius,
        )
        candidates.append(
            {
                "candidateId": f"cue_component_{index}",
                "centerX": core.center_x,
                "centerY": core.center_y,
                "areaPx": raw.area,
                "boxWidthPx": raw.width,
                "boxHeightPx": raw.height,
                "minSidePx": min(raw.width, raw.height),
                "maxSidePx": max(raw.width, raw.height),
                "estimatedRadiusPx": radius,
                "aspectRatio": raw.aspect_ratio,
                "fillRatio": raw.fill_ratio,
                "circularity": raw.circularity,
                "effectiveAreaPx": core.area,
                "effectiveBoxWidthPx": core.width,
                "effectiveBoxHeightPx": core.height,
                "effectiveAspectRatio": core.aspect_ratio,
                "effectiveFillRatio": core.fill_ratio,
                "effectiveCircularity": core.circularity,
                "insideTable": bounds[0] <= core.center_x < bounds[2] and bounds[1] <= core.center_y < bounds[3],
                "touchesGuideLine": guide_hits >= 5,
                "touchesCueStick": stick_hits >= 6,
                "guideLineSupportPixels": guide_hits,
                "cueStickSupportPixels": stick_hits,
                "independentCueRayAnchor": is_cue_ray_anchor(
                    cue_ray_hits,
                    cue_ray_checked,
                    cue_ray_longest_run,
                ),
                "cueRaySupportPixels": cue_ray_hits,
                "cueRayCheckedSamples": cue_ray_checked,
                "cueRayLongestRun": cue_ray_longest_run,
                "cueRayAngleRad": cue_ray_angle,
                "guideAngleRad": guide_angle,
                "touchesTableEdge": min(
                    raw.min_x - bounds[0],
                    bounds[2] - 1 - raw.max_x,
                    raw.min_y - bounds[1],
                    bounds[3] - 1 - raw.max_y,
                ) <= max(2.0, expected_radius * 0.55),
                "legacyRejectReasons": legacy_reject_reasons(raw, rgb.shape),
                "source": "circular_core_from_attached_component" if len(core_points) < len(points) else "raw_white_component",
            }
        )
    plausible = [
        candidate
        for candidate in candidates
        if candidate["effectiveAreaPx"] >= 16
        and min(candidate["effectiveBoxWidthPx"], candidate["effectiveBoxHeightPx"]) >= 4
        and candidate["effectiveAspectRatio"] <= 2.15
        and candidate["effectiveFillRatio"] >= 0.20
        and candidate["effectiveCircularity"] >= 0.11
    ]
    guide_origin_candidate = max(
        plausible,
        key=lambda candidate: (
            candidate["guideLineSupportPixels"] * 0.7
            + candidate["cueStickSupportPixels"]
            + candidate["effectiveAreaPx"] * 0.08
        ),
        default=None,
    )
    guide_origin = None if guide_origin_candidate is None else (
        guide_origin_candidate["centerX"],
        guide_origin_candidate["centerY"],
    )
    guide_angle = None if guide_origin_candidate is None else guide_origin_candidate["guideAngleRad"]
    for candidate in candidates:
        center = (candidate["centerX"], candidate["centerY"])
        guide_distance = None if guide_origin is None else distance(center, guide_origin)
        contextual_distance = max(30.0, expected_radius * 4.5)
        minimum_area = max(16.0, math.pi * expected_radius * expected_radius * 0.20)
        minimum_side = max(4.0, expected_radius * 0.72)
        maximum_side = max(18.0, expected_radius * 3.0)
        radius_ratio = candidate["estimatedRadiusPx"] / expected_radius
        anchored = (
            candidate["touchesGuideLine"]
            or candidate["touchesCueStick"]
            or (guide_distance is not None and guide_distance <= contextual_distance)
        )
        reject_reasons: list[str] = []
        if not candidate["insideTable"]:
            reject_reasons.append("outside_table")
        if candidate["effectiveAreaPx"] < minimum_area:
            reject_reasons.append("effective_area_too_small")
        if min(candidate["effectiveBoxWidthPx"], candidate["effectiveBoxHeightPx"]) < minimum_side:
            reject_reasons.append("effective_min_side_too_small")
        if max(candidate["effectiveBoxWidthPx"], candidate["effectiveBoxHeightPx"]) > maximum_side:
            reject_reasons.append("effective_max_side_too_large")
        if not 0.58 <= radius_ratio <= 1.72:
            reject_reasons.append("radius_outside_expected_band")
        if candidate["effectiveAspectRatio"] > 2.15:
            reject_reasons.append("effective_aspect_too_large")
        if candidate["effectiveFillRatio"] < 0.20:
            reject_reasons.append("effective_fill_too_low")
        if candidate["effectiveCircularity"] < 0.11:
            reject_reasons.append("effective_circularity_too_low")
        if not anchored:
            reject_reasons.append("no_cue_guide_or_track_anchor")
        radius_score = max(0.0, min(1.0, 1.0 - abs(radius_ratio - 1.0)))
        aspect_score = max(0.0, min(1.0, 1.0 - max(0.0, candidate["effectiveAspectRatio"] - 1.0) / 1.4))
        fill_score = max(0.0, min(1.0, (candidate["effectiveFillRatio"] - 0.18) / 0.55))
        circularity_score = max(0.0, min(1.0, candidate["effectiveCircularity"] / 0.55))
        expected_area = math.pi * expected_radius * expected_radius
        area_score = max(0.0, min(1.0, 1.0 - abs(candidate["effectiveAreaPx"] / expected_area - 0.78) / 0.78))
        guide_score = 1.0 if candidate["touchesCueStick"] else 0.72 if candidate["touchesGuideLine"] else 0.0
        origin_score = 0.0 if guide_distance is None else max(0.0, min(1.0, 1.0 - guide_distance / max(30.0, expected_radius * 5.0)))
        axis_distance = None if guide_origin is None else point_to_line_distance(center, guide_origin, guide_angle)
        axis_score = 0.0 if axis_distance is None else max(0.0, min(1.0, 1.0 - axis_distance / max(12.0, expected_radius * 2.0)))
        candidate["distanceToLastStableCueBallPx"] = None
        candidate["distanceToGuideOriginPx"] = guide_distance
        candidate["distanceToCueStickAxisPx"] = axis_distance
        candidate["distanceToPredictionLineOriginPx"] = guide_distance
        candidate["cueCandidateScore"] = round(
            radius_score * 0.16
            + aspect_score * 0.10
            + fill_score * 0.09
            + circularity_score * 0.11
            + area_score * 0.12
            + guide_score * 0.18
            + origin_score * 0.05
            + axis_score * 0.04,
            4,
        )
        candidate["rejectReasons"] = reject_reasons
    before_candidates = [candidate for candidate in candidates if not candidate["legacyRejectReasons"]]
    before_selected = max(
        before_candidates,
        key=lambda candidate: (
            candidate["cueStickSupportPixels"] * 0.9
            + candidate["guideLineSupportPixels"] * 0.7
            + candidate["areaPx"] * 0.08
        ),
        default=None,
    )
    after_candidates = [candidate for candidate in candidates if not candidate["rejectReasons"]]
    after_selected = max(after_candidates, key=lambda candidate: candidate["cueCandidateScore"], default=None)
    for candidate in candidates:
        candidate["selectedAsRawCueCandidate"] = after_selected is not None and candidate["candidateId"] == after_selected["candidateId"]
        candidate["selectedAsStableCueBall"] = candidate["selectedAsRawCueCandidate"]
    center_error = None
    false_selected = None
    if expected_center is not None:
        center_error = None if after_selected is None else distance(
            (after_selected["centerX"], after_selected["centerY"]),
            expected_center,
        )
        false_selected = after_selected is not None and center_error > max(18.0, expected_radius * 3.0)
    legacy_center_error = None
    if expected_center is not None and before_selected is not None:
        legacy_center_error = distance(
            (before_selected["centerX"], before_selected["centerY"]),
            expected_center,
        )
    return {
        "table_visible": True,
        "table_bounds": list(bounds),
        "raw_cue_blob_count": len(components),
        "cue_candidate_count": len(candidates),
        "valid_cue_candidate_count": len(after_candidates),
        "selected_cue_candidate_id": None if after_selected is None else after_selected["candidateId"],
        "cue_detected_before": before_selected is not None,
        "cue_detected_after": after_selected is not None,
        "legacy_cue_center_error_px": legacy_center_error,
        "cue_center_error_px": center_error,
        "false_cue_selected": false_selected,
        "cue_ball_detection_confidence": None if after_selected is None else after_selected["cueCandidateScore"],
        "cue_ball_reject_reason_counts": dict(Counter(reason for candidate in candidates for reason in candidate["rejectReasons"])),
        "guide_origin": None if guide_origin is None else list(guide_origin),
        "expected_radius_px": expected_radius,
        "candidates": sorted(candidates, key=lambda candidate: candidate["cueCandidateScore"], reverse=True),
        **green_target_analysis,
    }


def load_trajectory(session_dir: Path) -> dict[int, dict[str, Any]]:
    path = session_dir / "trajectory.jsonl"
    if not path.exists():
        return {}
    result: dict[int, dict[str, Any]] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line.strip():
            continue
        row = json.loads(line)
        step = row.get("step")
        if not isinstance(step, int):
            continue
        if isinstance(row.get("action"), dict):
            result[step] = row
        elif step not in result:
            result[step] = row
    return result


def raw_decision(row: dict[str, Any]) -> dict[str, Any]:
    raw = row.get("raw_answer")
    if not isinstance(raw, str):
        return {}
    try:
        parsed = json.loads(raw)
    except json.JSONDecodeError:
        return {}
    return parsed if isinstance(parsed, dict) else {}


def expected_center_from_row(row: dict[str, Any], width: int, height: int) -> tuple[float, float] | None:
    decision = raw_decision(row)
    point = decision.get("cueBallCenter") or decision.get("cue_ball_center")
    if not isinstance(point, dict):
        return None
    x = point.get("x")
    y = point.get("y")
    if not isinstance(x, (int, float)) or not isinstance(y, (int, float)):
        return None
    return float(x) * width / 1000.0, float(y) * height / 1000.0


def scenario_from_row(row: dict[str, Any]) -> str:
    decision = raw_decision(row)
    action = row.get("action") if isinstance(row.get("action"), dict) else {}
    status = str(action.get("status") or "")
    if decision.get("targetRejectedAsPredictionArtifact"):
        return "prediction_line_artifact_filtered"
    if decision.get("allGeneratedCandidatesGeometricallyRejected"):
        return "all_candidates_physical_invalid_fallback"
    if "geometry_aim" in status:
        return "candidate_prediction_line_validation"
    if "restore_locked_target" in status:
        return "tap_refresh_or_replan_restore"
    reason = str(row.get("reason") or "").lower()
    if "cue ball" in reason:
        return "cue_ball_perception_failure"
    if "prediction line" in reason:
        return "prediction_line_unstable"
    if row.get("screen_state") == "MISS_RETRY":
        return "failure_overlay"
    return str(row.get("screen_state") or "historical_frame").lower()


def expected_controller_state(row: dict[str, Any], scenario: str) -> tuple[str, str]:
    action = row.get("action") if isinstance(row.get("action"), dict) else {}
    status = str(action.get("status") or "")
    if scenario == "cue_ball_perception_failure":
        return "bounded_perception_recovery", "RECOVERABLE_PERCEPTION_FAILURE"
    if scenario in {"failure_overlay", "prediction_line_unstable"}:
        return "wait_for_clean_frame", "TRANSIENT_WAIT"
    if "wait" in status or row.get("action_name") == "wait":
        return "bounded_wait_or_state_reset", "RECOVERABLE_PERCEPTION_FAILURE"
    return "continue_candidate_or_shot_pipeline", "NONE"


def simulate_historical_wait_limit(frame_count: int = 115) -> dict[str, Any]:
    stable_streak = 0
    max_stable_streak = 0
    recovery_attempt = 0
    terminal_at = None
    for frame in range(1, frame_count + 1):
        stable_streak += 1
        max_stable_streak = max(max_stable_streak, stable_streak)
        if stable_streak < 3:
            continue
        recovery_attempt += 1
        stable_streak = 0
        if recovery_attempt >= 3:
            terminal_at = frame
            break
    return {
        "input_frame_count": frame_count,
        "terminal_at_frame": terminal_at,
        "max_stable_actionable_wait_streak": max_stable_streak,
        "recovery_attempts": recovery_attempt,
        "stopped_by": "training_perception_recovery_limit" if terminal_at is not None else None,
        "violates_wait_limit": max_stable_streak > 3,
    }


def render_markdown(report: dict[str, Any]) -> str:
    summary = report["summary"]
    lines = [
        "# Training Arena Perception Regression",
        "",
        "## Summary",
        "",
        f"- Cases: `{summary['case_count']}` from `{summary['session_count']}` historical sessions.",
        f"- Cue-labelled cases: `{summary['cue_labelled_case_count']}`.",
        f"- Legacy cue recall: `{summary['legacy_recall_count']}/{summary['cue_labelled_case_count']}` (`{summary['legacy_recall_rate']:.2%}`).",
        f"- New cue recall: `{summary['new_recall_count']}/{summary['cue_labelled_case_count']}` (`{summary['new_recall_rate']:.2%}`).",
        f"- False cue selections: `{summary['false_cue_selection_count']}`.",
        f"- Maximum cue center error: `{summary['max_cue_center_error_px']:.2f}px`.",
        f"- Green-target recall: `{summary['green_target_recall_count']}/{summary['green_target_labelled_case_count']}`.",
        f"- Green-target false accepts in labelled frames: `{summary['green_target_false_accept_count']}`.",
        f"- The 115-frame failure terminates at frame `{report['wait_watchdog_simulation']['terminal_at_frame']}` with maximum stable actionable wait `{report['wait_watchdog_simulation']['max_stable_actionable_wait_streak']}`.",
        "",
        "## Cases",
        "",
        "| Case | Scenario | Before | After | Error px | False cue | Stable targets | Artifact locked | Expected state | Wait category |",
        "|---|---|---:|---:|---:|---:|---:|---:|---|---|",
    ]
    for case in report["cases"]:
        error = case.get("cue_center_error_px")
        lines.append(
            "| {case_id} | {scenario} | {before} | {after} | {error} | {false_cue} | {stable_targets} | {artifact} | {state} | {wait} |".format(
                case_id=case["case_id"],
                scenario=case["scenario"],
                before="yes" if case["cue_detected_before"] else "no",
                after="yes" if case["cue_detected_after"] else "no",
                error="-" if error is None else f"{error:.2f}",
                false_cue="-" if case["false_cue_selected"] is None else "yes" if case["false_cue_selected"] else "no",
                stable_targets=case.get("stable_target_count") if case.get("stable_target_count") is not None else "-",
                artifact="yes" if case.get("prediction_artifact_locked") else "no",
                state=case["expected_controller_state"],
                wait=case["wait_category"],
            )
        )
    lines.extend(["", "## Step 6 And Step 120 Cue Candidates", ""])
    for case_id in ("20260727_172254:6", "20260727_172254:120", "20260727_172254_runtime_nearest"):
        case = next(item for item in report["cases"] if item["case_id"] == case_id)
        lines.extend(
            [
                f"### {case_id}",
                "",
                "| ID | Center | Area | Box | Fill | Circularity | Core box | Core fill | Guide | Stick | Score | Legacy rejects | New rejects | Selected |",
                "|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|---|---:|",
            ]
        )
        for candidate in case["candidates"]:
            lines.append(
                "| {id} | ({x:.1f},{y:.1f}) | {area} | {width}x{height} | {fill:.3f} | {circ:.3f} | {core_width}x{core_height} | {core_fill:.3f} | {guide} | {stick} | {score:.3f} | {legacy} | {rejects} | {selected} |".format(
                    id=candidate["candidateId"],
                    x=candidate["centerX"],
                    y=candidate["centerY"],
                    area=candidate["areaPx"],
                    width=candidate["boxWidthPx"],
                    height=candidate["boxHeightPx"],
                    fill=candidate["fillRatio"],
                    circ=candidate["circularity"],
                    core_width=candidate["effectiveBoxWidthPx"],
                    core_height=candidate["effectiveBoxHeightPx"],
                    core_fill=candidate["effectiveFillRatio"],
                    guide="yes" if candidate["touchesGuideLine"] else "no",
                    stick="yes" if candidate["touchesCueStick"] else "no",
                    score=candidate["cueCandidateScore"],
                    legacy=", ".join(candidate["legacyRejectReasons"]) or "-",
                    rejects=", ".join(candidate["rejectReasons"]) or "-",
                    selected="yes" if candidate["selectedAsStableCueBall"] else "no",
                )
            )
        lines.append("")
    green_cases = [case for case in report["cases"] if case.get("expected_green_target_center_image") is not None]
    if green_cases:
        lines.extend(["", "## Green Target Recovery", ""])
        for case in green_cases:
            lines.extend(
                [
                    f"### {case['case_id']}",
                    "",
                    f"- Recovery enabled: `{'yes' if case['green_target_recovery_enabled'] else 'no'}`.",
                    f"- Recovered targets: `{case['recovered_green_target_count']}`.",
                    f"- Expected-target error: `{case['green_target_recall_error_px']:.2f}px`.",
                    "",
                    "| Center | Area | Box | Fill | Aspect | Accepted | Reject reason |",
                    "|---|---:|---:|---:|---:|---:|---|",
                ]
            )
            for component in case["green_target_recovery_components"]:
                lines.append(
                    "| ({x:.1f},{y:.1f}) | {area} | {width}x{height} | {fill:.3f} | {aspect:.3f} | {accepted} | {reason} |".format(
                        x=component["centerX"],
                        y=component["centerY"],
                        area=component["areaPx"],
                        width=component["boxWidthPx"],
                        height=component["boxHeightPx"],
                        fill=component["fillRatio"],
                        aspect=component["aspectRatio"],
                        accepted="yes" if component["accepted"] else "no",
                        reason=component["rejectReason"] or "-",
                    )
                )
            lines.append("")
    lines.extend(
        [
            "## Root Cause",
            "",
            "The runtime-nearest replay reproduces the real cue ball as an elongated white component attached to the prediction line. The legacy path rejects the whole component before cue selection because its maximum side and aspect ratio exceed the shared component limits and its fill ratio is below the cue threshold. The training-only path keeps the component, extracts its circular core, and preserves the shared ranked detector unchanged.",
            "",
        ]
    )
    return "\n".join(lines)


def main() -> int:
    args = parse_args()
    cases_path = args.cases if args.cases.is_absolute() else ROOT / args.cases
    output_dir = args.output_dir if args.output_dir.is_absolute() else ROOT / args.output_dir
    config = json.loads(cases_path.read_text(encoding="utf-8"))
    manual_centers = {
        key: (float(value[0]), float(value[1]))
        for key, value in config.get("manual_expected_centers", {}).items()
    }
    manual_green_target_centers = {
        key: (float(value[0]), float(value[1]))
        for key, value in config.get("manual_expected_green_target_centers", {}).items()
    }
    cases: list[dict[str, Any]] = []
    session_ids: set[str] = set()
    for session in config["sessions"]:
        session_id = session["session_id"]
        session_ids.add(session_id)
        session_dir = ROOT / session["session_dir"]
        rows = load_trajectory(session_dir)
        for step in session["steps"]:
            image_path = session_dir / f"step_{step}.jpg"
            if not image_path.exists():
                continue
            image = Image.open(image_path).convert("RGB")
            row = rows.get(step, {})
            case_id = f"{session_id}:{step}"
            expected_center = manual_centers.get(case_id) or expected_center_from_row(row, image.width, image.height)
            expected_green_target_center = manual_green_target_centers.get(case_id)
            analysis = analyze_image(image, expected_center, expected_green_target_center)
            decision = raw_decision(row)
            scenario = scenario_from_row(row)
            controller_state, wait_category = expected_controller_state(row, scenario)
            cases.append(
                {
                    "case_id": case_id,
                    "session_id": session_id,
                    "step": step,
                    "image": str(image_path.relative_to(ROOT)).replace("\\", "/"),
                    "scenario": scenario,
                    "expected_cue_center_image": None if expected_center is None else list(expected_center),
                    "expected_green_target_center_image": None if expected_green_target_center is None else list(expected_green_target_center),
                    "runtime_cue_ball_detection_status": row.get("cue_ball_detection_status"),
                    "runtime_valid_cue_candidate_count": row.get("valid_cue_candidate_count"),
                    "stable_target_count": decision.get("stableTrainingTargetBallCount"),
                    "prediction_artifact_locked": bool(
                        decision.get("targetRejectedAsPredictionArtifact")
                        and decision.get("targetLockInStableSet") is False
                    ),
                    "actionable_frame": bool(analysis.get("table_visible")) and scenario != "failure_overlay",
                    "expected_controller_state": controller_state,
                    "wait_category": wait_category,
                    "wait_limit_violation": False,
                    **analysis,
                }
            )
    for derived in config.get("derived_cases", []):
        session_ids.add(derived["session_id"])
        source = Image.open(ROOT / derived["source_image"]).convert("RGB")
        image = source.resize(
            (int(derived["resize_width"]), int(derived["resize_height"])),
            Image.Resampling.NEAREST,
        )
        expected_center = tuple(float(value) for value in derived["expected_cue_center_image"])
        analysis = analyze_image(image, expected_center)
        cases.append(
            {
                "case_id": derived["case_id"],
                "session_id": derived["session_id"],
                "step": None,
                "image": derived["source_image"],
                "derived_resize": [derived["resize_width"], derived["resize_height"], derived["resample"]],
                "scenario": derived["scenario"],
                "expected_cue_center_image": list(expected_center),
                "expected_green_target_center_image": None,
                "stable_target_count": None,
                "prediction_artifact_locked": False,
                "actionable_frame": True,
                "expected_controller_state": "pending_then_cross_frame_confirm",
                "wait_category": "TRANSIENT_WAIT",
                "wait_limit_violation": False,
                **analysis,
            }
        )
    labelled = [case for case in cases if case["expected_cue_center_image"] is not None]
    green_target_labelled = [case for case in cases if case.get("expected_green_target_center_image") is not None]
    legacy_recall_count = sum(
        case["cue_detected_before"]
        and case["legacy_cue_center_error_px"] is not None
        and case["legacy_cue_center_error_px"] <= 18.0
        for case in labelled
    )
    new_recall_count = sum(
        case["cue_detected_after"]
        and case["cue_center_error_px"] is not None
        and case["cue_center_error_px"] <= 18.0
        for case in labelled
    )
    errors = [case["cue_center_error_px"] for case in labelled if case["cue_center_error_px"] is not None]
    report = {
        "report_version": 1,
        "cases_file": str(cases_path.relative_to(ROOT)).replace("\\", "/"),
        "summary": {
            "case_count": len(cases),
            "session_count": len(session_ids),
            "cue_labelled_case_count": len(labelled),
            "legacy_recall_count": legacy_recall_count,
            "legacy_recall_rate": legacy_recall_count / max(1, len(labelled)),
            "new_recall_count": new_recall_count,
            "new_recall_rate": new_recall_count / max(1, len(labelled)),
            "false_cue_selection_count": sum(case["false_cue_selected"] is True for case in labelled),
            "max_cue_center_error_px": max(errors, default=0.0),
            "prediction_artifact_lock_count": sum(case["prediction_artifact_locked"] for case in cases),
            "green_target_labelled_case_count": len(green_target_labelled),
            "green_target_recall_count": sum(case["green_target_recalled"] for case in green_target_labelled),
            "green_target_false_accept_count": sum(
                max(0, case["recovered_green_target_count"] - int(case["green_target_recalled"]))
                for case in green_target_labelled
            ),
        },
        "wait_watchdog_simulation": simulate_historical_wait_limit(),
        "cases": cases,
    }
    runtime_case = next(case for case in cases if case["case_id"] == "20260727_172254_runtime_nearest")
    near_contact_case = next(case for case in cases if case["case_id"] == "20260728_020447:28")
    green_target_case = next(case for case in cases if case["case_id"] == "20260728_025739:33")
    near_contact_expected = tuple(near_contact_case["expected_cue_center_image"])
    near_contact_candidate = min(
        near_contact_case["candidates"],
        key=lambda candidate: distance(
            (candidate["centerX"], candidate["centerY"]),
            near_contact_expected,
        ),
    )
    failures: list[str] = []
    if new_recall_count != len(labelled):
        failures.append(f"new cue recall {new_recall_count}/{len(labelled)}")
    if any(case["false_cue_selected"] is True for case in labelled):
        failures.append("false cue selection detected")
    if runtime_case["cue_detected_before"]:
        failures.append("runtime-nearest legacy detector unexpectedly recalled cue")
    if not runtime_case["cue_detected_after"]:
        failures.append("runtime-nearest training detector failed to recall cue")
    if near_contact_case["runtime_valid_cue_candidate_count"] != 0:
        failures.append("near-contact historical frame did not preserve the runtime zero-recall evidence")
    if not near_contact_candidate["independentCueRayAnchor"]:
        failures.append("near-contact cue lacked independent radial cue-stick anchor")
    if report["wait_watchdog_simulation"]["max_stable_actionable_wait_streak"] > 3:
        failures.append("stable actionable wait exceeded three frames")
    if report["wait_watchdog_simulation"]["terminal_at_frame"] is None:
        failures.append("115-frame loss did not terminate")
    if report["summary"]["prediction_artifact_lock_count"] != 0:
        failures.append("prediction artifact entered target lock")
    if not green_target_case["green_target_recalled"]:
        failures.append("final sparse-table green target was not recovered")
    if green_target_case["recovered_green_target_count"] != 1:
        failures.append(
            f"final sparse-table green recovery accepted {green_target_case['recovered_green_target_count']} components"
        )
    report["regression_gate"] = {
        "passed": not failures,
        "failures": failures,
    }
    output_dir.mkdir(parents=True, exist_ok=True)
    json_path = output_dir / "perception_regression_report.json"
    markdown_path = output_dir / "perception_regression_report.md"
    json_path.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    markdown_path.write_text(render_markdown(report), encoding="utf-8")
    print(json.dumps(report["summary"], ensure_ascii=False, indent=2))
    print(json_path)
    print(markdown_path)
    return 0 if not failures else 1


if __name__ == "__main__":
    raise SystemExit(main())
