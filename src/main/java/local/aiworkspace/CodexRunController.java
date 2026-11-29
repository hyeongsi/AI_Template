package local.aiworkspace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** First execution mode is deliberately read-only; no approval is silently granted. */
@RestController
@RequestMapping("/api/tasks/{taskId}/run")
public class CodexRunController {
    public record RunRequest(String cwd) {}
    public record RunView(String status, String threadId, String output, String error, String cwd) {}
    private static class Run {
        volatile String status = "STARTING", threadId, error;
        volatile Process process;
        final String cwd;
        final StringBuilder output = new StringBuilder();
        Run(String cwd) { this.cwd = cwd; }
        synchronized void append(String value) { int remaining = 100_000 - output.length(); if (remaining > 0) output.append(value, 0, Math.min(remaining, value.length())); }
        synchronized RunView view() { return new RunView(status, threadId, output.toString(), error, cwd); }
    }
    private final Map<String, Run> runs = new ConcurrentHashMap<>();
    private final ExecutorService workers = Executors.newCachedThreadPool();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    private final ObjectMapper mapper;
    private final TaskController tasks;
    private final CodexController codex;
    public CodexRunController(ObjectMapper mapper, TaskController tasks, CodexController codex) { this.mapper = mapper; this.tasks = tasks; this.codex = codex; }

    @PostMapping public synchronized RunView start(@PathVariable String taskId, @RequestBody RunRequest request) {
        var task = tasks.requireTask(taskId);
        if (!"DRAFT".equals(task.status())) throw new ResponseStatusException(HttpStatus.CONFLICT, "실행 전 작업만 실행할 수 있습니다.");
        if (request.cwd() == null || request.cwd().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "작업 폴더를 입력하세요.");
        Path cwd;
        try { cwd = Path.of(request.cwd()); if (!cwd.isAbsolute() || !Files.isDirectory(cwd)) throw new IllegalArgumentException(); cwd = cwd.toRealPath(); }
        catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "존재하는 절대 폴더 경로를 입력하세요."); }
        Run old = runs.get(taskId);
        if (old != null && (old.status.equals("STARTING") || old.status.equals("RUNNING"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 실행 중인 작업입니다.");
        var run = new Run(cwd.toString());
        runs.put(taskId, run);
        workers.submit(() -> execute(run, task.prompt()));
        return run.view();
    }
    @GetMapping public RunView status(@PathVariable String taskId) {
        tasks.requireTask(taskId);
        Run run = runs.get(taskId);
        return run == null ? new RunView("NOT_STARTED", null, "", null, null) : run.view();
    }
    private void execute(Run run, String prompt) {
        ScheduledFuture<?> deadline = timer.schedule(() -> { if (run.status.equals("STARTING") || run.status.equals("RUNNING")) { run.error = "실행 시간이 초과됐습니다."; run.status = "FAILED"; if (run.process != null) run.process.destroyForcibly(); } }, 5, TimeUnit.MINUTES);
        try {
            Process process = new ProcessBuilder(codex.findCodex(), "app-server").redirectError(ProcessBuilder.Redirect.DISCARD).start();
            run.process = process;
            if (run.status.equals("FAILED")) return;
            try (var writer = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
                 var reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                send(writer, Map.of("id",1,"method","initialize","params",Map.of("clientInfo",Map.of("name","ai_workspace","title","AI Workspace","version","0.1.0"))));
                for (String line; (line = reader.readLine()) != null;) {
                    JsonNode event = mapper.readTree(line);
                    if (event.has("id") && event.has("error")) throw new IOException(event.path("error").path("message").asText("Codex 요청 실패"));
                    if (event.path("id").asInt(-1) == 1 && event.has("result")) {
                        send(writer, Map.of("method","initialized"));
                        send(writer, Map.of("id",2,"method","thread/start","params",Map.of("cwd",run.cwd,"approvalPolicy","never","sandbox","read-only")));
                    } else if (event.path("id").asInt(-1) == 2 && event.has("result")) {
                        run.threadId = event.path("result").path("thread").path("id").asText();
                        if (run.threadId.isBlank()) throw new IOException("대화를 생성하지 못했습니다.");
                        send(writer, Map.of("id",3,"method","turn/start","params",Map.of("threadId",run.threadId,"input",List.of(Map.of("type","text","text",prompt)))));
                    } else if (event.path("id").asInt(-1) == 3 && event.has("result")) {
                        if (!run.status.equals("FAILED")) run.status = "RUNNING";
                    } else if (event.path("method").asText().equals("item/agentMessage/delta")) {
                        run.append(event.path("params").path("delta").asText(""));
                    } else if (event.path("method").asText().equals("turn/completed")) {
                        String status = event.path("params").path("turn").path("status").asText();
                        if (run.status.equals("FAILED")) return;
                        if (status.equals("completed")) run.status = "COMPLETED";
                        else { run.status = "FAILED"; run.error = "Codex 실행이 완료되지 않았습니다: " + status; }
                        return;
                    } else if (event.has("id") && event.has("method")) {
                        send(writer, Map.of("id",event.get("id"),"error",Map.of("code",-32000,"message","이 실행에서는 승인 또는 추가 입력을 지원하지 않습니다.")));
                    }
                }
                if (!run.status.equals("FAILED")) { run.status = "FAILED"; run.error = "Codex 연결이 완료 전에 종료됐습니다."; }
            }
        } catch (Exception e) {
            if (!run.status.equals("FAILED")) { run.status = "FAILED"; run.error = "Codex 실행을 시작하거나 완료하지 못했습니다."; }
        } finally { deadline.cancel(false); if (run.process != null) run.process.destroyForcibly(); }
    }
    private void send(BufferedWriter writer, Object value) throws IOException { writer.write(mapper.writeValueAsString(value)); writer.newLine(); writer.flush(); }
    @PreDestroy void shutdown() { runs.values().forEach(run -> { if (run.process != null) run.process.destroyForcibly(); }); workers.shutdownNow(); timer.shutdownNow(); }
}
