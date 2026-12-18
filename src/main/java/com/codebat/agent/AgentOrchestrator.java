package com.codebat.agent;

import com.codebat.agent.ToolRegistry.AgentContext;
import com.codebat.agent.ToolRegistry.AgentTool;
import com.codebat.judge.JavaSandboxJudge;
import com.codebat.model.Models.*;
import com.codebat.store.DataStore;
import com.codebat.util.JsonUtil;

import java.time.Instant;
import java.util.*;

/**
 * Multi-agent ReAct orchestrator for CodeBat:
 * - TutorChatAgent: Conversational Java tutor with progressive hints & guardrail policy
 * - CodeReviewerAgent: Complexity, edge-case, and readability feedback on submissions
 * - StudyCoachAgent: Personalized topic mastery & next-problem recommendations
 * - InstructorAuthorAgent: Problem & test-case drafting for instructors
 */
public class AgentOrchestrator {

    private final DataStore store;
    private final JavaSandboxJudge judge;
    private final ToolRegistry registry;
    private final LlmClient llmClient;

    public AgentOrchestrator(DataStore store, JavaSandboxJudge judge, LlmClient llmClient) {
        this.store = store;
        this.judge = judge;
        this.registry = new ToolRegistry();
        this.llmClient = llmClient;
    }

    public ToolRegistry getToolRegistry() {
        return registry;
    }

    public LlmClient getLlmClient() {
        return llmClient;
    }

    public record ChatResult(
            ChatMessage assistantMessage,
            Map<String, Object> optionalDraftProblem
    ) {}

    public ChatResult handleChat(
            String sessionId,
            String userId,
            String problemId,
            String agentMode,
            String userMessage,
            String editorCode,
            boolean assessmentGuardrail
    ) {
        User user = store.getUser(userId);
        Problem problem = (problemId == null || problemId.isBlank()) ? null : store.getProblem(problemId);
        List<Submission> recentSubs = problem == null ? List.of() : store.listSubmissions(user.id(), problem.id());
        Submission latestSub = recentSubs.isEmpty() ? null : recentSubs.get(0);

        String mode = normalizeMode(agentMode, userMessage);
        AgentContext ctx = new AgentContext(store, judge, user, problem, editorCode, latestSub, assessmentGuardrail);

        // Record user turn
        ChatMessage userTurn = new ChatMessage(
                store.nextId("msg"), sessionId, "user", mode,
                userMessage, "user", List.of(), Instant.now().toString()
        );
        store.appendChatMessage(userTurn);

        List<AgentTraceStep> trace = new ArrayList<>();
        Map<String, Object> draftProblem = null;
        String lower = userMessage == null ? "" : userMessage.toLowerCase();

        // Guardrail: prevent full-solution spoiler during active assessment/practice
        if (assessmentGuardrail && isSpoilerRequest(lower)) {
            Map<String, Object> hintObs = invokeTool(trace, 1, "TutorChatAgent",
                    "Learner asked for the complete answer while Assessment Guardrail is ON. Fetch a Level 1 progressive hint instead.",
                    "get_progressive_hint", JsonUtil.obj("level", 1), ctx);
            String reply = "**[AI Tutor — Guardrail Active]**\n\n"
                    + "I can't output the complete final solution while Assessment Guardrail mode is enabled, because solving it step-by-step builds your mastery.\n\n"
                    + "Here is a **Level 1 Concept Hint** to get you moving:\n> " + JsonUtil.str(hintObs, "hint", "")
                    + "\n\nAsk for **Hint Level 2** (approach) or **Run & Explain** if you'd like the next clue!";
            ChatMessage assistant = new ChatMessage(
                    store.nextId("msg"), sessionId, "assistant", mode,
                    reply, llmClient.getConfig().provider(), trace, Instant.now().toString()
            );
            store.appendChatMessage(assistant);
            return new ChatResult(assistant, null);
        }

        // Execute multi-step ReAct tool chain depending on agent mode & user intent
        Map<String, Object> problemObs = Map.of();
        Map<String, Object> codeObs = Map.of();
        Map<String, Object> runObs = Map.of();
        Map<String, Object> hintObs = Map.of();
        Map<String, Object> recObs = Map.of();

        int step = 1;
        if ("INSTRUCTOR".equals(mode)) {
            draftProblem = invokeTool(trace, step++, "InstructorAuthorAgent",
                    "Instructor requested a problem blueprint. Calling draft_problem_blueprint tool.",
                    "draft_problem_blueprint", JsonUtil.obj("prompt", userMessage, "topic", problem != null ? problem.topic() : "Arrays", "difficulty", "EASY"), ctx);
        } else if ("COACH".equals(mode)) {
            recObs = invokeTool(trace, step++, "StudyCoachAgent",
                    "Check learner mastery and find the best next problem.",
                    "recommend_next_problem", JsonUtil.obj(), ctx);
            if (problem != null) {
                codeObs = invokeTool(trace, step++, "StudyCoachAgent",
                        "Inspect current editor progress to tailor study advice.",
                        "inspect_learner_code", JsonUtil.obj(), ctx);
            }
        } else {
            if (problem != null) {
                problemObs = invokeTool(trace, step++, modeName(mode),
                        "Load problem context, method signature, and sample cases.",
                        "get_problem_context", JsonUtil.obj(), ctx);
            }
            if (editorCode != null && !editorCode.isBlank()) {
                codeObs = invokeTool(trace, step++, modeName(mode),
                        "Inspect learner's current Java code for structure, guards, and complexity.",
                        "inspect_learner_code", JsonUtil.obj(), ctx);
            }
            if (shouldRunSandbox(lower, latestSub) && problem != null && editorCode != null && !editorCode.isBlank()) {
                runObs = invokeTool(trace, step++, modeName(mode),
                        "Compile and run visible sample tests in the isolated Java sandbox to ground feedback in real diagnostics.",
                        "run_java_sandbox", JsonUtil.obj(), ctx);
            }
            if (lower.contains("hint") || lower.contains("clue") || lower.contains("stuck") || lower.contains("help")) {
                int lvl = lower.contains("3") || lower.contains("pseudo") ? 3 : (lower.contains("2") || lower.contains("approach") ? 2 : 1);
                hintObs = invokeTool(trace, step++, modeName(mode),
                        "Retrieve progressive hint level " + lvl + " from problem rubric.",
                        "get_progressive_hint", JsonUtil.obj("level", lvl), ctx);
            }
            if (lower.contains("next") || lower.contains("recommend")) {
                recObs = invokeTool(trace, step++, "StudyCoachAgent",
                        "Consult recommender tool for next problem.",
                        "recommend_next_problem", JsonUtil.obj(), ctx);
            }
        }

        String responseText = generateGroundedReply(
                sessionId, mode, userMessage, ctx,
                problemObs, codeObs, runObs, hintObs, recObs, draftProblem
        );

        ChatMessage assistantMsg = new ChatMessage(
                store.nextId("msg"), sessionId, "assistant", mode,
                responseText, llmClient.getConfig().provider(), trace, Instant.now().toString()
        );
        store.appendChatMessage(assistantMsg);
        return new ChatResult(assistantMsg, draftProblem);
    }

    public AiFeedback generateSubmissionFeedback(Submission sub, Problem problem, boolean assessmentGuardrail) {
        Map<String, Object> staticObs = ToolRegistry.analyzeStaticCode(sub.code(), problem);
        String timeEst = JsonUtil.str(staticObs, "estimatedTime", "O(n)");
        String spaceEst = JsonUtil.str(staticObs, "estimatedSpace", "O(1)");

        // Try remote LLM first if configured; otherwise generate rich local structured review
        if (llmClient.isRemoteEnabled()) {
            String sys = "You are CodeBat's Java CodeReviewerAgent. Respond in JSON with keys: "
                    + "category, hintLevel (0-3), confidence (0.0-1.0), explanation, timeComplexity, spaceComplexity, suggestions (array), nextAction. "
                    + (assessmentGuardrail ? "NEVER include a complete final Java solution." : "");
            String userPrompt = "Problem: " + problem.title() + "\nStatus: " + sub.status()
                    + "\nPassed: " + sub.passedCount() + "/" + sub.totalCount()
                    + "\nCompiler: " + sub.compilerOutput()
                    + "\nCode:\n" + redactPii(sub.code());
            Optional<String> remote = llmClient.complete(sys, List.of(), userPrompt);
            if (remote.isPresent()) {
                try {
                    String cleaned = stripJsonFences(remote.get());
                    Map<String, Object> parsed = JsonUtil.parseObject(cleaned);
                    List<String> sugs = new ArrayList<>();
                    for (Object o : JsonUtil.listVal(parsed, "suggestions")) sugs.add(String.valueOf(o));
                    return new AiFeedback(
                            JsonUtil.str(parsed, "category", "CODE_REVIEW"),
                            JsonUtil.intVal(parsed, "hintLevel", 1),
                            JsonUtil.doubleVal(parsed, "confidence", 0.88),
                            JsonUtil.str(parsed, "explanation", "AI review complete."),
                            JsonUtil.str(parsed, "timeComplexity", timeEst),
                            JsonUtil.str(parsed, "spaceComplexity", spaceEst),
                            sugs.isEmpty() ? List.of("Test edge cases such as empty input.") : sugs,
                            JsonUtil.str(parsed, "nextAction", "Review failing test cases and resubmit."),
                            true,
                            llmClient.getConfig().provider()
                    );
                } catch (Exception ignored) {
                    // Fall through to deterministic structured builder if LLM did not emit strict JSON
                }
            }
        }

        return buildLocalSubmissionFeedback(sub, problem, staticObs, timeEst, spaceEst);
    }

    private AiFeedback buildLocalSubmissionFeedback(
            Submission sub, Problem problem, Map<String, Object> staticObs, String timeEst, String spaceEst) {
        List<String> suggestions = new ArrayList<>();
        String category;
        int hintLevel;
        String explanation;
        String nextAction;

        if ("SECURITY_BLOCKED".equals(sub.status())) {
            category = "SECURITY_POLICY";
            hintLevel = 0;
            explanation = "Your submission triggered the CodeBat sandbox policy: " + sub.compilerOutput();
            suggestions.add("Solve the problem using pure Java collections and standard algorithms in java.util.*.");
            nextAction = "Remove restricted APIs and re-run visible tests.";
        } else if ("COMPILE_ERROR".equals(sub.status())) {
            category = "COMPILER_HELP";
            hintLevel = 1;
            explanation = explainCompilerError(sub.compilerOutput());
            suggestions.add("Check method signature: `" + problem.methodSignature() + "`.");
            suggestions.add("Verify matching braces `{}` and semicolons `;`.");
            nextAction = "Fix the reported syntax or symbol error and click Run Sample Tests.";
        } else if ("TIMEOUT".equals(sub.status())) {
            category = "COMPLEXITY";
            hintLevel = 2;
            explanation = "Execution exceeded the 4-second sandbox limit. This usually indicates an infinite loop (`while` condition never becomes false) or excessive recursion.";
            suggestions.add("Verify loop variables advance toward termination on every iteration.");
            suggestions.add("Check base cases before recursive calls.");
            nextAction = "Trace a small input by hand to verify loop termination.";
        } else if ("PASSED".equals(sub.status())) {
            category = "CODE_REVIEW";
            hintLevel = 0;
            boolean nested = JsonUtil.boolVal(staticObs, "nestedLoops", false);
            explanation = "All " + sub.totalCount() + " visible and hidden tests passed! Estimated complexity is "
                    + timeEst + " time and " + spaceEst + " space."
                    + (nested ? " Note: nested loops were detected — check if a HashMap or two-pointer pass can reduce this to O(n)." : "");
            if (!JsonUtil.boolVal(staticObs, "hasNullOrEmptyGuard", false)) {
                suggestions.add("Great pass! Adding an explicit null/empty check at the top improves defensive readability.");
            } else {
                suggestions.add("Clean edge-case guards and solid Java structure.");
            }
            suggestions.add("Consider reviewing variable names and asking Study Coach for your next recommended challenge.");
            nextAction = "Try the next recommended problem in your topic track!";
        } else {
            category = "HINT";
            hintLevel = 1;
            long hiddenFails = sub.results().stream().filter(r -> r.hidden() && !r.passed()).count();
            Optional<TestResult> firstFail = sub.results().stream().filter(r -> !r.passed()).findFirst();
            StringBuilder exp = new StringBuilder();
            exp.append(sub.passedCount()).append(" of ").append(sub.totalCount()).append(" tests passed. ");
            if (firstFail.isPresent()) {
                TestResult f = firstFail.get();
                if (f.hidden()) {
                    exp.append("A hidden edge-case test failed (").append(f.label()).append("). ");
                } else {
                    exp.append("Sample test '").append(f.label()).append("' expected `")
                       .append(f.expected()).append("` but got `").append(f.actual()).append("`. ");
                }
            }
            if (hiddenFails > 0 && !problem.hints().isEmpty()) {
                exp.append("Concept clue: ").append(problem.hints().get(0));
            }
            explanation = exp.toString();
            if (!JsonUtil.boolVal(staticObs, "hasNullOrEmptyGuard", false)) {
                suggestions.add("Check edge cases: empty arrays/strings, single elements, or negative numbers.");
            }
            if (!problem.hints().isEmpty()) {
                suggestions.add("Hint: " + problem.hints().get(0));
            }
            nextAction = "Inspect the failing test case and ask the AI Tutor Chatbot for a Level 2 hint if needed.";
        }

        return new AiFeedback(
                category, hintLevel, 0.91, explanation,
                timeEst, spaceEst, suggestions, nextAction,
                true, llmClient.getConfig().provider()
        );
    }

    private String generateGroundedReply(
            String sessionId,
            String mode,
            String userMessage,
            AgentContext ctx,
            Map<String, Object> problemObs,
            Map<String, Object> codeObs,
            Map<String, Object> runObs,
            Map<String, Object> hintObs,
            Map<String, Object> recObs,
            Map<String, Object> draftProblem
    ) {
        if (llmClient.isRemoteEnabled()) {
            List<Map<String, String>> history = new ArrayList<>();
            List<ChatMessage> past = store.getChatHistory(sessionId);
            int start = Math.max(0, past.size() - 7);
            for (int i = start; i < past.size() - 1; i++) {
                history.add(Map.of("role", past.get(i).role(), "content", past.get(i).content()));
            }
            String sys = buildSystemPrompt(mode, ctx.assessmentGuardrail());
            String groundedContext = "Tool observations:\n"
                    + "Problem: " + JsonUtil.stringify(problemObs) + "\n"
                    + "StaticCode: " + JsonUtil.stringify(codeObs) + "\n"
                    + "SandboxRun: " + JsonUtil.stringify(runObs) + "\n"
                    + "Hint: " + JsonUtil.stringify(hintObs) + "\n"
                    + "Recommendation: " + JsonUtil.stringify(recObs) + "\n"
                    + "DraftProblem: " + JsonUtil.stringify(draftProblem) + "\n"
                    + "User editor code:\n" + redactPii(ctx.editorCode());
            Optional<String> remote = llmClient.complete(sys, history, userMessage + "\n\n[Grounded Workspace Context]\n" + groundedContext);
            if (remote.isPresent()) {
                return "**[AI " + modeName(mode) + " • " + llmClient.getConfig().provider() + "]**\n\n" + remote.get().trim();
            }
        }

        // Local deterministic grounded agent response
        StringBuilder sb = new StringBuilder();
        sb.append("**[AI ").append(modeName(mode)).append(" • Local Agent]**\n\n");

        if ("INSTRUCTOR".equals(mode) && draftProblem != null) {
            sb.append("I drafted a new Java problem blueprint for your review (not yet published — review and approve it in **Instructor Studio**):\n\n");
            sb.append("- **Title:** ").append(JsonUtil.str(draftProblem, "title", "")).append("\n");
            sb.append("- **Difficulty:** ").append(JsonUtil.str(draftProblem, "difficulty", "")).append(" | **Topic:** ").append(JsonUtil.str(draftProblem, "topic", "")).append("\n");
            sb.append("- **Signature:** `").append(JsonUtil.str(draftProblem, "methodSignature", "")).append("`\n");
            sb.append("- **Description:** ").append(JsonUtil.str(draftProblem, "description", "")).append("\n");
            sb.append("\nI've populated the **Instructor Studio** draft form so you can edit test cases and click **Approve & Publish**.");
            return sb.toString();
        }

        if ("COACH".equals(mode) || !recObs.isEmpty()) {
            if (JsonUtil.boolVal(recObs, "found", false)) {
                sb.append("Based on your progress (**").append(JsonUtil.intVal(recObs, "solvedCount", 0))
                  .append("/").append(JsonUtil.intVal(recObs, "totalProblems", 0))
                  .append("** solved, ").append(ctx.user().streakDays()).append("-day streak), here is your next best challenge:\n\n");
                sb.append("- **Next Problem:** ").append(JsonUtil.str(recObs, "title", ""))
                  .append(" (`").append(JsonUtil.str(recObs, "difficulty", "")).append("`, ")
                  .append(JsonUtil.str(recObs, "topic", "")).append(")\n");
            }
            if (!codeObs.isEmpty()) {
                sb.append("- **Current Workspace Check:** Estimated ")
                  .append(JsonUtil.str(codeObs, "estimatedTime", "O(n)"))
                  .append(" time / ").append(JsonUtil.str(codeObs, "estimatedSpace", "O(1)")).append(" space.\n");
            }
            sb.append("\nTip: Focus on identifying edge cases (empty inputs, duplicates, negative numbers) before writing loops.");
            return sb.toString();
        }

        if (!runObs.isEmpty() && JsonUtil.boolVal(runObs, "ran", false)) {
            String status = JsonUtil.str(runObs, "status", "");
            int passed = JsonUtil.intVal(runObs, "passed", 0);
            int total = JsonUtil.intVal(runObs, "total", 0);
            String compilerOut = JsonUtil.str(runObs, "compilerOutput", "");
            if ("COMPILE_ERROR".equals(status)) {
                sb.append("I ran your code in the Java sandbox and found a **compilation error**:\n\n");
                sb.append(explainCompilerError(compilerOut)).append("\n\n");
                sb.append("```text\n").append(firstLines(compilerOut, 6)).append("\n```\n");
                return sb.toString();
            }
            sb.append("Sandbox run result: **").append(passed).append("/").append(total).append(" visible sample tests passed** (`").append(status).append("`).\n\n");
            List<Object> fails = JsonUtil.listVal(runObs, "failures");
            if (!fails.isEmpty()) {
                sb.append("**Failing cases:**\n");
                for (Object f : fails) sb.append("- ").append(f).append("\n");
                sb.append("\n");
            }
        }

        if (!hintObs.isEmpty()) {
            int lvl = JsonUtil.intVal(hintObs, "level", 1);
            sb.append("**Progressive Hint (Level ").append(lvl).append("/3):**\n> ")
              .append(JsonUtil.str(hintObs, "hint", "")).append("\n\n");
        }

        if ("REVIEWER".equals(mode) || userMessage.toLowerCase().contains("complex") || userMessage.toLowerCase().contains("review")) {
            if (!codeObs.isEmpty()) {
                sb.append("**Code & Complexity Review:**\n");
                sb.append("- **Estimated Time:** `").append(JsonUtil.str(codeObs, "estimatedTime", "O(n)")).append("`\n");
                sb.append("- **Estimated Space:** `").append(JsonUtil.str(codeObs, "estimatedSpace", "O(1)")).append("`\n");
                for (Object o : JsonUtil.listVal(codeObs, "observations")) {
                    sb.append("- ").append(o).append("\n");
                }
                sb.append("\n");
            }
        }

        if (hintObs.isEmpty() && runObs.isEmpty() && !"REVIEWER".equals(mode)) {
            sb.append(answerGeneralQuestion(userMessage, ctx.problem(), codeObs));
        } else if (ctx.problem() != null && hintObs.isEmpty()) {
            sb.append("If you'd like a step-by-step nudge on **").append(ctx.problem().title())
              .append("**, click **Hint Level 1** or ask me to explain any failing test case!");
        }

        return sb.toString().trim();
    }

    private String answerGeneralQuestion(String question, Problem problem, Map<String, Object> codeObs) {
        String q = question == null ? "" : question.toLowerCase();
        if (q.contains("hashmap") || q.contains("map")) {
            return "In Java, `HashMap<K, V>` provides **O(1) average time** for `put`, `get`, and `containsKey`. "
                    + "It is ideal when you need to remember previously seen values or frequencies (e.g., complements in Two Sum or grouping anagrams).";
        }
        if (q.contains("stack") || q.contains("deque")) {
            return "For LIFO stack problems in modern Java, prefer `Deque<Character> stack = new ArrayDeque<>();` over legacy `Stack<>` "
                    + "(because `ArrayDeque` avoids unnecessary `Vector` synchronization overhead).";
        }
        if (q.contains("time") || q.contains("big o") || q.contains("complexity")) {
            return "To estimate Big-O time complexity: a single pass over `n` elements is `O(n)`, binary search is `O(log n)`, sorting is `O(n log n)`, "
                    + "and nested loops over the same array are typically `O(n^2)`.";
        }
        if (problem != null) {
            String extra = "";
            if (!codeObs.isEmpty() && JsonUtil.boolVal(codeObs, "isStubOnly", false)) {
                extra = "\n\nI see you're still on the starter template — start by checking edge cases, then ask for **Hint Level 1** whenever you're ready.";
            }
            return "I'm ready to help with **" + problem.title() + "** (`" + problem.topic() + "`, `" + problem.difficulty() + "`). "
                    + "Your target signature is `" + problem.methodSignature() + "`." + extra;
        }
        return "Hello! I'm the **CodeBat Multi-Agent Java Chatbot**. Select any coding problem or ask me about Java data structures, compiler errors, Big-O complexity, or problem hints!";
    }

    private Map<String, Object> invokeTool(
            List<AgentTraceStep> trace, int step, String agentName,
            String thought, String toolName, Map<String, Object> args, AgentContext ctx) {
        AgentTool tool = registry.get(toolName);
        if (tool == null) {
            trace.add(new AgentTraceStep(step, agentName, thought, toolName, JsonUtil.stringify(args), "Tool not found"));
            return Map.of();
        }
        Map<String, Object> obs = tool.execute(args, ctx);
        trace.add(new AgentTraceStep(step, agentName, thought, toolName, JsonUtil.stringify(args), truncate(JsonUtil.stringify(obs), 280)));
        return obs;
    }

    private static String normalizeMode(String agentMode, String msg) {
        if (agentMode != null && !agentMode.isBlank() && !"AUTO".equalsIgnoreCase(agentMode)) {
            return agentMode.trim().toUpperCase();
        }
        String q = msg == null ? "" : msg.toLowerCase();
        if (q.contains("draft problem") || q.contains("create problem")) return "INSTRUCTOR";
        if (q.contains("recommend") || q.contains("study plan") || q.contains("next problem")) return "COACH";
        if (q.contains("review") || q.contains("complexity") || q.contains("big o")) return "REVIEWER";
        return "TUTOR";
    }

    private static String modeName(String mode) {
        return switch (mode) {
            case "REVIEWER" -> "CodeReviewerAgent";
            case "COACH" -> "StudyCoachAgent";
            case "INSTRUCTOR" -> "InstructorAuthorAgent";
            default -> "TutorChatAgent";
        };
    }

    private static boolean shouldRunSandbox(String lower, Submission latest) {
        return lower.contains("run") || lower.contains("test") || lower.contains("error")
                || lower.contains("compile") || lower.contains("fail") || lower.contains("why")
                || latest == null;
    }

    private static boolean isSpoilerRequest(String lower) {
        return (lower.contains("full solution") || lower.contains("complete solution")
                || lower.contains("give me the answer") || lower.contains("write the whole code")
                || lower.contains("solve it for me") || lower.contains("final code"));
    }

    private static String explainCompilerError(String compilerOutput) {
        if (compilerOutput == null || compilerOutput.isBlank()) {
            return "Compilation failed. Check syntax, braces, and method signature.";
        }
        String low = compilerOutput.toLowerCase();
        if (low.contains("missing return statement")) {
            return "Java detected a **missing return statement**: every code path in a non-void method (including `else` branches or after loops) must return a value.";
        }
        if (low.contains("cannot find symbol")) {
            return "Java reported **cannot find symbol**: a variable, method, or class name is misspelled, out of scope, or missing an import.";
        }
        if (low.contains("incompatible types")) {
            return "Java reported **incompatible types**: the expression type doesn't match the variable or return type declared in the signature.";
        }
        if (low.contains("';' expected")) {
            return "Java reported a missing semicolon `;` on or just above the indicated line.";
        }
        return "The Java compiler reported a syntax or type issue. Inspect the line number in the compiler output below.";
    }

    private static String buildSystemPrompt(String mode, boolean guardrail) {
        String base = switch (mode) {
            case "REVIEWER" -> "You are CodeBat's CodeReviewerAgent. Analyze time/space complexity, edge cases, and Java readability concisely.";
            case "COACH" -> "You are CodeBat's StudyCoachAgent. Encourage the learner, explain topic mastery gaps, and recommend the next problem.";
            case "INSTRUCTOR" -> "You are CodeBat's InstructorAuthorAgent. Help the instructor refine problem statements, rubrics, and edge-case tests.";
            default -> "You are CodeBat's TutorChatAgent, a helpful Java programming mentor.";
        };
        return base + (guardrail ? " GUARDRAIL: Never give away the complete final Java code solution; give progressive hints and explanations only." : "");
    }

    private static String redactPii(String text) {
        if (text == null) return "";
        return text.replaceAll("[\\w.+-]+@[\\w-]+\\.[\\w.-]+", "[REDACTED_EMAIL]");
    }

    private static String stripJsonFences(String raw) {
        String s = raw.trim();
        if (s.startsWith("```")) {
            s = s.replaceFirst("^```[a-zA-Z]*\\R?", "");
            s = s.replaceFirst("\\R?```$", "");
        }
        return s.trim();
    }

    private static String firstLines(String s, int maxLines) {
        String[] lines = s.split("\\R");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(maxLines, lines.length); i++) {
            sb.append(lines[i]).append('\n');
        }
        return sb.toString().trim();
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }
}
