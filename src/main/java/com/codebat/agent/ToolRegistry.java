package com.codebat.agent;

import com.codebat.judge.JavaSandboxJudge;
import com.codebat.model.Models.*;
import com.codebat.store.DataStore;
import com.codebat.util.JsonUtil;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tool definitions and registry used by CodeBat's ReAct AI Agents.
 */
public class ToolRegistry {

    public record AgentContext(
            DataStore store,
            JavaSandboxJudge judge,
            User user,
            Problem problem,
            String editorCode,
            Submission latestSubmission,
            boolean assessmentGuardrail
    ) {}

    public interface AgentTool {
        String name();
        String description();
        Map<String, Object> execute(Map<String, Object> args, AgentContext ctx);
    }

    private final Map<String, AgentTool> tools = new LinkedHashMap<>();

    public ToolRegistry() {
        registerDefaults();
    }

    public void register(AgentTool tool) {
        tools.put(tool.name(), tool);
    }

    public AgentTool get(String name) {
        return tools.get(name);
    }

    public List<Map<String, Object>> describeTools() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (AgentTool t : tools.values()) {
            list.add(JsonUtil.obj("name", t.name(), "description", t.description()));
        }
        return list;
    }

    private void registerDefaults() {
        register(new AgentTool() {
            @Override public String name() { return "get_problem_context"; }
            @Override public String description() { return "Reads the active Java problem statement, method signature, and sample test cases."; }
            @Override public Map<String, Object> execute(Map<String, Object> args, AgentContext ctx) {
                if (ctx.problem() == null) {
                    return JsonUtil.obj("available", false, "message", "No problem selected in workspace.");
                }
                Problem p = ctx.problem();
                List<String> visibleSamples = p.testCases().stream()
                        .filter(tc -> !tc.hidden())
                        .map(tc -> tc.label() + ": " + tc.javaAssertionExpression() + " -> " + tc.expectedOutput())
                        .toList();
                return JsonUtil.obj(
                        "available", true,
                        "id", p.id(),
                        "title", p.title(),
                        "difficulty", p.difficulty(),
                        "topic", p.topic(),
                        "signature", p.methodSignature(),
                        "samples", visibleSamples
                );
            }
        });

        register(new AgentTool() {
            @Override public String name() { return "inspect_learner_code"; }
            @Override public Map<String, Object> execute(Map<String, Object> args, AgentContext ctx) {
                String code = ctx.editorCode() == null ? "" : ctx.editorCode();
                return analyzeStaticCode(code, ctx.problem());
            }
            @Override public String description() { return "Performs static analysis on the learner's Java code: loop nesting, data structures, null/empty guards, and complexity estimate."; }
        });

        register(new AgentTool() {
            @Override public String name() { return "run_java_sandbox"; }
            @Override public String description() { return "Compiles and executes the current editor code in the isolated Java sandbox against visible test cases."; }
            @Override public Map<String, Object> execute(Map<String, Object> args, AgentContext ctx) {
                if (ctx.problem() == null || ctx.editorCode() == null || ctx.editorCode().isBlank()) {
                    return JsonUtil.obj("ran", false, "message", "Problem or editor code is missing.");
                }
                Submission sub = ctx.judge().evaluate("probe-" + System.currentTimeMillis(),
                        ctx.user().id(), ctx.problem(), ctx.editorCode(), false);
                List<String> failedLabels = sub.results().stream()
                        .filter(r -> !r.passed())
                        .map(r -> r.label() + " (expected " + r.expected() + ", got " + r.actual() + ")")
                        .toList();
                return JsonUtil.obj(
                        "ran", true,
                        "status", sub.status(),
                        "passed", sub.passedCount(),
                        "total", sub.totalCount(),
                        "compilerOutput", sub.compilerOutput(),
                        "failures", failedLabels
                );
            }
        });

        register(new AgentTool() {
            @Override public String name() { return "get_progressive_hint"; }
            @Override public String description() { return "Returns a Level 1 (concept), Level 2 (approach), or Level 3 (pseudocode) hint without spoiling the full solution."; }
            @Override public Map<String, Object> execute(Map<String, Object> args, AgentContext ctx) {
                if (ctx.problem() == null || ctx.problem().hints().isEmpty()) {
                    return JsonUtil.obj("hint", "Break the problem into input validation, core loop/data structure, and return value.");
                }
                int level = Math.max(1, Math.min(3, JsonUtil.intVal(args, "level", 1)));
                List<String> hints = ctx.problem().hints();
                int idx = Math.min(level - 1, hints.size() - 1);
                return JsonUtil.obj(
                        "level", level,
                        "guardrailActive", ctx.assessmentGuardrail(),
                        "hint", hints.get(idx)
                );
            }
        });

        register(new AgentTool() {
            @Override public String name() { return "recommend_next_problem"; }
            @Override public String description() { return "Finds the next recommended Java problem based on learner solved history and topic gaps."; }
            @Override public Map<String, Object> execute(Map<String, Object> args, AgentContext ctx) {
                Set<String> solved = new HashSet<>(ctx.user().solvedProblemIds());
                List<Problem> all = ctx.store().listProblems(null, null, null, false);
                Problem next = null;
                for (String diff : List.of("EASY", "MEDIUM", "HARD")) {
                    for (Problem p : all) {
                        if (!solved.contains(p.id()) && diff.equalsIgnoreCase(p.difficulty())) {
                            next = p;
                            break;
                        }
                    }
                    if (next != null) break;
                }
                if (next == null && !all.isEmpty()) next = all.get(0);
                if (next == null) {
                    return JsonUtil.obj("found", false);
                }
                return JsonUtil.obj(
                        "found", true,
                        "id", next.id(),
                        "title", next.title(),
                        "difficulty", next.difficulty(),
                        "topic", next.topic(),
                        "solvedCount", solved.size(),
                        "totalProblems", all.size()
                );
            }
        });

        register(new AgentTool() {
            @Override public String name() { return "draft_problem_blueprint"; }
            @Override public String description() { return "Drafts a new Java coding problem with starter code, hints, and visible/hidden test cases for instructor review."; }
            @Override public Map<String, Object> execute(Map<String, Object> args, AgentContext ctx) {
                String topic = JsonUtil.str(args, "topic", "Arrays");
                String difficulty = JsonUtil.str(args, "difficulty", "EASY").toUpperCase();
                String prompt = JsonUtil.str(args, "prompt", "").toLowerCase();
                return buildProblemDraft(topic, difficulty, prompt);
            }
        });
    }

    public static Map<String, Object> analyzeStaticCode(String code, Problem problem) {
        String trimmed = code == null ? "" : code.trim();
        int lines = trimmed.isEmpty() ? 0 : trimmed.split("\\R").length;
        int loopCount = countMatches(code, "\\b(for|while)\\s*\\(");
        boolean nestedLoops = Pattern.compile("\\b(for|while)\\s*\\([^)]*\\)\\s*\\{[^{}]*\\b(for|while)\\s*\\(", Pattern.DOTALL).matcher(code).find();
        boolean usesHashMap = code.contains("HashMap") || code.contains("HashSet") || code.contains("Map<") || code.contains("Set<");
        boolean usesStack = code.contains("Stack") || code.contains("ArrayDeque") || code.contains("Deque");
        boolean hasNullGuard = code.contains("== null") || code.contains("!= null") || code.contains(".length == 0") || code.contains(".isEmpty()");
        boolean isStubOnly = code.contains("// Write your solution here") && lines <= 8;

        String timeComplexity = nestedLoops ? "O(n^2)" : (loopCount >= 1 ? (usesHashMap ? "O(n)" : "O(n)") : "O(1)");
        if (code.contains("Arrays.sort") || code.contains("Collections.sort")) {
            timeComplexity = "O(n log n)";
        }
        if (problem != null && "p-binary-search".equals(problem.id()) && code.contains("/ 2")) {
            timeComplexity = "O(log n)";
        }
        String spaceComplexity = (usesHashMap || usesStack || code.contains("new int[") || code.contains("new ArrayList")) ? "O(n)" : "O(1)";

        List<String> observations = new ArrayList<>();
        if (isStubOnly) observations.add("Starter template still contains placeholder return value.");
        if (nestedLoops) observations.add("Detected nested loops (potential O(n^2) runtime; consider HashMap or two pointers).");
        if (!hasNullGuard) observations.add("No explicit null or empty-input guard detected.");
        if (usesHashMap) observations.add("Uses hash-based lookup structure for fast O(1) average access.");
        if (usesStack) observations.add("Uses stack/deque structure.");

        return JsonUtil.obj(
                "lines", lines,
                "loopCount", loopCount,
                "nestedLoops", nestedLoops,
                "usesHashStructure", usesHashMap,
                "hasNullOrEmptyGuard", hasNullGuard,
                "isStubOnly", isStubOnly,
                "estimatedTime", timeComplexity,
                "estimatedSpace", spaceComplexity,
                "observations", observations
        );
    }

    private static Map<String, Object> buildProblemDraft(String topic, String difficulty, String prompt) {
        if (prompt.contains("vowel") || prompt.contains("string")) {
            return JsonUtil.obj(
                    "title", "Count Vowels in String",
                    "difficulty", difficulty,
                    "topic", "Strings",
                    "description", "Given a string `s`, return the total number of vowels (`a, e, i, o, u`, case-insensitive). Return `0` if `s` is null or empty.",
                    "methodSignature", "public static int countVowels(String s)",
                    "starterCode", "import java.util.*;\n\npublic class Solution {\n    public static int countVowels(String s) {\n        // Write your solution here\n        return 0;\n    }\n}",
                    "hints", List.of(
                            "Convert characters to lowercase or check against \"aeiouAEIOU\".",
                            "Loop through `s.toCharArray()` and increment a counter for vowels.",
                            "Guard `if (s == null) return 0;` before iterating."
                    ),
                    "testCases", List.of(
                            JsonUtil.obj("label", "Mixed case", "javaAssertionExpression", "Solution.countVowels(\"CodeBat\")", "expectedOutput", "3", "formatter", "SCALAR", "hidden", false),
                            JsonUtil.obj("label", "No vowels", "javaAssertionExpression", "Solution.countVowels(\"rhythm\")", "expectedOutput", "0", "formatter", "SCALAR", "hidden", false),
                            JsonUtil.obj("label", "Empty string", "javaAssertionExpression", "Solution.countVowels(\"\")", "expectedOutput", "0", "formatter", "SCALAR", "hidden", true)
                    )
            );
        }
        return JsonUtil.obj(
                "title", "Find Second Largest Element",
                "difficulty", difficulty,
                "topic", topic.isBlank() ? "Arrays" : topic,
                "description", "Given an integer array `nums`, return the second largest distinct integer in the array, or `-1` if fewer than 2 distinct integers exist.",
                "methodSignature", "public static int secondLargest(int[] nums)",
                "starterCode", "import java.util.*;\n\npublic class Solution {\n    public static int secondLargest(int[] nums) {\n        // Write your solution here\n        return -1;\n    }\n}",
                "hints", List.of(
                        "Track both `first` and `second` maximum values in a single pass.",
                        "Remember to ignore duplicates equal to `first` when updating `second`.",
                        "Initialize with `Integer.MIN_VALUE` or track a boolean flag so negative inputs work cleanly."
                ),
                "testCases", List.of(
                        JsonUtil.obj("label", "Distinct array", "javaAssertionExpression", "Solution.secondLargest(new int[]{12, 35, 1, 10, 34, 1})", "expectedOutput", "34", "formatter", "SCALAR", "hidden", false),
                        JsonUtil.obj("label", "All equal", "javaAssertionExpression", "Solution.secondLargest(new int[]{5, 5, 5})", "expectedOutput", "-1", "formatter", "SCALAR", "hidden", false),
                        JsonUtil.obj("label", "Empty array", "javaAssertionExpression", "Solution.secondLargest(new int[]{})", "expectedOutput", "-1", "formatter", "SCALAR", "hidden", true)
                )
        );
    }

    private static int countMatches(String text, String regex) {
        if (text == null) return 0;
        Matcher m = Pattern.compile(regex).matcher(text);
        int c = 0;
        while (m.find()) c++;
        return c;
    }
}
