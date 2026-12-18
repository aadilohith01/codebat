package com.codebat.judge;

import com.codebat.model.Models.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Isolated Java submission runner. Compiles learner code in a temporary directory
 * and executes visible + hidden test cases inside a separate JVM with memory and
 * execution-time limits after running static security checks.
 */
public class JavaSandboxJudge {

    private static final int MAX_CODE_CHARS = 20_000;
    private static final long TIMEOUT_SECONDS = 4;
    private static final int MAX_OUTPUT_CHARS = 8_000;

    private static final List<ForbiddenRule> FORBIDDEN_RULES = List.of(
            new ForbiddenRule(Pattern.compile("\\bRuntime\\b"), "java.lang.Runtime is blocked in sandboxed execution."),
            new ForbiddenRule(Pattern.compile("\\bProcessBuilder\\b"), "Process spawning is blocked in sandboxed execution."),
            new ForbiddenRule(Pattern.compile("java\\.io\\.(File|FileWriter|FileReader|FileInputStream|FileOutputStream)"), "Filesystem I/O is blocked in sandboxed execution."),
            new ForbiddenRule(Pattern.compile("java\\.nio\\.file"), "java.nio.file is blocked in sandboxed execution."),
            new ForbiddenRule(Pattern.compile("java\\.net\\."), "Networking is blocked in sandboxed execution."),
            new ForbiddenRule(Pattern.compile("java\\.lang\\.reflect"), "Reflection is blocked in sandboxed execution."),
            new ForbiddenRule(Pattern.compile("System\\s*\\.\\s*(exit|getenv|getProperty|setProperty|load|loadLibrary)"), "Restricted System calls are blocked in sandboxed execution."),
            new ForbiddenRule(Pattern.compile("Class\\s*\\.\\s*forName"), "Dynamic class loading is blocked in sandboxed execution.")
    );

    public Submission evaluate(String submissionId, String userId, Problem problem, String code, boolean runHidden) {
        long startAll = System.currentTimeMillis();
        String safeCode = code == null ? "" : code;

        String securityViolation = checkSecurity(safeCode);
        if (securityViolation != null) {
            return new Submission(
                    submissionId, userId, problem.id(), safeCode, "SECURITY_BLOCKED",
                    0, 0, System.currentTimeMillis() - startAll,
                    securityViolation, List.of(), null, Instant.now().toString()
            );
        }

        List<TestCase> casesToRun = problem.testCases().stream()
                .filter(tc -> runHidden || !tc.hidden())
                .toList();

        Path workDir = null;
        try {
            workDir = Files.createTempDirectory("codebat-judge-");
            String normalizedCode = normalizeSolutionCode(safeCode);
            Files.writeString(workDir.resolve("Solution.java"), normalizedCode, StandardCharsets.UTF_8);
            Files.writeString(workDir.resolve("TestRunner.java"), generateRunner(casesToRun), StandardCharsets.UTF_8);

            ExecResult compileRes = runProcess(workDir, List.of(
                    resolveJavaTool("javac"), "-encoding", "UTF-8", "Solution.java", "TestRunner.java"
            ), TIMEOUT_SECONDS);

            if (compileRes.timedOut) {
                return new Submission(
                        submissionId, userId, problem.id(), safeCode, "TIMEOUT",
                        0, casesToRun.size(), System.currentTimeMillis() - startAll,
                        "Compilation timed out.", List.of(), null, Instant.now().toString()
                );
            }

            if (compileRes.exitCode != 0) {
                return new Submission(
                        submissionId, userId, problem.id(), safeCode, "COMPILE_ERROR",
                        0, casesToRun.size(), System.currentTimeMillis() - startAll,
                        truncate(compileRes.output), List.of(), null, Instant.now().toString()
                );
            }

            ExecResult runRes = runProcess(workDir, List.of(
                    resolveJavaTool("java"), "-Xmx64m", "-cp", workDir.toAbsolutePath().toString(), "TestRunner"
            ), TIMEOUT_SECONDS);

            if (runRes.timedOut) {
                return new Submission(
                        submissionId, userId, problem.id(), safeCode, "TIMEOUT",
                        0, casesToRun.size(), System.currentTimeMillis() - startAll,
                        "Execution exceeded the " + TIMEOUT_SECONDS + "s time limit (possible infinite loop).",
                        List.of(), null, Instant.now().toString()
                );
            }

            List<TestResult> results = parseTestResults(casesToRun, runRes.output);
            int passed = (int) results.stream().filter(TestResult::passed).count();
            String status = (!results.isEmpty() && passed == casesToRun.size() && runRes.exitCode == 0)
                    ? "PASSED" : "FAILED";

            String consoleOut = extractUserLogs(runRes.output);
            return new Submission(
                    submissionId, userId, problem.id(), safeCode, status,
                    passed, casesToRun.size(), System.currentTimeMillis() - startAll,
                    consoleOut, results, null, Instant.now().toString()
            );
        } catch (Exception e) {
            return new Submission(
                    submissionId, userId, problem.id(), safeCode, "COMPILE_ERROR",
                    0, casesToRun.size(), System.currentTimeMillis() - startAll,
                    "Judge error: " + e.getMessage(), List.of(), null, Instant.now().toString()
            );
        } finally {
            deleteRecursively(workDir);
        }
    }

    public String checkSecurity(String code) {
        if (code.length() > MAX_CODE_CHARS) {
            return "Submission exceeds max size of " + MAX_CODE_CHARS + " characters.";
        }
        if (code.contains("package ")) {
            return "Package declarations are not permitted in Solution.java; please use the default package.";
        }
        for (ForbiddenRule rule : FORBIDDEN_RULES) {
            if (rule.pattern.matcher(code).find()) {
                return "Security policy blocked submission: " + rule.message;
            }
        }
        return null;
    }

    private String normalizeSolutionCode(String code) {
        if (!code.contains("import ")) {
            return "import java.util.*;\n" + code;
        }
        return code;
    }

    private String generateRunner(List<TestCase> cases) {
        StringBuilder sb = new StringBuilder();
        sb.append("import java.util.*;\n");
        sb.append("import java.nio.charset.StandardCharsets;\n\n");
        sb.append("public class TestRunner {\n");
        sb.append("    private static String fmt(Object val, String type) {\n");
        sb.append("        if (val == null) return \"null\";\n");
        sb.append("        if (\"INT_ARRAY\".equals(type) && val instanceof int[] arr) return Arrays.toString(arr);\n");
        sb.append("        if (\"STRING_ARRAY\".equals(type) && val instanceof String[] arr) return Arrays.toString(arr);\n");
        sb.append("        if (val instanceof int[] arr) return Arrays.toString(arr);\n");
        sb.append("        if (val instanceof long[] arr) return Arrays.toString(arr);\n");
        sb.append("        if (val instanceof double[] arr) return Arrays.toString(arr);\n");
        sb.append("        if (val instanceof boolean[] arr) return Arrays.toString(arr);\n");
        sb.append("        if (val instanceof Object[] arr) return Arrays.deepToString(arr);\n");
        sb.append("        return String.valueOf(val);\n");
        sb.append("    }\n\n");
        sb.append("    private static String b64(String s) {\n");
        sb.append("        return Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8));\n");
        sb.append("    }\n\n");
        sb.append("    public static void main(String[] args) {\n");

        for (int i = 0; i < cases.size(); i++) {
            TestCase tc = cases.get(i);
            sb.append("        {\n");
            sb.append("            long t0 = System.nanoTime();\n");
            sb.append("            String actual = \"\";\n");
            sb.append("            try {\n");
            sb.append("                Object res = ").append(tc.javaAssertionExpression()).append(";\n");
            sb.append("                actual = fmt(res, \"").append(escapeJava(tc.formatter())).append("\");\n");
            sb.append("            } catch (Throwable ex) {\n");
            sb.append("                actual = ex.getClass().getSimpleName() + \": \" + ex.getMessage();\n");
            sb.append("            }\n");
            sb.append("            long ms = Math.max(1L, (System.nanoTime() - t0) / 1_000_000L);\n");
            sb.append("            boolean ok = actual.equals(\"").append(escapeJava(tc.expectedOutput())).append("\");\n");
            sb.append("            System.out.println(\"__CB_TEST__|\" + \"").append(escapeJava(tc.id())).append("\" + \"|\" + ok + \"|\" + ms + \"|\" + b64(actual));\n");
            sb.append("        }\n");
        }

        sb.append("    }\n");
        sb.append("}\n");
        return sb.toString();
    }

    private List<TestResult> parseTestResults(List<TestCase> cases, String output) {
        Map<String, TestCase> byId = new LinkedHashMap<>();
        for (TestCase tc : cases) byId.put(tc.id(), tc);

        Map<String, TestResult> parsed = new LinkedHashMap<>();
        for (String line : output.split("\\R")) {
            if (!line.startsWith("__CB_TEST__|")) continue;
            String[] parts = line.split("\\|", 5);
            if (parts.length < 5) continue;
            String id = parts[1];
            TestCase tc = byId.get(id);
            if (tc == null) continue;
            boolean ok = Boolean.parseBoolean(parts[2]);
            long ms = 1;
            try { ms = Long.parseLong(parts[3]); } catch (NumberFormatException ignored) {}
            String actual = new String(Base64.getDecoder().decode(parts[4]), StandardCharsets.UTF_8);
            parsed.put(id, new TestResult(tc.id(), tc.label(), tc.hidden(), ok, tc.expectedOutput(), actual, ms));
        }

        List<TestResult> ordered = new ArrayList<>();
        for (TestCase tc : cases) {
            TestResult tr = parsed.get(tc.id());
            if (tr != null) {
                ordered.add(tr);
            } else {
                ordered.add(new TestResult(tc.id(), tc.label(), tc.hidden(), false, tc.expectedOutput(), "No output produced", 0));
            }
        }
        return ordered;
    }

    private String extractUserLogs(String output) {
        StringBuilder sb = new StringBuilder();
        for (String line : output.split("\\R")) {
            if (!line.startsWith("__CB_TEST__|")) {
                sb.append(line).append('\n');
            }
        }
        return truncate(sb.toString().trim());
    }

    private ExecResult runProcess(Path workDir, List<String> cmd, long timeoutSec) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(workDir.toFile());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        boolean finished = process.waitFor(timeoutSec, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            return new ExecResult(-1, "", true);
        }
        String out = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ExecResult(process.exitValue(), out, false);
    }

    private String resolveJavaTool(String toolName) {
        boolean isWin = System.getProperty("os.name", "").toLowerCase().contains("win");
        String exe = isWin ? toolName + ".exe" : toolName;
        String javaHome = System.getProperty("java.home");
        if (javaHome != null) {
            Path candidate = Path.of(javaHome, "bin", exe);
            if (Files.exists(candidate)) {
                return candidate.toAbsolutePath().toString();
            }
        }
        return exe;
    }

    private static String escapeJava(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
    }

    private static String truncate(String s) {
        if (s == null) return "";
        return s.length() <= MAX_OUTPUT_CHARS ? s : s.substring(0, MAX_OUTPUT_CHARS) + "\n... [output truncated]";
    }

    private static void deleteRecursively(Path dir) {
        if (dir == null || !Files.exists(dir)) return;
        try (var stream = Files.walk(dir)) {
            stream.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException ignored) {}
            });
        } catch (IOException ignored) {}
    }

    private record ForbiddenRule(Pattern pattern, String message) {}
    private record ExecResult(int exitCode, String output, boolean timedOut) {}
}
