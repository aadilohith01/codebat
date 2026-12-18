package com.codebat.store;

import com.codebat.model.Models.*;
import com.codebat.util.JsonUtil;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Thread-safe persistent store for CodeBat users, problems, submissions,
 * chatbot conversations, and instructor audit logs.
 */
public class DataStore {

    private final Path storagePath;
    private final Map<String, User> users = new ConcurrentHashMap<>();
    private final Map<String, Problem> problems = new LinkedHashMap<>();
    private final List<Submission> submissions = new ArrayList<>();
    private final Map<String, List<ChatMessage>> chatSessions = new ConcurrentHashMap<>();
    private final List<AuditLog> auditLogs = new ArrayList<>();
    private final AtomicInteger idSeq = new AtomicInteger(100);

    public DataStore(Path storagePath) {
        this.storagePath = storagePath;
        if (storagePath != null && Files.exists(storagePath)) {
            loadFromDisk();
        } else {
            seedDefaults();
            saveToDisk();
        }
    }

    public synchronized String nextId(String prefix) {
        return prefix + "-" + idSeq.incrementAndGet();
    }

    public synchronized List<User> listUsers() {
        return new ArrayList<>(users.values());
    }

    public synchronized User getUser(String userId) {
        return users.getOrDefault(userId, users.get("u-learner"));
    }

    public synchronized User findByUsername(String username) {
        if (username == null) return null;
        for (User u : users.values()) {
            if (u.username().equalsIgnoreCase(username.trim())) {
                return u;
            }
        }
        return null;
    }

    public synchronized User registerUser(String username, String displayName, String role) {
        User existing = findByUsername(username);
        if (existing != null) return existing;
        String safeRole = ("INSTRUCTOR".equalsIgnoreCase(role)) ? "INSTRUCTOR" : "LEARNER";
        User created = new User(
                nextId("u"),
                username.trim().toLowerCase(),
                displayName == null || displayName.isBlank() ? username.trim() : displayName.trim(),
                safeRole,
                1,
                new ArrayList<>(),
                new ArrayList<>(),
                new ArrayList<>(List.of("Welcome Aboard"))
        );
        users.put(created.id(), created);
        addAudit(created.username(), "USER_REGISTER", created.id());
        saveToDisk();
        return created;
    }

    public synchronized User toggleSavedProblem(String userId, String problemId) {
        User user = getUser(userId);
        List<String> saved = new ArrayList<>(user.savedProblemIds());
        if (saved.contains(problemId)) {
            saved.remove(problemId);
        } else {
            saved.add(problemId);
        }
        User updated = new User(user.id(), user.username(), user.displayName(), user.role(),
                user.streakDays(), saved, user.solvedProblemIds(), user.achievements());
        users.put(updated.id(), updated);
        saveToDisk();
        return updated;
    }

    public synchronized List<Problem> listProblems(String topic, String difficulty, String search, boolean includeUnapproved) {
        List<Problem> result = new ArrayList<>();
        for (Problem p : problems.values()) {
            if (!includeUnapproved && !p.approved()) continue;
            if (topic != null && !topic.isBlank() && !"ALL".equalsIgnoreCase(topic)
                    && !p.topic().equalsIgnoreCase(topic)) continue;
            if (difficulty != null && !difficulty.isBlank() && !"ALL".equalsIgnoreCase(difficulty)
                    && !p.difficulty().equalsIgnoreCase(difficulty)) continue;
            if (search != null && !search.isBlank()) {
                String q = search.toLowerCase();
                boolean matches = p.title().toLowerCase().contains(q)
                        || p.topic().toLowerCase().contains(q)
                        || p.description().toLowerCase().contains(q)
                        || p.tags().stream().anyMatch(t -> t.toLowerCase().contains(q));
                if (!matches) continue;
            }
            result.add(p);
        }
        return result;
    }

    public synchronized Problem getProblem(String id) {
        return problems.get(id);
    }

    public synchronized Problem saveProblem(Problem p, String actor) {
        problems.put(p.id(), p);
        addAudit(actor, "PROBLEM_UPSERT", p.id() + " (" + p.title() + ")");
        saveToDisk();
        return p;
    }

    public synchronized void recordSubmission(Submission sub) {
        submissions.add(0, sub);
        if ("PASSED".equals(sub.status())) {
            User user = getUser(sub.userId());
            if (user != null) {
                List<String> solved = new ArrayList<>(user.solvedProblemIds());
                List<String> badges = new ArrayList<>(user.achievements());
                int streak = user.streakDays();
                if (!solved.contains(sub.problemId())) {
                    solved.add(sub.problemId());
                    streak = Math.max(1, streak + 1);
                }
                if (solved.size() >= 1 && !badges.contains("First Solve")) badges.add("First Solve");
                if (solved.size() >= 3 && !badges.contains("Java Problem Solver")) badges.add("Java Problem Solver");
                if (solved.size() >= 5 && !badges.contains("Algorithm Explorer")) badges.add("Algorithm Explorer");
                User updated = new User(user.id(), user.username(), user.displayName(), user.role(),
                        streak, user.savedProblemIds(), solved, badges);
                users.put(updated.id(), updated);
            }
        }
        saveToDisk();
    }

    public synchronized Submission getSubmission(String id) {
        for (Submission s : submissions) {
            if (s.id().equals(id)) return s;
        }
        return null;
    }

    public synchronized Submission attachFeedback(String submissionId, AiFeedback feedback) {
        for (int i = 0; i < submissions.size(); i++) {
            Submission s = submissions.get(i);
            if (s.id().equals(submissionId)) {
                Submission updated = new Submission(
                        s.id(), s.userId(), s.problemId(), s.code(), s.status(),
                        s.passedCount(), s.totalCount(), s.executionMs(),
                        s.compilerOutput(), s.results(), feedback, s.createdAt()
                );
                submissions.set(i, updated);
                saveToDisk();
                return updated;
            }
        }
        return null;
    }

    public synchronized List<Submission> listSubmissions(String userId, String problemId) {
        List<Submission> out = new ArrayList<>();
        for (Submission s : submissions) {
            if (userId != null && !userId.isBlank() && !s.userId().equals(userId)) continue;
            if (problemId != null && !problemId.isBlank() && !s.problemId().equals(problemId)) continue;
            out.add(s);
        }
        return out;
    }

    public synchronized List<ChatMessage> getChatHistory(String sessionId) {
        return new ArrayList<>(chatSessions.getOrDefault(sessionId, List.of()));
    }

    public synchronized void appendChatMessage(ChatMessage msg) {
        chatSessions.computeIfAbsent(msg.sessionId(), k -> new ArrayList<>()).add(msg);
        saveToDisk();
    }

    public synchronized void clearChatSession(String sessionId) {
        chatSessions.remove(sessionId);
        saveToDisk();
    }

    public synchronized void addAudit(String actor, String action, String target) {
        auditLogs.add(0, new AuditLog(nextId("aud"), actor, action, target, Instant.now().toString()));
        if (auditLogs.size() > 100) {
            auditLogs.subList(100, auditLogs.size()).clear();
        }
    }

    public synchronized List<AuditLog> listAuditLogs() {
        return new ArrayList<>(auditLogs);
    }

    public synchronized Map<String, Object> buildLearnerAnalytics(String userId) {
        User user = getUser(userId);
        List<Submission> userSubs = listSubmissions(user.id(), null);
        long passedSubs = userSubs.stream().filter(s -> "PASSED".equals(s.status())).count();

        Map<String, Integer> topicTotal = new LinkedHashMap<>();
        Map<String, Integer> topicSolved = new LinkedHashMap<>();
        for (Problem p : problems.values()) {
            if (!p.approved()) continue;
            topicTotal.merge(p.topic(), 1, Integer::sum);
            if (user.solvedProblemIds().contains(p.id())) {
                topicSolved.merge(p.topic(), 1, Integer::sum);
            }
        }

        List<Map<String, Object>> mastery = new ArrayList<>();
        for (Map.Entry<String, Integer> e : topicTotal.entrySet()) {
            int solved = topicSolved.getOrDefault(e.getKey(), 0);
            int total = e.getValue();
            int pct = total == 0 ? 0 : (int) Math.round((solved * 100.0) / total);
            mastery.add(JsonUtil.obj(
                    "topic", e.getKey(),
                    "solved", solved,
                    "total", total,
                    "percent", pct
            ));
        }

        return JsonUtil.obj(
                "user", user.toMap(),
                "totalProblems", problems.values().stream().filter(Problem::approved).count(),
                "solvedCount", user.solvedProblemIds().size(),
                "totalSubmissions", userSubs.size(),
                "passedSubmissions", passedSubs,
                "passRate", userSubs.isEmpty() ? 0 : (int) Math.round((passedSubs * 100.0) / userSubs.size()),
                "topicMastery", mastery
        );
    }

    public synchronized Map<String, Object> buildInstructorAnalytics() {
        List<Map<String, Object>> problemStats = new ArrayList<>();
        for (Problem p : problems.values()) {
            List<Submission> subs = listSubmissions(null, p.id());
            long passed = subs.stream().filter(s -> "PASSED".equals(s.status())).count();
            problemStats.add(JsonUtil.obj(
                    "problemId", p.id(),
                    "title", p.title(),
                    "difficulty", p.difficulty(),
                    "topic", p.topic(),
                    "submissions", subs.size(),
                    "passed", passed,
                    "passRate", subs.isEmpty() ? 0 : (int) Math.round((passed * 100.0) / subs.size()),
                    "approved", p.approved()
            ));
        }
        return JsonUtil.obj(
                "totalLearners", users.values().stream().filter(u -> "LEARNER".equals(u.role())).count(),
                "totalSubmissions", submissions.size(),
                "problemStats", problemStats,
                "recentAuditLogs", auditLogs.stream().limit(15).map(AuditLog::toMap).toList()
        );
    }

    private void seedDefaults() {
        users.put("u-learner", new User(
                "u-learner", "alex", "Alex Rivera (Learner)", "LEARNER",
                3, new ArrayList<>(List.of("p-two-sum")),
                new ArrayList<>(List.of("p-fizzbuzz")),
                new ArrayList<>(List.of("First Solve", "3-Day Streak"))
        ));
        users.put("u-instructor", new User(
                "u-instructor", "prof_maya", "Prof. Maya Lin (Instructor)", "INSTRUCTOR",
                12, new ArrayList<>(),
                new ArrayList<>(List.of("p-fizzbuzz", "p-two-sum")),
                new ArrayList<>(List.of("Problem Author", "Mentor"))
        ));

        seedProblems();
        addAudit("system", "PLATFORM_INITIALIZED", "Seeded 8 Java problems and demo accounts");
    }

    private void seedProblems() {
        addSeed(new Problem(
                "p-two-sum",
                "Two Sum Indices",
                "EASY",
                "Arrays",
                "Given an integer array `nums` and an integer `target`, return the indices of the two numbers such that they add up to `target`.\n\nYou may assume each input has exactly one valid solution, and you may not use the same element twice. Return indices in ascending order, or an empty array if no pair exists.",
                """
                import java.util.*;

                public class Solution {
                    public static int[] twoSum(int[] nums, int target) {
                        // Write your solution here
                        return new int[0];
                    }
                }
                """,
                "public static int[] twoSum(int[] nums, int target)",
                List.of(
                        "Think about what complement value `target - nums[i]` you need to find as you scan once.",
                        "A HashMap<Integer, Integer> lets you store value -> index in O(1) average time.",
                        "Loop i from 0..nums.length-1: check if map contains `target - nums[i]`; if so return `{map.get(comp), i}`, otherwise `map.put(nums[i], i)`."
                ),
                List.of("arrays", "hashmap", "interview-classic"),
                List.of(
                        new TestCase("tc-1", "Standard pair", "Solution.twoSum(new int[]{2, 7, 11, 15}, 9)", "[0, 1]", "INT_ARRAY", false),
                        new TestCase("tc-2", "Middle pair", "Solution.twoSum(new int[]{3, 2, 4}, 6)", "[1, 2]", "INT_ARRAY", false),
                        new TestCase("tc-3", "Duplicate values", "Solution.twoSum(new int[]{3, 3}, 6)", "[0, 1]", "INT_ARRAY", true),
                        new TestCase("tc-4", "Negative numbers", "Solution.twoSum(new int[]{-3, 4, 3, 90}, 0)", "[0, 2]", "INT_ARRAY", true),
                        new TestCase("tc-5", "Empty array edge case", "Solution.twoSum(new int[]{}, 5)", "[]", "INT_ARRAY", true)
                ),
                true, "prof_maya"
        ));

        addSeed(new Problem(
                "p-palindrome",
                "Valid Alphanumeric Palindrome",
                "EASY",
                "Strings",
                "Given a string `s`, return `true` if it is a palindrome after converting all uppercase letters into lowercase letters and removing all non-alphanumeric characters, or `false` otherwise.",
                """
                import java.util.*;

                public class Solution {
                    public static boolean isPalindrome(String s) {
                        // Write your solution here
                        return false;
                    }
                }
                """,
                "public static boolean isPalindrome(String s)",
                List.of(
                        "Consider comparing characters from both ends inward while skipping punctuation and spaces.",
                        "Use two pointers `left` and `right` with `Character.isLetterOrDigit(c)` and `Character.toLowerCase(c)`.",
                        "Handle null/empty strings cleanly (empty or single-char alphanumeric string is a palindrome), then advance pointers until left >= right."
                ),
                List.of("strings", "two-pointers"),
                List.of(
                        new TestCase("tc-1", "Sentence with punctuation", "Solution.isPalindrome(\"A man, a plan, a canal: Panama\")", "true", "BOOL", false),
                        new TestCase("tc-2", "Non-palindrome", "Solution.isPalindrome(\"race a car\")", "false", "BOOL", false),
                        new TestCase("tc-3", "Spaces only", "Solution.isPalindrome(\"   \")", "true", "BOOL", true),
                        new TestCase("tc-4", "Digits mixed", "Solution.isPalindrome(\"1a2b2a1\")", "true", "BOOL", true)
                ),
                true, "prof_maya"
        ));

        addSeed(new Problem(
                "p-max-subarray",
                "Maximum Subarray Sum",
                "MEDIUM",
                "Arrays",
                "Given an integer array `nums`, find the contiguous non-empty subarray with the largest sum and return its sum. If the array is null or empty, return `0`.",
                """
                import java.util.*;

                public class Solution {
                    public static int maxSubArray(int[] nums) {
                        // Write your solution here
                        return 0;
                    }
                }
                """,
                "public static int maxSubArray(int[] nums)",
                List.of(
                        "Ask yourself at each index: should I extend the previous subarray, or start fresh at the current element?",
                        "Kadane's algorithm tracks `currentSum = Math.max(nums[i], currentSum + nums[i])` and `bestSum`.",
                        "Guard against null/empty arrays first (`if (nums == null || nums.length == 0) return 0;`), then initialize both `currentSum` and `bestSum` to `nums[0]`."
                ),
                List.of("arrays", "kadane", "dynamic-programming"),
                List.of(
                        new TestCase("tc-1", "Mixed positive and negative", "Solution.maxSubArray(new int[]{-2,1,-3,4,-1,2,1,-5,4})", "6", "SCALAR", false),
                        new TestCase("tc-2", "Single element", "Solution.maxSubArray(new int[]{5})", "5", "SCALAR", false),
                        new TestCase("tc-3", "All negative numbers", "Solution.maxSubArray(new int[]{-8, -3, -6, -2, -5})", "-2", "SCALAR", true),
                        new TestCase("tc-4", "Empty array edge case", "Solution.maxSubArray(new int[]{})", "0", "SCALAR", true)
                ),
                true, "prof_maya"
        ));

        addSeed(new Problem(
                "p-valid-parens",
                "Balanced Brackets Validator",
                "MEDIUM",
                "Stack",
                "Given a string `s` containing just the characters `'('`, `')'`, `'{'`, `'}'`, `'['` and `']'`, determine if the input string is valid.\n\nOpen brackets must be closed by the same type of brackets in the correct order.",
                """
                import java.util.*;

                public class Solution {
                    public static boolean isValid(String s) {
                        // Write your solution here
                        return false;
                    }
                }
                """,
                "public static boolean isValid(String s)",
                List.of(
                        "The most recently opened bracket must be the first one closed (LIFO order).",
                        "Use `ArrayDeque<Character>` as a stack: push expected closing brackets when seeing an opener.",
                        "When seeing a closer, return false if stack is empty or `stack.pop() != c`. At the end, return `stack.isEmpty()`."
                ),
                List.of("stack", "strings"),
                List.of(
                        new TestCase("tc-1", "Nested valid brackets", "Solution.isValid(\"({[]})\")", "true", "BOOL", false),
                        new TestCase("tc-2", "Mismatched brackets", "Solution.isValid(\"(]\")", "false", "BOOL", false),
                        new TestCase("tc-3", "Unclosed opener", "Solution.isValid(\"(((\")", "false", "BOOL", true),
                        new TestCase("tc-4", "Empty string", "Solution.isValid(\"\")", "true", "BOOL", true)
                ),
                true, "prof_maya"
        ));

        addSeed(new Problem(
                "p-fizzbuzz",
                "FizzBuzz List Generator",
                "EASY",
                "Fundamentals",
                "Given an integer `n`, return a `List<String>` of length `n` (1-indexed) where multiples of 3 are `\"Fizz\"`, multiples of 5 are `\"Buzz\"`, multiples of both 3 and 5 are `\"FizzBuzz\"`, and all other numbers are their string representation.",
                """
                import java.util.*;

                public class Solution {
                    public static List<String> fizzBuzz(int n) {
                        List<String> res = new ArrayList<>();
                        for (int i = 1; i <= n; i++) {
                            if (i % 15 == 0) res.add("FizzBuzz");
                            else if (i % 3 == 0) res.add("Fizz");
                            else if (i % 5 == 0) res.add("Buzz");
                            else res.add(String.valueOf(i));
                        }
                        return res;
                    }
                }
                """,
                "public static List<String> fizzBuzz(int n)",
                List.of(
                        "Check divisibility by 15 (both 3 and 5) before checking 3 or 5 individually.",
                        "Build an `ArrayList<String>` iterating from `1` to `n` inclusive.",
                        "For `n <= 0`, return an empty list."
                ),
                List.of("loops", "conditionals", "starter"),
                List.of(
                        new TestCase("tc-1", "n = 5", "Solution.fizzBuzz(5)", "[1, 2, Fizz, 4, Buzz]", "STRING_LIST", false),
                        new TestCase("tc-2", "n = 15 tail", "Solution.fizzBuzz(15).get(14)", "FizzBuzz", "SCALAR", false),
                        new TestCase("tc-3", "n = 0 edge case", "Solution.fizzBuzz(0)", "[]", "STRING_LIST", true)
                ),
                true, "prof_maya"
        ));

        addSeed(new Problem(
                "p-climb-stairs",
                "Climbing Stairs Ways",
                "MEDIUM",
                "Dynamic Programming",
                "You are climbing a staircase that takes `n` steps to reach the top. Each time you can climb either 1 or 2 steps. Return the number of distinct ways you can climb to the top (return 0 if `n <= 0`).",
                """
                import java.util.*;

                public class Solution {
                    public static int climbStairs(int n) {
                        // Write your solution here
                        return 0;
                    }
                }
                """,
                "public static int climbStairs(int n)",
                List.of(
                        "To reach step `i`, you must have come from step `i - 1` or step `i - 2`.",
                        "Notice `ways(n) = ways(n - 1) + ways(n - 2)` — a Fibonacci-style recurrence!",
                        "Use two variables `prev2 = 1`, `prev1 = 2` in an iterative loop from 3 to `n` for O(1) space."
                ),
                List.of("dynamic-programming", "fibonacci"),
                List.of(
                        new TestCase("tc-1", "n = 3", "Solution.climbStairs(3)", "3", "SCALAR", false),
                        new TestCase("tc-2", "n = 5", "Solution.climbStairs(5)", "8", "SCALAR", false),
                        new TestCase("tc-3", "n = 1", "Solution.climbStairs(1)", "1", "SCALAR", true),
                        new TestCase("tc-4", "n = 10", "Solution.climbStairs(10)", "89", "SCALAR", true)
                ),
                true, "prof_maya"
        ));

        addSeed(new Problem(
                "p-binary-search",
                "Binary Search Target",
                "EASY",
                "Searching",
                "Given a sorted ascending integer array `nums` and an integer `target`, return the index of `target` if found, or `-1` if not present. Aim for O(log n) runtime.",
                """
                import java.util.*;

                public class Solution {
                    public static int search(int[] nums, int target) {
                        // Write your solution here
                        return -1;
                    }
                }
                """,
                "public static int search(int[] nums, int target)",
                List.of(
                        "Compare the middle element to `target` to cut the remaining search range in half.",
                        "Use `int mid = left + (right - left) / 2;` to avoid integer overflow.",
                        "Loop `while (left <= right)` and adjust `left = mid + 1` or `right = mid - 1`."
                ),
                List.of("binary-search", "arrays"),
                List.of(
                        new TestCase("tc-1", "Target found", "Solution.search(new int[]{-1,0,3,5,9,12}, 9)", "4", "SCALAR", false),
                        new TestCase("tc-2", "Target missing", "Solution.search(new int[]{-1,0,3,5,9,12}, 2)", "-1", "SCALAR", false),
                        new TestCase("tc-3", "Empty array", "Solution.search(new int[]{}, 5)", "-1", "SCALAR", true)
                ),
                true, "prof_maya"
        ));

        addSeed(new Problem(
                "p-group-anagrams",
                "Count Unique Anagram Groups",
                "HARD",
                "HashMap",
                "Given an array of lowercase strings `words`, group anagrams together and return the **number of distinct anagram groups**. Handle null or empty arrays by returning `0`.",
                """
                import java.util.*;

                public class Solution {
                    public static int countAnagramGroups(String[] words) {
                        // Write your solution here
                        return 0;
                    }
                }
                """,
                "public static int countAnagramGroups(String[] words)",
                List.of(
                        "Two strings are anagrams if and only if they share the exact same canonical representation.",
                        "Sort each word's `char[]` to build a canonical key and insert it into a `Set<String>`.",
                        "Return `set.size()` after guarding against `words == null || words.length == 0`."
                ),
                List.of("hashmap", "strings", "sorting"),
                List.of(
                        new TestCase("tc-1", "Mixed words", "Solution.countAnagramGroups(new String[]{\"eat\",\"tea\",\"tan\",\"ate\",\"nat\",\"bat\"})", "3", "SCALAR", false),
                        new TestCase("tc-2", "All identical", "Solution.countAnagramGroups(new String[]{\"abc\",\"cab\",\"bca\"})", "1", "SCALAR", false),
                        new TestCase("tc-3", "Empty array", "Solution.countAnagramGroups(new String[]{})", "0", "SCALAR", true)
                ),
                true, "prof_maya"
        ));
    }

    private void addSeed(Problem p) {
        problems.put(p.id(), p);
    }

    private synchronized void saveToDisk() {
        if (storagePath == null) return;
        try {
            if (storagePath.getParent() != null) {
                Files.createDirectories(storagePath.getParent());
            }
            Map<String, Object> root = new LinkedHashMap<>();
            root.put("idSeq", idSeq.get());
            root.put("users", users.values().stream().map(User::toMap).toList());
            root.put("problems", problems.values().stream().map(p -> JsonUtil.obj(
                    "id", p.id(),
                    "title", p.title(),
                    "difficulty", p.difficulty(),
                    "topic", p.topic(),
                    "description", p.description(),
                    "starterCode", p.starterCode(),
                    "methodSignature", p.methodSignature(),
                    "hints", p.hints(),
                    "tags", p.tags(),
                    "testCases", p.testCases().stream().map(TestCase::toStorageMap).toList(),
                    "approved", p.approved(),
                    "createdBy", p.createdBy()
            )).toList());
            root.put("submissions", submissions.stream().limit(200).map(Submission::toMap).toList());
            root.put("auditLogs", auditLogs.stream().limit(100).map(AuditLog::toMap).toList());
            Files.writeString(storagePath, JsonUtil.prettyPrint(root), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // Keep running in memory if disk write fails
        }
    }

    @SuppressWarnings("unchecked")
    private synchronized void loadFromDisk() {
        try {
            String raw = Files.readString(storagePath, StandardCharsets.UTF_8);
            Map<String, Object> root = JsonUtil.parseObject(raw);
            idSeq.set(JsonUtil.intVal(root, "idSeq", 100));

            for (Object item : JsonUtil.listVal(root, "users")) {
                Map<String, Object> u = (Map<String, Object>) item;
                User user = new User(
                        JsonUtil.str(u, "id", ""),
                        JsonUtil.str(u, "username", ""),
                        JsonUtil.str(u, "displayName", ""),
                        JsonUtil.str(u, "role", "LEARNER"),
                        JsonUtil.intVal(u, "streakDays", 1),
                        toStringList(JsonUtil.listVal(u, "savedProblemIds")),
                        toStringList(JsonUtil.listVal(u, "solvedProblemIds")),
                        toStringList(JsonUtil.listVal(u, "achievements"))
                );
                users.put(user.id(), user);
            }

            for (Object item : JsonUtil.listVal(root, "problems")) {
                Map<String, Object> p = (Map<String, Object>) item;
                List<TestCase> tcs = new ArrayList<>();
                for (Object tcObj : JsonUtil.listVal(p, "testCases")) {
                    Map<String, Object> tc = (Map<String, Object>) tcObj;
                    tcs.add(new TestCase(
                            JsonUtil.str(tc, "id", ""),
                            JsonUtil.str(tc, "label", ""),
                            JsonUtil.str(tc, "javaAssertionExpression", ""),
                            JsonUtil.str(tc, "expectedOutput", ""),
                            JsonUtil.str(tc, "formatter", "SCALAR"),
                            JsonUtil.boolVal(tc, "hidden", false)
                    ));
                }
                Problem prob = new Problem(
                        JsonUtil.str(p, "id", ""),
                        JsonUtil.str(p, "title", ""),
                        JsonUtil.str(p, "difficulty", "EASY"),
                        JsonUtil.str(p, "topic", "General"),
                        JsonUtil.str(p, "description", ""),
                        JsonUtil.str(p, "starterCode", ""),
                        JsonUtil.str(p, "methodSignature", ""),
                        toStringList(JsonUtil.listVal(p, "hints")),
                        toStringList(JsonUtil.listVal(p, "tags")),
                        tcs,
                        JsonUtil.boolVal(p, "approved", true),
                        JsonUtil.str(p, "createdBy", "prof_maya")
                );
                problems.put(prob.id(), prob);
            }

            for (Object item : JsonUtil.listVal(root, "auditLogs")) {
                Map<String, Object> a = (Map<String, Object>) item;
                auditLogs.add(new AuditLog(
                        JsonUtil.str(a, "id", ""),
                        JsonUtil.str(a, "actor", ""),
                        JsonUtil.str(a, "action", ""),
                        JsonUtil.str(a, "target", ""),
                        JsonUtil.str(a, "timestamp", "")
                ));
            }

            if (users.isEmpty() || problems.isEmpty()) {
                seedDefaults();
                saveToDisk();
            }
        } catch (Exception e) {
            seedDefaults();
            saveToDisk();
        }
    }

    private static List<String> toStringList(List<Object> list) {
        List<String> out = new ArrayList<>();
        for (Object o : list) {
            out.add(String.valueOf(o));
        }
        return out;
    }
}
