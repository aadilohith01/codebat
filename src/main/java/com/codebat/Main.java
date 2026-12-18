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
        String paasPort = System.getenv("PORT");
        String codebatPort = System.getenv("CODEBAT_PORT");
        if (codebatPort != null && !codebatPort.isBlank()) {
            port = Integer.parseInt(codebatPort.trim());
        } else if (paasPort != null && !paasPort.isBlank()) {
            port = Integer.parseInt(paasPort.trim());
        }

        // Bind to 0.0.0.0 automatically in cloud/container environments (when PORT is injected),
        // or 127.0.0.1 for local desktop runs unless CODEBAT_HOST / --host is specified.
        String host = (paasPort != null && !paasPort.isBlank()) ? "0.0.0.0" : "127.0.0.1";
        String envHost = System.getenv("CODEBAT_HOST");
        if (envHost != null && !envHost.isBlank()) {
            host = envHost.trim();
        }

        for (int i = 0; i < args.length - 1; i++) {
            if ("--port".equals(args[i])) {
                port = Integer.parseInt(args[i + 1]);
            } else if ("--host".equals(args[i])) {
                host = args[i + 1];
            }
        }

        Path baseDir = Path.of(".").toAbsolutePath().normalize();
        Path webRoot = baseDir.resolve("web");
        Path dbPath = baseDir.resolve("data").resolve("codebat-db.json");

        DataStore store = new DataStore(dbPath);
        JavaSandboxJudge judge = new JavaSandboxJudge();
        LlmClient llmClient = new LlmClient();
        AgentOrchestrator orchestrator = new AgentOrchestrator(store, judge, llmClient);

        CodeBatServer server = new CodeBatServer(host, port, webRoot, store, judge, orchestrator);
        server.start();

        Runtime.getRuntime().addShutdownHook(new Thread(server::stop));
        String displayHost = "0.0.0.0".equals(server.getHost()) ? "localhost" : server.getHost();
        System.out.println("====================================================");
        System.out.println(" CodeBat Java AI Agent & Chatbot Platform Running!");
        System.out.println(" Bound address:   http://" + server.getHost() + ":" + server.getPort());
        System.out.println(" Open in browser: http://" + displayHost + ":" + server.getPort());
        System.out.println(" LLM Mode:        " + llmClient.getConfig().provider());
        System.out.println("====================================================");

        Thread.currentThread().join();
    }
}
