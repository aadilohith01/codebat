package com.codebat.model;

import com.codebat.util.JsonUtil;
import java.util.*;

/**
 * Core domain models for the CodeBat AI-powered Java coding practice and chatbot platform.
 */
public final class Models {

    private Models() {}

    public record User(
            String id,
            String username,
            String displayName,
            String role,       // LEARNER | INSTRUCTOR | ADMIN
            int streakDays,
            List<String> savedProblemIds,
            List<String> solvedProblemIds,
            List<String> achievements
    ) {
        public Map<String, Object> toMap() {
            return JsonUtil.obj(
                    "id", id,
                    "username", username,
                    "displayName", displayName,
                    "role", role,
                    "streakDays", streakDays,
                    "savedProblemIds", savedProblemIds,
                    "solvedProblemIds", solvedProblemIds,
                    "achievements", achievements
            );
        }
    }

    public record TestCase(
            String id,
            String label,
            String javaAssertionExpression, // e.g., "Solution.twoSum(new int[]{2,7,11,15}, 9)"
            String expectedOutput,          // e.g., "[0, 1]"
            String formatter,               // SCALAR | INT_ARRAY | STRING_ARRAY | INT_LIST | STRING_LIST | BOOL
            boolean hidden
    ) {
        public Map<String, Object> toMap(boolean maskHidden) {
            return JsonUtil.obj(
                    "id", id,
                    "label", label,
                    "inputDisplay", maskHidden && hidden ? "Hidden test case" : javaAssertionExpression,
                    "expectedOutput", maskHidden && hidden ? "Hidden" : expectedOutput,
                    "formatter", formatter,
                    "hidden", hidden
            );
        }

        public Map<String, Object> toStorageMap() {
            return JsonUtil.obj(
                    "id", id,
                    "label", label,
                    "javaAssertionExpression", javaAssertionExpression,
                    "expectedOutput", expectedOutput,
                    "formatter", formatter,
                    "hidden", hidden
            );
        }
    }

    public record Problem(
            String id,
            String title,
            String difficulty, // EASY | MEDIUM | HARD
            String topic,      // Arrays, Strings, HashMap, Stack, Recursion, Dynamic Programming
            String description,
            String starterCode,
            String methodSignature,
            List<String> hints,
            List<String> tags,
            List<TestCase> testCases,
            boolean approved,
            String createdBy
    ) {
        public Map<String, Object> toSummaryMap(boolean solved, boolean saved) {
            long visibleCount = testCases.stream().filter(t -> !t.hidden()).count();
            long hiddenCount = testCases.stream().filter(TestCase::hidden).count();
            return JsonUtil.obj(
                    "id", id,
                    "title", title,
                    "difficulty", difficulty,
                    "topic", topic,
                    "tags", tags,
                    "visibleTests", visibleCount,
                    "hiddenTests", hiddenCount,
                    "approved", approved,
                    "solved", solved,
                    "saved", saved
            );
        }

        public Map<String, Object> toDetailMap(boolean solved, boolean saved, boolean includeHidden) {
            List<Map<String, Object>> tcList = new ArrayList<>();
            for (TestCase tc : testCases) {
                tcList.add(tc.toMap(!includeHidden));
            }
            return JsonUtil.obj(
                    "id", id,
                    "title", title,
                    "difficulty", difficulty,
                    "topic", topic,
                    "description", description,
                    "starterCode", starterCode,
                    "methodSignature", methodSignature,
                    "hints", hints,
                    "tags", tags,
                    "testCases", tcList,
                    "approved", approved,
                    "createdBy", createdBy,
                    "solved", solved,
                    "saved", saved
            );
        }
    }

    public record TestResult(
            String testId,
            String label,
            boolean hidden,
            boolean passed,
            String expected,
            String actual,
            long durationMs
    ) {
        public Map<String, Object> toMap() {
            return JsonUtil.obj(
                    "testId", testId,
                    "label", label,
                    "hidden", hidden,
                    "passed", passed,
                    "expected", hidden ? (passed ? "Passed" : "Hidden") : expected,
                    "actual", hidden ? (passed ? "Passed" : "Output mismatch (hidden case)") : actual,
                    "durationMs", durationMs
            );
        }
    }

    public record AiFeedback(
            String category,      // COMPILER_HELP | HINT | CODE_REVIEW | COMPLEXITY | STUDY_COACH
            int hintLevel,        // 0..3
            double confidence,    // 0.0..1.0
            String explanation,
            String timeComplexity,
            String spaceComplexity,
            List<String> suggestions,
            String nextAction,
            boolean aiGenerated,
            String provider
    ) {
        public Map<String, Object> toMap() {
            return JsonUtil.obj(
                    "category", category,
                    "hintLevel", hintLevel,
                    "confidence", confidence,
                    "explanation", explanation,
                    "timeComplexity", timeComplexity,
                    "spaceComplexity", spaceComplexity,
                    "suggestions", suggestions,
                    "nextAction", nextAction,
                    "aiGenerated", aiGenerated,
                    "provider", provider
            );
        }
    }

    public record Submission(
            String id,
            String userId,
            String problemId,
            String code,
            String status,        // PASSED | FAILED | COMPILE_ERROR | SECURITY_BLOCKED | TIMEOUT
            int passedCount,
            int totalCount,
            long executionMs,
            String compilerOutput,
            List<TestResult> results,
            AiFeedback aiFeedback,
            String createdAt
    ) {
        public Map<String, Object> toMap() {
            List<Map<String, Object>> resultMaps = results.stream().map(TestResult::toMap).toList();
            return JsonUtil.obj(
                    "id", id,
                    "userId", userId,
                    "problemId", problemId,
                    "code", code,
                    "status", status,
                    "passedCount", passedCount,
                    "totalCount", totalCount,
                    "executionMs", executionMs,
                    "compilerOutput", compilerOutput,
                    "results", resultMaps,
                    "aiFeedback", aiFeedback == null ? null : aiFeedback.toMap(),
                    "createdAt", createdAt
            );
        }
    }

    public record AgentTraceStep(
            int step,
            String agentName,
            String thought,
            String toolName,
            String toolInput,
            String observation
    ) {
        public Map<String, Object> toMap() {
            return JsonUtil.obj(
                    "step", step,
                    "agentName", agentName,
                    "thought", thought,
                    "toolName", toolName,
                    "toolInput", toolInput,
                    "observation", observation
            );
        }
    }

    public record ChatMessage(
            String id,
            String sessionId,
            String role,       // user | assistant
            String agentMode,  // TUTOR | REVIEWER | COACH | INSTRUCTOR
            String content,
            String provider,
            List<AgentTraceStep> trace,
            String timestamp
    ) {
        public Map<String, Object> toMap() {
            return JsonUtil.obj(
                    "id", id,
                    "sessionId", sessionId,
                    "role", role,
                    "agentMode", agentMode,
                    "content", content,
                    "provider", provider,
                    "trace", trace == null ? List.of() : trace.stream().map(AgentTraceStep::toMap).toList(),
                    "timestamp", timestamp
            );
        }
    }

    public record AuditLog(
            String id,
            String actor,
            String action,
            String target,
            String timestamp
    ) {
        public Map<String, Object> toMap() {
            return JsonUtil.obj(
                    "id", id,
                    "actor", actor,
                    "action", action,
                    "target", target,
                    "timestamp", timestamp
            );
        }
    }
}
