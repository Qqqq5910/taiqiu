# Aim Transition v1.0.0

## Phase 1 Scope

Phase 1 is `Observability and Identifiability`: freeze the measurement language for Super Billiards aiming control before adding models, probe execution, MPC, RL, OPD, or automatic promotion.

Phase 1 answers three questions:

1. Can guide-line angle be measured stably?
2. Does `swipe -> delta_angle` have an identifiable pattern in real interaction data?
3. Does a data-driven challenger improve over the current heuristic champion?

Do not mix Phase 1 changes with fast-policy updates, teacher-label expansion, new aiming prompts, ranked-match active probing, online controller replacement, MPC, RL, or OPD.

## Angle Convention

All angle values use screen coordinates:

- Origin: cue-ball center for ray and guide-line calculations.
- `+x`: screen right.
- `+y`: screen down.
- Source: `atan2(dy, dx)`.
- Positive direction: clockwise on screen because `+y` points downward.
- Range: `[-180 deg, 180 deg)`.
- `0 deg`: right.
- `90 deg`: down.
- `-90 deg`: up.
- `180 deg` normalizes to `-180 deg`.

Every observer or transition writer must preserve both values when available:

- `raw_angle_deg`: angle before direction/orientation resolution when meaningful.
- `resolved_angle_deg`: directed, normalized guide angle after cue-ball-origin disambiguation.

All modules must use the shared angle math implementation. The only valid transition delta definition is:

```text
delta_angle_deg = normalizeDeg(afterDeg - beforeDeg)
```

Required boundary behavior:

```text
179 deg  -> -179 deg = +2 deg
-179 deg -> 179 deg  = -2 deg
10 deg   -> 20 deg   = +10 deg
20 deg   -> 10 deg   = -10 deg
180 deg normalized = -180 deg
```

## Guide-Line Orientation Disambiguation

A detected segment is not enough to define a guide-line angle because an undirected line can be off by `180 deg`. The observer must resolve direction using this evidence order:

```text
cue-ball center -> prediction-line start -> prediction-line outward direction
```

If the endpoint nearer the cue ball cannot be determined, set `orientation_resolved = false`, `valid_transition = false`, and `invalid_reason = "ORIENTATION_UNRESOLVED"`. Never choose an arbitrary line direction.

## Guide Angle Observation Contract

The observer output must include angle, geometry, confidence, and status instead of returning only a scalar angle:

```kotlin
data class GuideAngleObservation(
    val frameId: String,
    val timestampMs: Long,
    val rawAngleDeg: Double?,
    val resolvedAngleDeg: Double?,
    val orientationResolved: Boolean,
    val orientationConfidence: Double,
    val orientationMethod: String?,
    val cueBallCenterX: Double?,
    val cueBallCenterY: Double?,
    val lineStartX: Double?,
    val lineStartY: Double?,
    val lineEndX: Double?,
    val lineEndY: Double?,
    val guideLengthPx: Double?,
    val estimatedAngleResolutionDeg: Double?,
    val confidence: Double,
    val status: GuideAngleStatus
)
```

Valid statuses:

```text
VALID
CUE_BALL_NOT_FOUND
LINE_NOT_FOUND
LINE_TOO_SHORT
AMBIGUOUS_LINES
ORIENTATION_UNRESOLVED
OCCLUDED
ANIMATION_UNSTABLE
```

`confidence` should be calibrated from guide length, line-fit residual, distance between cue-ball center and guide-line origin, consecutive-frame consistency, and candidate-line ambiguity.

## Static Observer Gate A

A stable observation cannot be defined by a fixed sleep only. Sample every `100-150 ms` until stable or timeout. Initial max wait is `1500 ms`; timeout records an invalid transition instead of forcing the last frame into training data.

Collect at least:

```text
3 angle regions x 5 independent static scenes x 20 frames = 300 observations
```

Gate A must be computed by code, not manual report reading:

```text
validDetectionRate >= 0.95
orientationResolutionRate >= 0.98
angleStdDeg <= 0.5
p95DeviationDeg <= 0.8
maxFrameJumpDeg <= 1.2
```

If Gate A fails, stop dynamics collection and improve the observer only.

## Aim Transition Schema

Store dynamics data separately from teacher review data in `aim_transitions_v1.jsonl`. Each record must use `schema_version = "aim_transition_v1.0.0"` and include enough provenance to reproduce and audit the measurement.

Required top-level groups:

- Identity: `schema_version`, `transition_id`, `session_id`, `episode_id`, `probe_batch_id`, `probe_plan_id`, `reset_group_id`, `timestamp_ms`.
- Code provenance: `code_commit`, `game_package`, `game_build`, `agent_build`, `observer_version`, `angle_algorithm`, `screenshot_scale`, `line_detector_params_hash`, `action_executor_version`.
- Screen context: `screen_width_px`, `screen_height_px`, `orientation`, `ui_scale`, `game_phase_before`, `game_phase_after`.
- Raw evidence refs: `before_frame_path`, `after_frame_path`, `screen_recording_ref`.
- Time consistency: `before_capture_ms`, `action_start_ms`, `action_end_ms`, `after_stable_ms`.
- `before`: stable angle observation before action.
- `action.requested`: requested swipe start/end, delta, normalized delta, distance, and duration.
- `action.executed`: accessibility execution confirmation, actual submit/completion times, actual duration, and executor error.
- `after`: stable angle observation after action.
- `derived`: `delta_angle_deg`, `direction_sign`, `absolute_delta_angle_deg`.
- `analysis_only`: target angle and before/after target error, never used as forward-dynamics input.
- `safety`: probe/reset/OOD/accidental-shot signals.
- `quality`: `valid_transition`, structured `invalid_reason`, and `sample_weight`.

`action.executed` means Android accessibility reported the gesture was submitted and completed. It is not proof of the true finger trajectory. If future instrumentation infers actual motion from system events or recordings, add a separate `observed_action` object instead of overloading `executed`.

## Forward Dynamics Fields

First-version forward dynamics may use only direct state/action/context causes:

- `current_angle_deg` from `before.resolved_angle_deg`
- `cue_ball_x_norm`
- `cue_ball_y_norm`
- `action.requested.start_x_norm`
- `action.requested.start_y_norm`
- `action.requested.dx_norm`
- `action.requested.dy_norm`
- `action.requested.duration_ms`
- screen aspect ratio
- observer/action-executor versions for filtering or grouping

Predict `delta_angle_deg`.

Do not feed these fields into the main forward model: `target_angle_deg`, `error_before_deg`, `error_after_deg`, teacher labels, shot outcome, or pot/foul result. They may be stored for analysis or controller evaluation only.

## Transition Validity

Set `quality.valid_transition = true` only when all conditions hold:

- before and after observations are stable
- both phases are `aiming`
- both angle detections meet confidence thresholds
- orientation is resolved before and after
- no shot occurred
- cue-ball position is effectively unchanged
- no popup or page switch occurred
- requested action was submitted and completed
- `delta_angle_deg` is not an obvious detection outlier

Invalid reasons are structured and retained:

```text
BEFORE_UNSTABLE
AFTER_UNSTABLE
LOW_CONFIDENCE
ORIENTATION_UNRESOLVED
ACCIDENTAL_SHOT
GAME_PHASE_CHANGED
CUE_BALL_MOVED
UI_INTERRUPTED
ACTION_EXECUTION_FAILED
ANGLE_JUMP_OUTLIER
OOD_REJECTED
```

Do not drop invalid records. They remain useful for observer, safety, and OOD analysis, but they must not enter dynamics training.

## Probe Coverage and Split Rules

Phase 1 does not require random exploration. Use a fixed matrix first:

- action directions: `(+dx, 0)`, `(-dx, 0)`, `(0, +dy)`, `(0, -dy)`
- distance buckets: `4 px`, `8 px`, `16 px`
- initial angle buckets: `[-150, -90)`, `[-90, -30)`, `[-30, 30)`, `[30, 90)`, `[90, 150)`
- start regions: near cue ball, near guide-line midpoint, current heuristic default control region

Gate B coverage for a trainable dataset:

```text
valid transitions >= 300
accidental shots = 0
each key action direction >= 40
each key distance bucket >= 40
each major angle bucket >= 50
all invalid records have structured reasons
```

Do not split randomly by row. Split by groups:

```text
same reset_group_id never crosses train/validation/test
same probe_batch_id never crosses train/validation/test
same continuous session_id should not cross train/validation/test when possible
```

## Baselines and Gate C

Champion is the current heuristic controller. Export its coefficient and applicability rules before comparing.

Challenger 1 is a per-direction linear model: `dx > 0`, `dx < 0`, `dy > 0`, `dy < 0`.

Challenger 2 is Ridge or RLS over `state + action -> delta_angle`.

Gate C allows moving toward MPC only if the challenger improves over Champion on an independent test set:

```text
MAE at least 20% lower than Champion
P95 error not worse than Champion
direction sign accuracy >= 95%
direction error rate not worse than Champion
no obvious direction-reversal bucket
improvement is consistent across sessions
```

If Gate C fails, do not enter MPC. Analyze missing state variables, data quality, observer limits, or whether the current heuristic is already strong enough.
