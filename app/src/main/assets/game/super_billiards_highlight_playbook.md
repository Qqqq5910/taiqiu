# 超级台球大师高光短手册
仅用于让 VLM 识别当前局面是否像高光样本；当前版本仍只执行 wait/tap/finish/powerShot，不执行方向、杆法或旋转。

可选技能标签：
- continuous_run_position_play：连续进球/清台走位；多颗可打球且需要为下一杆留位置。
- draw_back_spin：低杆回旋；白球和目标球近似直线，希望击中后回拉或减速。
- follow_rail_hold：高杆跟进/吸库；击中后需要白球继续向前或贴库走位。
- side_spin_position：左塞/右塞/反带；白球预计碰库，需要改变反弹角。
- bank_shot：反弹/借库；目标球直进不清晰，但靠库反弹线路明显。
- obstacle_escape：障碍球/解球；白球到目标球之间被明显阻挡。
- combo_or_double_pot：组合/双下；角袋附近多颗球可连锁进袋。
- trick_pattern_highlight：花式摆球；大量球呈图案或挑战摆法，不是普通 8 球局面。

输出要求：如果启用高光识别，请在 JSON 中额外给出 highlightSkill 和 shouldUseSkill。当前不能为了高光去拖动方向或点旋转面板。
