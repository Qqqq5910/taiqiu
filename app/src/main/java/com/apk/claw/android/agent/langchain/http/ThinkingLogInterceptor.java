package com.apk.claw.android.agent.langchain.http;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;

import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * OkHttp 拦截器：从 OpenAI 兼容接口的响应中提取 reasoning_content（思考链）并写入 logcat。
 * <p>
 * 日志格式:
 *   [Thinking] 🧠 tokens=xxx | 前200字...
 *   [Thinking] ⚡ (no reasoning_content)
 */
public class ThinkingLogInterceptor implements Interceptor {

    private static final String TAG = "BrowseFeed";
    private static final int MAX_THINKING_LOG_CHARS = 300;

    @Override
    public Response intercept(Chain chain) throws IOException {
        Response response = chain.proceed(chain.request());

        ResponseBody responseBody = response.body();
        if (responseBody == null) return response;

        MediaType contentType = responseBody.contentType();
        String bodyStr = responseBody.string();

        // 重新包装 ResponseBody，string() 只能消费一次
        Response newResponse = response.newBuilder()
                .body(ResponseBody.create(contentType, bodyStr))
                .build();

        try {
            JSONObject json = new JSONObject(bodyStr);
            JSONArray choices = json.optJSONArray("choices");
            if (choices != null && choices.length() > 0) {
                JSONObject message = choices.getJSONObject(0).optJSONObject("message");
                if (message != null) {
                    String reasoningContent = message.optString("reasoning_content", null);
                    if (reasoningContent != null && !reasoningContent.isEmpty()) {
                        int tokenCount = reasoningContent.split("\\s+").length; // 粗略估算词数
                        String preview = reasoningContent.length() > MAX_THINKING_LOG_CHARS
                                ? reasoningContent.substring(0, MAX_THINKING_LOG_CHARS) + "..."
                                : reasoningContent;
                        Log.i(TAG, "[Thinking] 🧠 approx_words=" + tokenCount + " | " + preview);
                    } else {
                        Log.i(TAG, "[Thinking] ⚡ (no reasoning_content, model answered directly)");
                    }
                }
            }

            // 同时打印 usage 中的 completion_tokens_details（如果有）
            JSONObject usage = json.optJSONObject("usage");
            if (usage != null) {
                JSONObject details = usage.optJSONObject("completion_tokens_details");
                if (details != null) {
                    int reasoningTokens = details.optInt("reasoning_tokens", -1);
                    if (reasoningTokens >= 0) {
                        Log.i(TAG, "[Thinking] 📊 reasoning_tokens=" + reasoningTokens
                                + " total_completion=" + usage.optInt("completion_tokens", -1));
                    }
                }
            }
        } catch (Exception e) {
            // 解析失败不影响主流程，静默忽略
        }

        return newResponse;
    }
}
