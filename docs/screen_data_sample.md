# 屏幕数据结构样例（问题复现现场）

> 来源：2026-03-26 10:02:38 的调试日志，任务"刷抖音找美食视频"
> 这是导致 LLM 误判的关键两帧数据

---

## 一、节点树格式说明

`get_screen_info` 返回的是无障碍节点树的文本表示，每行格式为：

```
[缩进][类名] id=资源ID text="文本内容" desc="内容描述" [clickable] [scrollable] bounds=[左,上][右,下]
```

| 字段 | 含义 | 示例 |
|------|------|------|
| `[类名]` | Android View 类型 | `[android.widget.TextView]` |
| `id=` | 资源 ID（可用于 click_by_id） | `id=com.ss.android.ugc.aweme:id/title` |
| `text=` | 元素显示文本（可用于 click_by_text） | `text="美食推荐"` |
| `desc=` | 内容描述，无障碍标签 | `desc="未点赞，喜欢17.7万，按钮"` |
| `[clickable]` | 可点击 | — |
| `[scrollable]` | 可滚动 | — |
| `bounds=` | 屏幕坐标 `[x1,y1][x2,y2]` | `bounds=[0,0][1080,2400]` |

缩进层级代表 View 层级深度（每层 2 个空格）。

---

## 二、Iter #21 的 content summary（问题帧）

**时间**：10:04:12  
**距上次 swipe**：2438ms  
**节点行数**：~1132 行  
**此帧问题**：屏幕停在"抖音热点"插卡，节点树同时包含三层内容

### 原始 content summary（从 text/desc 提取的摘要）

```
=== 第一层：上一个视频（知书电影-电影解析，仍在节点树中）===
D:知书电影
D:未点赞，喜欢40.2万，按钮
T:40.2万
D:评论4104，按钮
T:4104
D:未选中，收藏5.6万，按钮
T:5.6万
D:分享1.9万，按钮
T:1.9万
D:音乐，@抖音公民创作的原声，按钮
D:全屏观看，按钮
T:全屏观看
T:抖音精选内容
T:@知书电影
T:P1《怒火重案》最希望反派赢的电影！#甄子丹 #谢霆锋 #了不起的精讲团 #...
T:展开>
T:相关搜索
T:怒火重案一口气看完
D:点击查看更多，按钮
D:播放视频，按钮

=== 第二层：【抖音热点插卡】← 导致 LLM 误判的关键！===
T:抖音热点·去热点频道看更多>24小时精选热点   ← ⚠️ 这是热点新闻卡，不是视频
D:抖音热点·去热点频道看更多>24小时精选热点
T:抖音热点·去热点频道看更多>
D:抖音热点·去热点频道看更多>
T:24小时精选热点
D:24小时精选热点
T:热榜TOP7一个视频彻底搞懂Token @陈兴AI: Token到底是什么？全网最全合集...
D:热榜TOP7一个视频彻底搞懂Token @陈兴AI: Token到底是什么？全网最全合集...
T:热榜TOP7
T:一个视频彻底搞懂Token
T:@陈兴AI: Token到底是什么？全网最全合集，一次性彻底搞…
T:最高热度878.0万官方回应"张雪峰医疗文件…@新黄河: 张雪峰医疗文件疑遭泄露？...
T:最高热度878.0万
T:官方回应"张雪峰医疗文件…
T:@新黄河: 张雪峰医疗文件疑遭泄露？苏州卫健委：已关注…
T:热榜TOP8于东来透露因骂下属已赔…@湖北日报: 在胖东来，上级呵斥下级要罚款！...
T:热榜TOP8
T:于东来透露因骂下属已赔…
T:@湖北日报: 在胖东来，上级呵斥下级要罚款！于东来自己2…
T:不感兴趣
D:不感兴趣
T:订阅精选热点
D:订阅精选热点
T:上滑继续看视频                              ← ⚠️ 明确提示这是插卡，需要上滑
D:上滑继续看视频

=== 第三层：下方预加载的广告视频 ← LLM 看到"食材"关键词误判为美食！===
D:博华HOTELEX上海酒店及餐饮展
D:未点赞，喜欢1.1万，按钮
T:1.1万
D:评论1189，按钮
T:1189
D:未选中，收藏3359，按钮
T:3359
D:分享1.1万，按钮
T:1.1万
D:音乐，@博华HOTELEX上海酒店及餐饮展创作的原声，按钮
T:@博华HOTELEX上海酒店及餐饮展
T:3月30日起上海虹桥国家会展中心，为期四天高端国际食材展，立即点击领票。 广告  ← ⚠️ 含"食材"关键词，且标注了"广告"
T:免费领票
D:免费领票
D:播放视频，按钮

=== 底部导航栏（每帧都有）===
D:经验，按钮
D:直播，按钮
D:热点，按钮
D:精选，按钮
D:同城，按钮
D:关注，按钮
D:团购，按钮
D:商城，按钮
D:已选中，推荐，按钮
D:侧边栏
D:进度条
D:首页，按钮
D:朋友，按钮
D:拍摄，按钮
D:消息，按钮
D:我，按钮
D:用户头像
D:用户头像
D:背景图片
D:返回顶部
```

---

## 三、完整节点树格式样例（单个视频的典型结构）

```
[android.widget.FrameLayout] bounds=[0,0][1080,2400]
  [android.widget.LinearLayout] bounds=[0,0][1080,2400]
    [android.view.ViewGroup] bounds=[0,0][1080,2400] [scrollable]
      
      // ── 视频播放区域 ──
      [android.view.ViewGroup] bounds=[0,0][1080,2400]
        [android.view.SurfaceView] bounds=[0,0][1080,2400]   // 视频画面本身，无文字节点
        
        // 右侧操作栏（点赞/评论/收藏/分享/头像）
        [android.view.ViewGroup] bounds=[978,800][1080,2200]
          [android.widget.ImageView] desc="未点赞，喜欢40.2万，按钮" bounds=[978,820][1080,920] [clickable]
          [android.widget.TextView] text="40.2万" bounds=[990,920][1080,950]
          [android.widget.ImageView] desc="评论4104，按钮" bounds=[978,960][1080,1060] [clickable]
          [android.widget.TextView] text="4104" bounds=[990,1060][1080,1090]
          [android.widget.ImageView] desc="未选中，收藏5.6万，按钮" bounds=[978,1100][1080,1200] [clickable]
          [android.widget.TextView] text="5.6万" bounds=[990,1200][1080,1230]
          [android.widget.ImageView] desc="分享1.9万，按钮" bounds=[978,1240][1080,1340] [clickable]
          [android.widget.TextView] text="1.9万" bounds=[990,1340][1080,1370]
        
        // 底部信息区（作者/文案/音乐）
        [android.view.ViewGroup] bounds=[0,1800][900,2300]
          [android.widget.TextView] text="@知书电影" bounds=[20,1800][400,1850] [clickable]
          [android.widget.TextView] text="P1《怒火重案》最希望反派赢的电影！#甄子丹..." bounds=[20,1860][900,1960]
          [android.widget.TextView] text="展开>" bounds=[800,1960][900,1990] [clickable]
          [android.view.ViewGroup] bounds=[0,2000][600,2060]          // 音乐信息行
            [android.widget.ImageView] desc="音乐，@抖音公民创作的原声，按钮" bounds=[0,2000][60,2060] [clickable]
            [android.widget.TextView] text="@抖音公民创作的原声" bounds=[70,2010][500,2050]
      
      // ── 底部导航栏（固定） ──
      [android.view.ViewGroup] bounds=[0,2280][1080,2400]
        [android.widget.TextView] desc="已选中，推荐，按钮" text="推荐" bounds=[0,2290][180,2400] [clickable]
        [android.widget.TextView] desc="首页，按钮" text="首页" bounds=[...] [clickable]
        ...
```

---

## 四、抖音热点插卡的节点特征（用于识别）

当 `get_screen_info` 返回的节点树中出现以下任一内容，说明当前是**插卡**不是视频：

| 特征文本 | 含义 |
|---------|------|
| `text/desc 包含 "抖音热点"` | 热点新闻插卡 |
| `text/desc 包含 "上滑继续看视频"` | 热点插卡底部提示 |
| `text/desc 包含 "去热点频道"` | 热点插卡标题 |
| `text/desc 包含 "24小时精选热点"` | 热点插卡副标题 |
| `text/desc 包含 "热榜TOP"` | 热点榜单条目 |
| `text/desc 包含 "广告"` 且无明显单一视频主体 | 广告插卡 |

---

## 五、正常帧 vs 问题帧对比

### 正常帧（Iter #7，单个视频）
```
作者: 花千小骨⁸²¹🕌
文案: 早该知道泡沫 一触就破～🫧#舞蹈#泡沫#泡沫转场挑战#抖音年味舞蹈大赏
互动: 喜欢20.6万 / 评论2278 / 收藏1.7万 / 分享10.9万
→ 节点树只含这一个视频的信息，边界清晰
```

### 问题帧（Iter #21/23，三层混合）
```
层1（上方已划过）: 知书电影 - 电影解析
层2（当前屏幕）:   【抖音热点插卡】热榜新闻 × N条
层3（下方预加载）: 博华HOTELEX食材展广告     ← LLM 误判为美食视频
→ 三层节点同时出现在树里，LLM 难以判断"当前"是哪一个
```
