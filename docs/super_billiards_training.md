# 超级台球大师训练数据闭环

## 当前阶段

第一阶段已经改成“快速实战 + 数据沉淀”：

1. 每步仍由截图级 VLM 判断当前状态和动作。
2. `local_aim_scan` 开启时，本地 ghost-ball 几何只计算目标线路点，然后点击该线路点并立即击球，不再拖左侧方向 UI 扫描。
3. 开球/抢开/只有力度可控的页面直接 `powerShot`；如果确认没有好球，也保持当前方向打一杆，避免 2 分钟对局时间被转向耗尽。
4. 8 球排位每次可击球都必须输出 `legalGroup / targetLegal`；策略只考虑进球、走位和明显犯规风险，不按斯诺克考虑防守。
5. 8 球排位非首杆阶段如果目标/袋口不清楚、合法性未确认、黑 8 风险、或误把 `left_middle/right_middle/side_middle` 当袋口，工具会保持当前方向默认满力出杆，并记录 `ranked_unclear_target_shot=true` 与原因；旧 `safety_power_cap` 只作为历史兼容字段。
6. 如果 `legalGroup=solids/stripes` 且 `targetBall` 名称能确认是同组球，工具会修正 `targetLegal`；当前线已经撞到合法目标球且袋口合法时，`powerShot` 不会低于 `0.52`，避免明明可打却轻到没效果。
7. 排位模式选择页/排位开始页/试用球杆弹窗如果 VLM 输出 `tap` 但漏掉坐标，执行层会用固定兜底坐标点击 8 球排位卡片、“开始比赛”或“直接进入”，避免卡在大厅/弹窗反复判断。
8. 匹配中/加载中如果 VLM 误输出无坐标 `tap`，执行层会改成 `wait`，避免产生无效缺坐标动作。
9. `localAimScan` 遇到目标袋口/ghost ball 点位异常时，不再空耗一步，而是执行 `geometry_aim_invalid_reference_fallback_shot_success` 兜底出杆并记录原因。
10. 额外输出 `training_samples.jsonl`，用于后续大模型复盘和小模型蒸馏。

## 运行前预检

本地脚本 `work/mqtt_billiards_auto_simple.py` 会在发 MQTT 任务前做设备预检：

- 自动检查 adb 设备是否在线。
- 自动启用 `com.apk.claw.android/com.apk.claw.android.service.ClawAccessibilityService`。
- 安装/更新 APK 后，Android/小米系统经常只保留“已启用”设置但断开无障碍服务绑定；脚本现在会检查 `ClawAccessibilityService` 是否真的出现在系统 ServiceRecord 里，没绑定就自动把该服务从 enabled list 移除再加回去，强制重绑。
- 自动确认 `com.apk.claw.android` Agent 进程是否运行；未运行时会打开一次 SwarmClaw 再返回上一页。

如果只想调 MQTT，不想改手机状态，可设置：

```bash
DEVICE_PREFLIGHT_ENABLED=false python work/mqtt_billiards_auto_simple.py
```

## 一键采集排位闭环

当前推荐用采集脚本追加样本。它会主动清掉上一局结算确认，调用排位自动化，拉取最新 session，生成 teacher 队列，合并标签，并重建聚合数据集：

```bash
python scripts/collect_super_billiards_ranked.py --games 1
```

如果只想先快速拉新局日志、不消耗 teacher review：

```bash
python scripts/collect_super_billiards_ranked.py --games 3 --skip-review
```

## 推荐运行参数

```json
{
  "enable_aim_control": true,
  "local_aim_scan": true,
  "record_training_samples": true,
  "save_training_screenshots": true,
  "game_mode": "8_ball_ranked"
}
```

`game_mode` 建议按玩法写成稳定标签：

- `8_ball_ranked`
- `8_ball_match`
- `snooker`
- `single_challenge`
- `gold_rush`
- `9_ball_match`

## 输出文件

每次运行会在 `game_play/super_billiards_master/<session_id>/` 下生成：

- `trajectory.jsonl`：完整视觉决策日志，保留原始决策和执行结果。
- `training_samples.jsonl`：训练专用样本，只保留调杆、击球、复盘相关步骤。
- `step_*.jpg`：训练样本截图，默认随 `save_training_screenshots=true` 保存。

## 生成大模型复盘队列

先把需要复盘的样本筛出来，不直接影响线上打球：

```bash
python scripts/review_super_billiards_samples.py <session_dir_or_training_samples.jsonl>
```

常用例子：

```bash
python scripts/review_super_billiards_samples.py D:\path\to\game_play\super_billiards_master\20260721_143000 --max-items 50
```

脚本会生成 `llm_review_queue.jsonl`，每条包含：

- 当前样本的截图、VLM 点位、ghost-ball 几何、点击瞄准点和击球结果。
- 8 球排位的 `legal_group / target_legal`、`shot_category` 和 `path_blocked`，用于复盘目标球是否合法。
- 若是赛后复盘页，会自动关联上一杆 `shot_attempt`。
- 给大模型的严格 JSON 输出要求，用于补 `failure_reason / angle_label / power_label / strategy_label`。

## 合并大模型复盘结果

大模型复盘完成后，把结果保存成 JSONL，每行至少带 `session_id` 和 `step`，再加 `review` 字段：

```json
{"session_id":"20260721_143000","step":12,"previous_shot_step":11,"review":{"label_status":"reviewed","trainable":true,"outcome":"miss","failure_reason":"undercut","angle_label":"undercut","power_label":"good","strategy_label":"pot","target_quality":0.72,"confidence":0.86,"teacher_notes":"目标球偏薄，力度基本够。"}}
```

合并命令：

```bash
python scripts/apply_super_billiards_reviews.py <session_dir_or_training_samples.jsonl> <review_results.jsonl>
```

输出文件：

- `labeled_training_samples.jsonl`：合并后的训练样本。
- `review_merge_report.json`：合并数量、跳过数量和输入输出路径。

如果复盘样本是 `post_shot_review`，并且带有 `previous_shot_step` 或样本内的 `linked_previous_shot_step`，脚本会把同一份结果同步写回上一杆 `shot_attempt`。

### 人工确认成功页的快速补标

仅当手机已明确显示“填写球局信息”成功页、但电脑端超时导致终局记录缺失时，使用本地补标工具。它不会调用大模型、不会重训，只会写入可审计的成功页证据、生成 `post_shot_review` 并复用上述合并器回写上一杆：

```bash
python scripts/record_super_billiards_manual_success.py <session_dir> --evidence <success_form_screenshot> --confirm-success
```

默认选择该局最后一杆，并从出杆记录中提取力度；多杆局可补充 `--previous-shot-step <n>`。重复运行是幂等的，不会重复追加成功桥接记录。

## 构建聚合训练集

多局复盘完成后，把所有 `labeled_training_samples.jsonl` 汇总成统一数据集：

```bash
python scripts/build_super_billiards_dataset.py work --output-dir work/super_billiards_dataset
```

输出文件：

- `labeled_training_samples_all.jsonl`：去重后的全量复盘样本。
- `trainable_shots.jsonl`：可直接用于小模型训练的 `shot_attempt` 样本，默认过滤 `outcome=unknown`。
- `dataset_summary.json`：按 outcome、failure_reason、action_status、shot_category、session 汇总的指标。

## 训练样本类型

- `aim_alignment`：本地几何瞄准过程，用来训练目标线路点/角度校准模型。
- `shot_attempt`：真实击球尝试，用来训练候选杆评分和力度模型。
- `post_shot_review`：进球、没进、犯规、成功/失败页，用来给上一杆补标签。

## 后续蒸馏目标

先不要训练一个端到端大模型，优先拆成三个小模型：

1. 目标选择：该打哪颗球、进哪个袋。
2. 角度修正：ghost-ball 基础线路上应点击哪个点，是否需要偏厚/偏薄。
3. 力度走位：轻打/中力/重打，以及白球大致停留风险；开球/抢开单独记录力度标签。

大模型只做慢速老师：排位赛优先复盘失败杆、低置信度杆、转向后未进杆和力度问题；只有斯诺克才额外复盘防守/犯规风险杆，再把标签写回训练数据。

## 首版快速策略蒸馏

已有 teacher 标签后，可以先训练一个标准库版轻量策略，作为后续端上小模型/规则缓存的中间产物：

```bash
python scripts/train_super_billiards_fast_policy.py work/super_billiards_dataset/trainable_shots.jsonl --output work/super_billiards_dataset/fast_policy.json
```

当前脚本会输出：

- `fast_policy.json`：朴素贝叶斯分类器，用 `action_status / shot_category / target_legal / ranked_unclear_target_shot / power_bucket` 等离散特征预测本杆是 `good` 还是 `bad`。
- `leave_one_out`：留一法自检准确率，用于判断当前样本是否足以端上接管。
- `recommended_power`：按杆型统计 teacher 认可样本的中位力度，先用于人工调参，后续再接入 Android 端快速决策。

这一步不是最终胜率模型，只是把 gpt-5.5 teacher 经验压缩成可检查的小模型文件；当 `good` 样本数继续增加后，再把它接进运行时，替换一部分低价值 VLM 调用。

## 运行时低延迟快路径

`fast_vlm_mode=true` 时，Android 端会在调用 VLM 前先做本地快判定：

- 无障碍文本命中“开始比赛/开始匹配/直接进入”等按钮时，直接点击。
- 端上 OCR 命中“失败/胜利/结算/对局分享/总时间完了”等结算特征时，直接 `finish`，不会点结算页的“确定”。
- 端上 OCR 命中试用球杆弹窗、球杆能量不足弹窗、等级提升弹窗、匹配/加载页时，直接 `tap` 或 `wait`。
- 为安全起见，只要本局已经有过击球，OCR 快路径不会仅凭“确定/确认/开始比赛”执行点击，避免误点结算后进入下一局。
- 如果 VLM 超时或已经出现过 `ranked_unclear_target_shot`，Android 端会先用当前截图做轻量本地球/袋检测，生成 ghost-ball 候选并交给 `shot_ranker` 排序。当前线上默认是 observe-only：只记录候选和 teacher 数据，不主动 `localAimScan`，避免候选模型不成熟时乱调方向。
- 如果 8 球排位已经连续两杆被判为 `ranked_unclear_target_shot` 或历史 `safety_power_cap`，且当前画面仍是绿色球桌，运行时会用本地 `local_ranked_repeat_policy` 保持当前方向 `powerShot=1.0`，避免每一杆都等 VLM，但不把它当防守策略。

命中本地快路径的轨迹行会在 `raw_answer` 里出现 `fastDecision=true`，并带 `fastDecisionSource=ocr`、`fastDecisionSource=local_geometry_observe_only`、`fastDecisionSource=timeout_local_geometry_observe_only` 或 `fastDecisionSource=local_ranked_repeat_policy`；未调用 VLM 的步骤对应 `llm_latency_ms=0`。只有代码里的本地几何执行开关显式打开时，才允许出现 `local_geometry_candidate` / `timeout_local_geometry_candidate` 并执行 `localAimScan`。
新版还会在 `trajectory.jsonl` 顶层记录 `fast_decision_source`、`shot_candidate_count`、`selected_shot_candidate_id`；采集 summary 里会额外输出 `local_geometry_candidate_steps` 和 `timeout_local_geometry_steps`，用于判断是否真的减少了 unclear fallback。
