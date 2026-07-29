import os
import time
import json
import datetime
from openai import OpenAI

# ==================== 配置区 ====================
API_KEY = os.environ.get("ARK_API_KEY", "")
BASE_URL = "https://ark.cn-beijing.volces.com/api/v3"

# 待测试的模型列表
MODELS = [
    "doubao-seed-2-0-lite-260215",  # Lite (已验证)
    "doubao-seed-2-0-pro-260215",   # Pro
    "doubao-seed-2-0-mini-260215",   # Mini
    "doubao-seed-1-6-flash-250828"
]

# 测试 Prompt：固定长度，保证测试一致性
TEST_PROMPT = "请写一篇关于人工智能未来发展的 300 字短文，要求观点新颖。"
LOG_FILE = "llm_benchmark_results.jsonl"

# 采样间隔设置（秒）
INTERVAL_DAY = 60 * 60    # 白天：15分钟一次 (08:00 - 22:00)
INTERVAL_NIGHT = 3*60 * 60  # 晚上：60分钟一次 (22:00 - 08:00)
# ===============================================

client = OpenAI(api_key=API_KEY, base_url=BASE_URL)

def run_benchmark(model_name):
    print(f"[{datetime.datetime.now()}] 正在启动测试: {model_name}...")
    
    start_time = time.time()
    ttft = None  # Time to First Token
    total_tokens = 0
    full_content = ""
    
    try:
        response = client.chat.completions.create(
            model=model_name,
            messages=[{"role": "user", "content": TEST_PROMPT}],
            stream=True,
            stream_options={"include_usage": True},
            # 明确禁用思维链模式，以测试纯文本生成速度
            extra_body={
                "thinking": {
                    "type": "disabled"
                }
            }
        )
        
        for chunk in response:
            if ttft is None:
                # 记录首个 token 产生的时间 (兼容 reasoning_content)
                delta = chunk.choices[0].delta if chunk.choices else None
                if delta and (getattr(delta, "content", None) or getattr(delta, "reasoning_content", None)):
                    ttft = (time.time() - start_time) * 1000 # 转为 ms
            
            # 处理内容
            if chunk.choices and chunk.choices[0].delta.content:
                full_content += chunk.choices[0].delta.content
            
            # 处理 usage
            if chunk.usage:
                total_tokens = chunk.usage.completion_tokens
        
        end_time = time.time()
        total_duration = end_time - start_time
        
        # 计算 TPS (Tokens Per Second)
        # 扣除首字延迟时间，只计算生成阶段的速度
        generation_duration = total_duration - (ttft / 1000 if ttft else 0)
        tps = total_tokens / generation_duration if generation_duration > 0 else 0
        
        result = {
            "timestamp": datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
            "model": model_name,
            "ttft_ms": round(ttft, 2) if ttft else None,
            "tps": round(tps, 2),
            "total_tokens": total_tokens,
            "duration_s": round(total_duration, 2),
            "status": "success"
        }
        
    except Exception as e:
        print(f"测试失败 ({model_name}): {e}")
        result = {
            "timestamp": datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
            "model": model_name,
            "status": "error",
            "error": str(e)
        }
    
    # 写入 JSONL 日志
    with open(LOG_FILE, "a", encoding="utf-8") as f:
        f.write(json.dumps(result, ensure_ascii=False) + "\n")
    
    print(f"结果 ({model_name}): TTFT={result.get('ttft_ms')}ms, TPS={result.get('tps')}, Tokens={result.get('total_tokens')}")
    return result

def is_daytime():
    now = datetime.datetime.now().hour
    return 8 <= now < 22

def main():
    print("豆包 LLM 多模型性能基准测试脚本启动 (已禁用 Thinking 模式)...")
    print(f"测试模型: {', '.join(MODELS)}")
    print(f"日志将保存至: {os.path.abspath(LOG_FILE)}")
    
    while True:
        for model in MODELS:
            run_benchmark(model)
            # 不同模型之间稍微停顿一下，避免触发限流
            time.sleep(2)
        
        # 动态调整下一次采样时间
        wait_sec = INTERVAL_DAY if is_daytime() else INTERVAL_NIGHT
        next_time = datetime.datetime.now() + datetime.timedelta(seconds=wait_sec)
        print(f"一轮测试结束。下一次测试预计在: {next_time.strftime('%H:%M:%S')}\n")
            
        time.sleep(wait_sec)

if __name__ == "__main__":
    main()