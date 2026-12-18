package com.codebat.server;

import com.codebat.agent.AgentOrchestrator;
import com.codebat.agent.AgentOrchestrator.ChatResult;
import com.codebat.judge.JavaSandboxJudge;
import com.codebat.model.Models.*;
import com.codebat.store.DataStore;
import com.codebat.util.JsonUtil;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Executors;

/**
 * Embedded JDK HttpServer serving the browser SPA and CodeBat REST APIs.
 */
public class CodeBatServer {

    private final String host;
    private final int port;
    private final Path webRoot;
    private final DataStore store;
    private final JavaSandboxJudge judge;
    private final AgentOrchestrator orchestrator;
    private HttpServer server;

    public CodeBatServer(String host, int port, Path webRoot, DataStore store, JavaSandboxJudge judge, AgentOrchestrator orchestrator) {
        this.host = (host == null || host.isBlank()) ? "127.0.0.1" : host.trim();
        this.port = port;
        this.webRoot = webRoot.toAbsolutePath().normalize();
        this.store = store;
        this.judge = judge;
        this.orchestrator = orchestrator;
    }

    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(host, port), 0);
        server.createContext("/api/", this::handleApi);
        server.createContext("/", this::handleStatic);
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.start();
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return server != null ? server.getAddress().getPort() : port;
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private void handleStatic(HttpExchange ex) throws IOException {
        if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
            sendCorsEmpty(ex);
            return;
        }
        String rawPath = ex.getRequestURI().getPath();
        if (rawPath == null || "/".equals(rawPath)) {
            rawPath = "/index.html";
        }
        String rel = rawPath.replaceFirst("^/+", "");
        Path resolved = webRoot.resolve(rel).normalize();
        if (!resolved.startsWith(webRoot) || !Files.isRegularFile(resolved)) {
            resolved = webRoot.resolve("index.html");
            if (!Files.isRegularFile(resolved)) {
                sendText(ex, 404, "text/plain; charset=utf-8", "Frontend files not found.");
                return;
            }
        }
        byte[] bytes = Files.readAllBytes(resolved);
        ex.getResponseHeaders().set("Content-Type", contentType(resolved.getFileName().toString()));
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private void handleApi(HttpExchange ex) throws IOException {
        if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
            sendCorsEmpty(ex);
            return;
        }
        String method = ex.getRequestMethod().toUpperCase();
        String path = ex.getRequestURI().getPath();
        Map<String, String> query = parseQuery(ex.getRequestURI().getRawQuery());

        try {
            if ("GET".equals(method) && "/api/health".equals(path)) {
                sendJson(ex, 200, JsonUtil.obj(
                        "status", "ok",
                        "javaVersion", System.getProperty("java.version"),
                        "llm", orchestrator.getLlmClient().getConfig().toPublicMap(),
                        "tools", orchestrator.getToolRegistry().describeTools()
                ));
                return;
            }

            if ("GET".equals(method) && "/api/auth/users".equals(path)) {
                sendJson(ex, 200, JsonUtil.obj("users", store.listUsers().stream().map(User::toMap).toList()));
                return;
            }

            if ("POST".equals(method) && "/api/auth/login".equals(path)) {
                Map<String, Object> body = readJsonBody(ex);
                String username = JsonUtil.str(body, "username", "alex");
                User u = store.findByUsername(username);
                if (u == null) {
                    sendJson(ex, 404, JsonUtil.obj("error", "User not found: " + username));
                    return;
                }
                sendJson(ex, 200, JsonUtil.obj("user", u.toMap()));
                return;
            }

            if ("POST".equals(method) && "/api/auth/register".equals(path)) {
                Map<String, Object> body = readJsonBody(ex);
                String username = JsonUtil.str(body, "username", "");
                if (username.isBlank()) {
                    sendJson(ex, 400, JsonUtil.obj("error", "Username is required."));
                    return;
                }
                User u = store.registerUser(username, JsonUtil.str(body, "displayName", username), JsonUtil.str(body, "role", "LEARNER"));
                sendJson(ex, 201, JsonUtil.obj("user", u.toMap()));
                return;
            }

            if ("GET".equals(method) && "/api/problems".equals(path)) {
                User user = store.getUser(query.getOrDefault("userId", "u-learner"));
                boolean includeUnapproved = "INSTRUCTOR".equals(user.role()) || "ADMIN".equals(user.role());
                List<Problem> list = store.listProblems(
                        query.get("topic"),
                        query.get("difficulty"),
                        query.get("search"),
                        includeUnapproved
                );
                List<Map<String, Object>> out = list.stream()
                        .map(p -> p.toSummaryMap(user.solvedProblemIds().contains(p.id()), user.savedProblemIds().contains(p.id())))
                        .toList();
                sendJson(ex, 200, JsonUtil.obj("problems", out));
                return;
            }

            if (path.startsWith("/api/problems/")) {
                String tail = path.substring("/api/problems/".length());
                if ("POST".equals(method) && tail.endsWith("/save")) {
                    String pid = tail.substring(0, tail.length() - "/save".length());
                    Map<String, Object> body = readJsonBody(ex);
                    User updated = store.toggleSavedProblem(JsonUtil.str(body, "userId", "u-learner"), pid);
                    sendJson(ex, 200, JsonUtil.obj("user", updated.toMap()));
                    return;
                }
                if ("GET".equals(method) && !tail.contains("/")) {
                    Problem p = store.getProblem(tail);
                    if (p == null) {
                        sendJson(ex, 404, JsonUtil.obj("error", "Problem not found."));
                        return;
                    }
                    User user = store.getUser(query.getOrDefault("userId", "u-learner"));
                    boolean isStaff = "INSTRUCTOR".equals(user.role()) || "ADMIN".equals(user.role());
                    sendJson(ex, 200, JsonUtil.obj("problem", p.toDetailMap(
                            user.solvedProblemIds().contains(p.id()),
                            user.savedProblemIds().contains(p.id()),
                            isStaff
                    )));
                    return;
                }
            }

            if ("POST".equals(method) && "/api/submissions".equals(path)) {
                Map<String, Object> body = readJsonBody(ex);
                String userId = JsonUtil.str(body, "userId", "u-learner");
                String problemId = JsonUtil.str(body, "problemId", "");
                String code = JsonUtil.str(body, "code", "");
                boolean runHidden = JsonUtil.boolVal(body, "runHidden", true);

                Problem p = store.getProblem(problemId);
                if (p == null) {
                    sendJson(ex, 404, JsonUtil.obj("error", "Problem not found."));
                    return;
                }
                String subId = store.nextId(runHidden ? "sub" : "run");
                Submission sub = judge.evaluate(subId, userId, p, code, runHidden);
                if (runHidden) {
                    store.recordSubmission(sub);
                }
                if ("SECURITY_BLOCKED".equals(sub.status())) {
                    store.addAudit(store.getUser(userId).username(), "SANDBOX_SECURITY_BLOCK", problemId);
                }
                sendJson(ex, 200, JsonUtil.obj("submission", sub.toMap()));
                return;
            }

            if ("GET".equals(method) && "/api/submissions".equals(path)) {
                List<Submission> list = store.listSubmissions(query.get("userId"), query.get("problemId"));
                sendJson(ex, 200, JsonUtil.obj("submissions", list.stream().limit(25).map(Submission::toMap).toList()));
                return;
            }

            if (path.startsWith("/api/submissions/")) {
                String tail = path.substring("/api/submissions/".length());
                if ("POST".equals(method) && tail.endsWith("/feedback")) {
                    String sid = tail.substring(0, tail.length() - "/feedback".length());
                    Submission sub = store.getSubmission(sid);
                    if (sub == null) {
                        sendJson(ex, 404, JsonUtil.obj("error", "Submission not found."));
                        return;
                    }
                    Problem p = store.getProblem(sub.problemId());
                    Map<String, Object> body = readJsonBody(ex);
                    boolean guardrail = JsonUtil.boolVal(body, "assessmentGuardrail", true);
                    AiFeedback feedback = orchestrator.generateSubmissionFeedback(sub, p, guardrail);
                    Submission updated = store.attachFeedback(sid, feedback);
                    sendJson(ex, 200, JsonUtil.obj("submission", updated.toMap(), "feedback", feedback.toMap()));
                    return;
                }
                if ("GET".equals(method) && !tail.contains("/")) {
                    Submission sub = store.getSubmission(tail);
                    if (sub == null) {
                        sendJson(ex, 404, JsonUtil.obj("error", "Submission not found."));
                        return;
                    }
                    sendJson(ex, 200, JsonUtil.obj("submission", sub.toMap()));
                    return;
                }
            }

            if ("POST".equals(method) && "/api/chat".equals(path)) {
                Map<String, Object> body = readJsonBody(ex);
                String sessionId = JsonUtil.str(body, "sessionId", "default-session");
                String userId = JsonUtil.str(body, "userId", "u-learner");
                String problemId = JsonUtil.str(body, "problemId", "");
                String agentMode = JsonUtil.str(body, "agentMode", "AUTO");
                String message = JsonUtil.str(body, "message", "");
                String editorCode = JsonUtil.str(body, "editorCode", "");
                boolean guardrail = JsonUtil.boolVal(body, "assessmentGuardrail", true);

                if (message.isBlank()) {
                    sendJson(ex, 400, JsonUtil.obj("error", "Message cannot be empty."));
                    return;
                }
                ChatResult result = orchestrator.handleChat(sessionId, userId, problemId, agentMode, message, editorCode, guardrail);
                sendJson(ex, 200, JsonUtil.obj(
                        "message", result.assistantMessage().toMap(),
                        "draftProblem", result.optionalDraftProblem()
                ));
                return;
            }

            if ("GET".equals(method) && "/api/chat/history".equals(path)) {
                String sessionId = query.getOrDefault("sessionId", "default-session");
                List<Map<String, Object>> msgs = store.getChatHistory(sessionId).stream().map(ChatMessage::toMap).toList();
                sendJson(ex, 200, JsonUtil.obj("messages", msgs));
                return;
            }

            if ("POST".equals(method) && "/api/chat/clear".equals(path)) {
                Map<String, Object> body = readJsonBody(ex);
                store.clearChatSession(JsonUtil.str(body, "sessionId", "default-session"));
                sendJson(ex, 200, JsonUtil.obj("cleared", true));
                return;
            }

            if ("POST".equals(method) && "/api/instructor/problems".equals(path)) {
                Map<String, Object> body = readJsonBody(ex);
                User user = store.getUser(JsonUtil.str(body, "userId", "u-learner"));
                if (!"INSTRUCTOR".equals(user.role()) && !"ADMIN".equals(user.role())) {
                    sendJson(ex, 403, JsonUtil.obj("error", "Instructor role required to publish problems."));
                    return;
                }
                Problem created = buildProblemFromPayload(body, user.username());
                store.saveProblem(created, user.username());
                sendJson(ex, 201, JsonUtil.obj("problem", created.toDetailMap(false, false, true)));
                return;
            }

            if ("POST".equals(method) && "/api/instructor/draft-ai".equals(path)) {
                Map<String, Object> body = readJsonBody(ex);
                String topic = JsonUtil.str(body, "topic", "Arrays");
                String difficulty = JsonUtil.str(body, "difficulty", "EASY");
                String prompt = JsonUtil.str(body, "prompt", "draft a practice problem");
                Map<String, Object> draft = orchestrator.getToolRegistry().get("draft_problem_blueprint")
                        .execute(JsonUtil.obj("topic", topic, "difficulty", difficulty, "prompt", prompt),
                                new com.codebat.agent.ToolRegistry.AgentContext(store, judge, store.getUser("u-instructor"), null, "", null, false));
                sendJson(ex, 200, JsonUtil.obj("draft", draft));
                return;
            }

            if ("GET".equals(method) && "/api/analytics/progress".equals(path)) {
                String userId = query.getOrDefault("userId", "u-learner");
                sendJson(ex, 200, store.buildLearnerAnalytics(userId));
                return;
            }

            if ("GET".equals(method) && "/api/instructor/analytics".equals(path)) {
                sendJson(ex, 200, store.buildInstructorAnalytics());
                return;
            }

            if ("GET".equals(method) && "/api/agent/config".equals(path)) {
                sendJson(ex, 200, JsonUtil.obj(
                        "config", orchestrator.getLlmClient().getConfig().toPublicMap(),
                        "tools", orchestrator.getToolRegistry().describeTools()
                ));
                return;
            }

            if ("POST".equals(method) && "/api/agent/config".equals(path)) {
                Map<String, Object> body = readJsonBody(ex);
                orchestrator.getLlmClient().updateConfig(
                        JsonUtil.str(body, "provider", "LOCAL"),
                        JsonUtil.str(body, "apiKey", ""),
                        JsonUtil.str(body, "model", ""),
                        JsonUtil.str(body, "baseUrl", "")
                );
                sendJson(ex, 200, JsonUtil.obj("config", orchestrator.getLlmClient().getConfig().toPublicMap()));
                return;
            }

            sendJson(ex, 404, JsonUtil.obj("error", "Unknown API route: " + method + " " + path));
        } catch (IllegalArgumentException badReq) {
            sendJson(ex, 400, JsonUtil.obj("error", badReq.getMessage()));
        } catch (Exception e) {
            sendJson(ex, 500, JsonUtil.obj("error", "Server error: " + e.getMessage()));
        }
    }

    @SuppressWarnings("unchecked")
    private Problem buildProblemFromPayload(Map<String, Object> body, String actor) {
        String id = JsonUtil.str(body, "id", "");
        if (id.isBlank()) {
            id = store.nextId("p");
        }
        String title = JsonUtil.str(body, "title", "Untitled Problem");
        String difficulty = JsonUtil.str(body, "difficulty", "EASY").toUpperCase();
        String topic = JsonUtil.str(body, "topic", "Arrays");
        String description = JsonUtil.str(body, "description", "");
        String starterCode = JsonUtil.str(body, "starterCode", "");
        String methodSignature = JsonUtil.str(body, "methodSignature", "");
        List<String> hints = new ArrayList<>();
        for (Object h : JsonUtil.listVal(body, "hints")) hints.add(String.valueOf(h));
        if (hints.isEmpty()) hints.add("Break the problem into input edge cases and core logic.");

        List<String> tags = new ArrayList<>();
        for (Object t : JsonUtil.listVal(body, "tags")) tags.add(String.valueOf(t));
        if (tags.isEmpty()) tags.add(topic.toLowerCase());

        List<TestCase> tcs = new ArrayList<>();
        int idx = 1;
        for (Object tcObj : JsonUtil.listVal(body, "testCases")) {
            Map<String, Object> tc = (Map<String, Object>) tcObj;
            tcs.add(new TestCase(
                    JsonUtil.str(tc, "id", "tc-" + idx++),
                    JsonUtil.str(tc, "label", "Case " + idx),
                    JsonUtil.str(tc, "javaAssertionExpression", ""),
                    JsonUtil.str(tc, "expectedOutput", ""),
                    JsonUtil.str(tc, "formatter", "SCALAR"),
                    JsonUtil.boolVal(tc, "hidden", false)
            ));
        }
        if (tcs.isEmpty()) {
            throw new IllegalArgumentException("At least one test case is required.");
        }
        return new Problem(id, title, difficulty, topic, description, starterCode, methodSignature, hints, tags, tcs, true, actor);
    }

    private static Map<String, Object> readJsonBody(HttpExchange ex) throws IOException {
        try (InputStream is = ex.getRequestBody()) {
            String raw = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            if (raw.isBlank()) return Map.of();
            return JsonUtil.parseObject(raw);
        }
    }

    private static void sendJson(HttpExchange ex, int status, Object payload) throws IOException {
        byte[] bytes = JsonUtil.stringify(payload).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
        ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static void sendText(HttpExchange ex, int status, String contentType, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static void sendCorsEmpty(HttpExchange ex) throws IOException {
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
        ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        ex.sendResponseHeaders(204, -1);
    }

    private static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> map = new LinkedHashMap<>();
        if (rawQuery == null || rawQuery.isBlank()) return map;
        for (String pair : rawQuery.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String k = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
                String v = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                map.put(k, v);
            }
        }
        return map;
    }

    private static String contentType(String filename) {
        String low = filename.toLowerCase();
        if (low.endsWith(".html")) return "text/html; charset=utf-8";
        if (low.endsWith(".css")) return "text/css; charset=utf-8";
        if (low.endsWith(".js")) return "application/javascript; charset=utf-8";
        if (low.endsWith(".json")) return "application/json; charset=utf-8";
        if (low.endsWith(".svg")) return "image/svg+xml";
        return "application/octet-stream";
    }
}
