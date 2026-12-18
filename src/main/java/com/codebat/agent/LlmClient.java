package com.codebat.agent;

import com.codebat.util.JsonUtil;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;

/**
 * Provider-agnostic LLM client supporting:
 * - LOCAL: Zero-dependency deterministic CodeBat AI tutor/agent engine (works offline)
 * - GEMINI: Google Gemini REST API
 * - OPENAI: OpenAI / Groq / OpenRouter compatible /v1/chat/completions
 * - OLLAMA: Local Ollama /v1/chat/completions
 */
public class LlmClient {

    public record LlmConfig(
            String provider, // LOCAL | GEMINI | OPENAI | OLLAMA
            String apiKey,
            String model,
            String baseUrl
    ) {
        public Map<String, Object> toPublicMap() {
            return JsonUtil.obj(
                    "provider", provider,
                    "model", model,
                    "baseUrl", baseUrl,
                    "hasApiKey", apiKey != null && !apiKey.isBlank()
            );
        }
    }

    private volatile LlmConfig config;
    private final HttpClient httpClient;

    public LlmClient() {
        String envGemini = System.getenv("GEMINI_API_KEY");
        String envOpenAi = System.getenv("OPENAI_API_KEY");
        if (envGemini != null && !envGemini.isBlank()) {
            this.config = new LlmConfig("GEMINI", envGemini.trim(), "gemini-2.5-flash", "https://generativelanguage.googleapis.com");
        } else if (envOpenAi != null && !envOpenAi.isBlank()) {
            this.config = new LlmConfig("OPENAI", envOpenAi.trim(), "gpt-4o-mini", "https://api.openai.com/v1");
        } else {
            this.config = new LlmConfig("LOCAL", "", "codebat-local-agent-v1", "");
        }
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    public LlmConfig getConfig() {
        return config;
    }

    public synchronized void updateConfig(String provider, String apiKey, String model, String baseUrl) {
        String p = (provider == null || provider.isBlank()) ? "LOCAL" : provider.trim().toUpperCase();
        String effectiveKey = (apiKey != null && !apiKey.isBlank()) ? apiKey.trim() : this.config.apiKey();
        if ("LOCAL".equals(p)) {
            this.config = new LlmConfig("LOCAL", "", "codebat-local-agent-v1", "");
            return;
        }
        String defaultModel = switch (p) {
            case "GEMINI" -> "gemini-2.5-flash";
            case "OLLAMA" -> "llama3.1";
            default -> "gpt-4o-mini";
        };
        String defaultUrl = switch (p) {
            case "GEMINI" -> "https://generativelanguage.googleapis.com";
            case "OLLAMA" -> "http://localhost:11434/v1";
            default -> "https://api.openai.com/v1";
        };
        this.config = new LlmConfig(
                p,
                effectiveKey == null ? "" : effectiveKey,
                (model == null || model.isBlank()) ? defaultModel : model.trim(),
                (baseUrl == null || baseUrl.isBlank()) ? defaultUrl : baseUrl.trim()
        );
    }

    public boolean isRemoteEnabled() {
        LlmConfig c = this.config;
        if ("LOCAL".equals(c.provider())) return false;
        if ("OLLAMA".equals(c.provider())) return true;
        return c.apiKey() != null && !c.apiKey().isBlank();
    }

    public Optional<String> complete(String systemPrompt, List<Map<String, String>> history, String userPrompt) {
        LlmConfig c = this.config;
        if (!isRemoteEnabled()) {
            return Optional.empty();
        }
        try {
            return switch (c.provider()) {
                case "GEMINI" -> callGemini(c, systemPrompt, history, userPrompt);
                case "OPENAI", "OLLAMA" -> callOpenAiCompatible(c, systemPrompt, history, userPrompt);
                default -> Optional.empty();
            };
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    @SuppressWarnings("unchecked")
    private Optional<String> callGemini(LlmConfig c, String systemPrompt, List<Map<String, String>> history, String userPrompt) throws Exception {
        String url = c.baseUrl().replaceAll("/+$", "") + "/v1beta/models/" + c.model() + ":generateContent?key=" + c.apiKey();
        List<Map<String, Object>> contents = new ArrayList<>();
        if (history != null) {
            for (Map<String, String> turn : history) {
                String role = "assistant".equals(turn.get("role")) ? "model" : "user";
                contents.add(JsonUtil.obj("role", role, "parts", List.of(JsonUtil.obj("text", turn.get("content")))));
            }
        }
        contents.add(JsonUtil.obj("role", "user", "parts", List.of(JsonUtil.obj("text", userPrompt))));

        Map<String, Object> body = JsonUtil.obj(
                "systemInstruction", JsonUtil.obj("parts", List.of(JsonUtil.obj("text", systemPrompt))),
                "contents", contents,
                "generationConfig", JsonUtil.obj("temperature", 0.3, "maxOutputTokens", 900)
        );

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(25))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JsonUtil.stringify(body)))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            return Optional.empty();
        }
        Map<String, Object> json = JsonUtil.parseObject(resp.body());
        List<Object> candidates = JsonUtil.listVal(json, "candidates");
        if (candidates.isEmpty()) return Optional.empty();
        Map<String, Object> first = (Map<String, Object>) candidates.get(0);
        Map<String, Object> content = JsonUtil.mapVal(first, "content");
        List<Object> parts = JsonUtil.listVal(content, "parts");
        if (parts.isEmpty()) return Optional.empty();
        Map<String, Object> part0 = (Map<String, Object>) parts.get(0);
        return Optional.ofNullable(JsonUtil.str(part0, "text", null));
    }

    @SuppressWarnings("unchecked")
    private Optional<String> callOpenAiCompatible(LlmConfig c, String systemPrompt, List<Map<String, String>> history, String userPrompt) throws Exception {
        String url = c.baseUrl().replaceAll("/+$", "") + "/chat/completions";
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(JsonUtil.obj("role", "system", "content", systemPrompt));
        if (history != null) {
            for (Map<String, String> turn : history) {
                messages.add(JsonUtil.obj("role", turn.get("role"), "content", turn.get("content")));
            }
        }
        messages.add(JsonUtil.obj("role", "user", "content", userPrompt));

        Map<String, Object> body = JsonUtil.obj(
                "model", c.model(),
                "messages", messages,
                "temperature", 0.3,
                "max_tokens", 900
        );

        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(25))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JsonUtil.stringify(body)));
        if (c.apiKey() != null && !c.apiKey().isBlank()) {
            builder.header("Authorization", "Bearer " + c.apiKey());
        }
        HttpResponse<String> resp = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            return Optional.empty();
        }
        Map<String, Object> json = JsonUtil.parseObject(resp.body());
        List<Object> choices = JsonUtil.listVal(json, "choices");
        if (choices.isEmpty()) return Optional.empty();
        Map<String, Object> first = (Map<String, Object>) choices.get(0);
        Map<String, Object> msg = JsonUtil.mapVal(first, "message");
        return Optional.ofNullable(JsonUtil.str(msg, "content", null));
    }
}
