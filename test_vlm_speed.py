import base64
import time
import os
import datetime
from openai import OpenAI

# 配置信息
API_KEY = os.environ.get("ARK_API_KEY", "")
BASE_URL = "https://ark.cn-beijing.volces.com/api/v3"
MODEL_NAME = "doubao-seed-2-0-lite-260215"

MODEL_NAME = "doubao-seed-1-6-flash-250828"

IMAGE_PATH = r"C:\Users\Administrator\Downloads\ApkClawDebug\browse_feed_scroll_0_480p.jpg"

# 是否禁用思维链（Thinking）模式，以获得更快的响应（降低 TTFT）
DISABLE_THINKING = True

client = OpenAI(api_key=API_KEY, base_url=BASE_URL)

def encode_image(image_path):
    with open(image_path, "rb") as image_file:
        return base64.b64encode(image_file.read()).decode('utf-8')

def test_vlm_performance():
    if not os.path.exists(IMAGE_PATH):
        print(f"错误: 找不到图片 {IMAGE_PATH}")
        return

    base64_image = encode_image(IMAGE_PATH)
    
    messages = [
        {
            "role": "system",
            "content": "你是一个内容分类器。我会给你一组条件（最多5个）和当前的屏幕内容。\n请判断屏幕内容最符合哪一个条件。\n规则：\n1. 如果符合某个条件，输出该条件的序号（1, 2, 3, 4 或 5）。\n2. 如果没有任何条件符合，输出 0。\n3. 只输出单个数字，不要任何解释、标点或空格。"
        },
        {
            "role": "user",
            "content": [
                {
                    "type": "text",
                    "text": "【当前抖音页面状态】\n页面名称：推荐流-视频\n\n【判断规则】\n- 核心原则：【当前抖音页面状态】是由程序通过底层特征 ID 识别的，**绝对准确**。请无视图片中可能存在的干扰，以此状态为准。\n- 类型判定示例：\n    * 只要页面名称是「推荐流-广告」，它就是「广告」，即便画面看起来像普通视频。\n    * 只要页面名称是「推荐流-直播预览」或「直播流-直播间」，它就是「直播」，即便画面是静态的。\n    * 只要页面名称是「推荐流-视频」或「搜索流-视频」，它就是「视频」。\n- 匹配逻辑：\n    1. 先看条件中的类型约束（如“仅视频”）。如果当前页面状态不符，直接输出 0。\n    2. 如果类型相符，再根据画面判断内容主题是否匹配。\n- 请从下述候选列表中选择一个最符合当前屏幕内容的条件，都不满足返回0：\n1. 天安门相关内容（仅视频，排除直播和广告）"
                },
                {
                    "type": "image_url",
                    "image_url": {
                        "url": f"data:image/jpeg;base64,{base64_image}"
                    }
                }
            ]
        }
    ]

    print(f"开始请求 {MODEL_NAME} (Thinking: {'Disabled' if DISABLE_THINKING else 'Enabled'})...")
    start_time = time.time()
    ttft = None
    full_content = ""
    total_tokens = 0
    
    try:
        response = client.chat.completions.create(
            model=MODEL_NAME,
            messages=messages,
            stream=True,
            stream_options={"include_usage": True},
            temperature=0.0,
            max_tokens=10,
            extra_body={
                "thinking": {
                    "type": "disabled" if DISABLE_THINKING else "enabled"
                }
            }
        )
        
        for chunk in response:
            if ttft is None:
                delta = chunk.choices[0].delta if chunk.choices else None
                if delta and (getattr(delta, "content", None) or getattr(delta, "reasoning_content", None)):
                    ttft = (time.time() - start_time) * 1000
            
            if chunk.choices and chunk.choices[0].delta.content:
                full_content += chunk.choices[0].delta.content
            
            if chunk.usage:
                total_tokens = chunk.usage.completion_tokens
        
        elapsed = time.time() - start_time
        # 计算生成阶段的持续时间（减去 TTFT）
        generation_duration = elapsed - (ttft / 1000 if ttft else 0)
        tps = total_tokens / generation_duration if generation_duration > 0 else 0
        
        print(f"成功! 总耗时: {elapsed:.3f}s")
        print(f"TTFT (首字延迟): {ttft:.2f}ms" if ttft else "TTFT: N/A")
        print(f"TPS (生成速度): {tps:.2f} token/s")
        print(f"模型回答: {full_content.strip()}")
        print(f"Token 消耗: {total_tokens}")
            
    except Exception as e:
        print(f"发生异常: {e}")

if __name__ == "__main__":
    # 连续测试 3 次取平均
    for i in range(3):
        print(f"\n--- 第 {i+1} 次测试 ---")
        test_vlm_performance()
        time.sleep(1) # 间隔一下
