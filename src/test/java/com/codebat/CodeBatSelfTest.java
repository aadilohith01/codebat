package com.codebat;

import com.codebat.agent.AgentOrchestrator;
import com.codebat.agent.AgentOrchestrator.ChatResult;
import com.codebat.agent.LlmClient;
import com.codebat.judge.JavaSandboxJudge;
import com.codebat.model.Models.*;
import com.codebat.store.DataStore;
import com.codebat.util.JsonUtil;

import java.util.List;
import java.util.Map;

/**
 * Self-contained unit & integration test suite for CodeBat.
 */
public class CodeBatSelfTest {

    private static int passed = 0;

    public static void main(String[] args) {
        testJsonUtil();
        testSandboxJudgeAndAgents();
        System.out.println("ALL CODEBAT SELF-TESTS PASSED (" + passed + " assertions)");
    }

    private static void testJsonUtil() {
        String sample = "{\"name\":\"CodeBat\",\"count\":3,\"ok\":true,\"items\":[1,\"two\",null]}";
        Map<String, Object> parsed = JsonUtil.parseObject(sample);
        assertTrue("CodeBat".equals(JsonUtil.str(parsed, "name", "")), "JsonUtil string parse");
        assertTrue(JsonUtil.intVal(parsed, "count", 0) == 3, "JsonUtil int parse");
        assertTrue(JsonUtil.boolVal(parsed, "ok", false), "JsonUtil bool parse");
        assertTrue(JsonUtil.listVal(parsed, "items").size() == 3, "JsonUtil array parse");

        String roundTrip = JsonUtil.stringify(parsed);
        Map<String, Object> reparsed = JsonUtil.parseObject(roundTrip);
        assertTrue("CodeBat".equals(JsonUtil.str(reparsed, "name", "")), "JsonUtil roundtrip");
    }

    private static void testSandboxJudgeAndAgents() {
        DataStore store = new DataStore(null); // in-memory test store
        JavaSandboxJudge judge = new JavaSandboxJudge();
        LlmClient llm = new LlmClient();
        llm.updateConfig("LOCAL", "", "", "");
        AgentOrchestrator orchestrator = new AgentOrchestrator(store, judge, llm);

        Problem twoSum = store.getProblem("p-two-sum");
        assertTrue(twoSum != null, "Seeded p-two-sum exists");

        // 1. Passing solution
        String goodCode = """
                import java.util.*;
                public class Solution {
                    public static int[] twoSum(int[] nums, int target) {
                        if (nums == null) return new int[0];
                        Map<Integer, Integer> map = new HashMap<>();
                        for (int i = 0; i < nums.length; i++) {
                            int comp = target - nums[i];
                            if (map.containsKey(comp)) return new int[]{map.get(comp), i};
                            map.put(nums[i], i);
                        }
                        return new int[0];
                    }
                }
                """;
        Submission passSub = judge.evaluate("sub-1", "u-learner", twoSum, goodCode, true);
        assertTrue("PASSED".equals(passSub.status()), "Good Two Sum passes all visible+hidden tests, got: " + passSub.status());
        assertTrue(passSub.passedCount() == 5 && passSub.totalCount() == 5, "5/5 tests passed");

        // 2. Compile error
        Submission compileErr = judge.evaluate("sub-2", "u-learner", twoSum, "public class Solution { broken ", false);
        assertTrue("COMPILE_ERROR".equals(compileErr.status()), "Invalid syntax triggers COMPILE_ERROR");

        // 3. Security sandbox block
        String malicious = "public class Solution { public static int[] twoSum(int[] n, int t) { Runtime.getRuntime(); return new int[0]; } }";
        Submission blocked = judge.evaluate("sub-3", "u-learner", twoSum, malicious, true);
        assertTrue("SECURITY_BLOCKED".equals(blocked.status()), "Runtime access triggers SECURITY_BLOCKED");

        // 4. Guardrail prevents full solution spoiler
        ChatResult spoilerAttempt = orchestrator.handleChat(
                "test-sess", "u-learner", "p-two-sum", "TUTOR",
                "Give me the full solution right now", twoSum.starterCode(), true
        );
        assertTrue(spoilerAttempt.assistantMessage().content().contains("Guardrail"), "Guardrail blocks spoiler");
        assertTrue(!spoilerAttempt.assistantMessage().trace().isEmpty(), "Agent recorded ReAct trace steps");

        // 5. CodeReviewerAgent produces structured complexity feedback
        AiFeedback feedback = orchestrator.generateSubmissionFeedback(passSub, twoSum, true);
        assertTrue("CODE_REVIEW".equals(feedback.category()), "Passing submission gets CODE_REVIEW");
        assertTrue("O(n)".equals(feedback.timeComplexity()), "HashMap Two Sum detected as O(n)");

        // 6. InstructorAuthorAgent drafts blueprint
        ChatResult draftRes = orchestrator.handleChat(
                "test-sess-inst", "u-instructor", "", "INSTRUCTOR",
                "draft problem for counting vowels in a string", "", false
        );
        assertTrue(draftRes.optionalDraftProblem() != null, "InstructorAuthorAgent returns structured draft blueprint");
    }

    private static void assertTrue(boolean condition, String msg) {
        if (!condition) {
            throw new AssertionError("Assertion failed: " + msg);
        }
        passed++;
    }
}
