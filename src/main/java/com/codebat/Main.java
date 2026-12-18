package com.codebat;

import com.codebat.agent.AgentOrchestrator;
import com.codebat.agent.LlmClient;
import com.codebat.judge.JavaSandboxJudge;
import com.codebat.server.CodeBatServer;
import com.codebat.store.DataStore;

import java.nio.file.Path;

/**
 * Application entrypoint for the CodeBat AI-Powered Java Coding Practice & Chatbot Platform.
 */
public class Main {

    public static void main(String[] args) throws Exception {
        int port = 8080;
        String envPort = System.getenv("CODEBAT_PORT");
        if (envPort != null && !envPort.isBlank()) {
            port = Integer.parseInt(envPort.trim());
        }
        for (int i = 0; i < args.length - 1; i++) {
            if ("--port".equals(args[i])) {
                port = Integer.parseInt(args[i + 1]);
            }
        }

        Path baseDir = Path.of(".").toAbsolutePath().normalize();
        Path webRoot = baseDir.resolve("web");
        Path dbPath = baseDir.resolve("data").resolve("codebat-db.json");

        DataStore store = new DataStore(dbPath);
        JavaSandboxJudge judge = new JavaSandboxJudge();
        LlmClient llmClient = new LlmClient();
        AgentOrchestrator orchestrator = new AgentOrchestrator(store, judge, llmClient);

        CodeBatServer server = new CodeBatServer(port, webRoot, store, judge, orchestrator);
        server.start();

        Runtime.getRuntime().addShutdownHook(new Thread(server::stop));
        System.out.println("====================================================");
        System.out.println(" CodeBat Java AI Agent & Chatbot Platform Running!");
        System.out.println(" Open in browser: http://localhost:" + server.getPort());
        System.out.println(" LLM Mode:        " + llmClient.getConfig().provider());
        System.out.println("====================================================");

        Thread.currentThread().join();
    }
}
