package com.smarttesting.platform.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 模型服务调用失败时的提示文案：要带模型名、状态码、上游错误码和可操作的排查方向 */
class ParameterizationAiClientErrorTest {

    @Test
    void upstreamInternalErrorMentionsModelAndSuggestion() {
        String body = "{\"error\":{\"message\":\"An internal error has occured, please try again later or contact service support.\","
                + "\"type\":\"internal_error\",\"param\":null,\"code\":\"internal_error\"}}";
        String msg = ParameterizationAiClient.describeUpstreamError(500, body, "qwen3.8-omni-flash-realtime");
        assertTrue(msg.contains("qwen3.8-omni-flash-realtime"), msg);
        assertTrue(msg.contains("HTTP 500"), msg);
        assertTrue(msg.contains("internal_error"), msg);
        assertTrue(msg.contains("参数配置"), msg);
    }

    @Test
    void quotaExhaustedPointsToQuota() {
        String body = "{\"error\":{\"message\":\"Free quota exhausted. To continue accessing the model on a paid basis, "
                + "please add funds.\",\"type\":\"AllocationQuota.FreeTierOnly\",\"code\":\"AllocationQuota.FreeTierOnly\"}}";
        String msg = ParameterizationAiClient.describeUpstreamError(403, body, "qwen-plus");
        assertTrue(msg.contains("额度"), msg);
        assertTrue(msg.contains("AllocationQuota.FreeTierOnly"), msg);
    }

    @Test
    void modelNotFoundPointsToModelName() {
        String body = "{\"error\":{\"message\":\"Model not exist.\",\"type\":\"invalid_request_error\",\"code\":\"model_not_found\"}}";
        String msg = ParameterizationAiClient.describeUpstreamError(404, body, "qwen-vl-plus");
        assertTrue(msg.contains("模型名称"), msg);
    }

    @Test
    void unauthorizedPointsToApiKey() {
        String msg = ParameterizationAiClient.describeUpstreamError(401, "{\"error\":{\"message\":\"Invalid API-key.\"}}", "m");
        assertTrue(msg.contains("API Key"), msg);
    }

    @Test
    void streamErrorBodyIsStillParsed() {
        // 流式接口出错时返回 200 + 事件流，错误藏在 data 行里
        String body = "data: {\"error\":{\"code\":\"invalid_value\",\"message\":\"Invalid value: ''.\",\"type\":\"invalid_request_error\",\"param\":\"type\"}}";
        String msg = ParameterizationAiClient.describeUpstreamError(200, body, "m");
        assertTrue(msg.contains("invalid_value"), msg);
        assertTrue(msg.contains("Invalid value"), msg);
    }

    @Test
    void unparseableBodyDoesNotCrash() {
        String msg = ParameterizationAiClient.describeUpstreamError(502, "<html>Bad Gateway</html>", "m");
        assertTrue(msg.contains("HTTP 502"), msg);
        assertFalse(msg.contains("null"), msg);
    }
}
