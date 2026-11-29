package local.aiworkspace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

@RestController
@RequestMapping("/api/codex")
public class CodexController {
    private final ObjectMapper mapper;
    public CodexController(ObjectMapper mapper) { this.mapper = mapper; }

    @GetMapping("/threads") public JsonNode threads() {
        Process process = null;
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            process = new ProcessBuilder(findCodex(), "app-server").redirectError(ProcessBuilder.Redirect.DISCARD).start();
            Process running = process;
            Future<JsonNode> response = executor.submit(() -> query(running));
            return response.get(20, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Codex 대화 목록을 불러오지 못했습니다. Codex 설치 및 로그인 상태를 확인하세요.");
        } finally {
            if (process != null) process.destroyForcibly();
            executor.shutdownNow();
        }
    }
    private String findCodex() throws IOException, InterruptedException {
        if (!System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")) return "codex";
        Process where = new ProcessBuilder("where.exe", "codex").redirectError(ProcessBuilder.Redirect.DISCARD).start();
        List<String> paths;
        try (var reader = where.inputReader(StandardCharsets.UTF_8)) { paths = reader.lines().toList(); }
        where.waitFor(3, TimeUnit.SECONDS);
        return paths.stream().filter(p -> p.toLowerCase(Locale.ROOT).contains("windowsapps") && p.toLowerCase(Locale.ROOT).endsWith("codex.exe") && Files.isRegularFile(Path.of(p))).findFirst()
            .orElseThrow(() -> new IOException("Codex desktop executable not found"));
    }
    private JsonNode query(Process process) throws IOException {
        try (var writer = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
             var reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            send(writer, Map.of("id", 1, "method", "initialize", "params", Map.of("clientInfo", Map.of("name", "ai_workspace", "title", "AI Workspace", "version", "0.1.0"))));
            for (String line; (line = reader.readLine()) != null;) {
                JsonNode message = mapper.readTree(line);
                if (message.path("id").asInt(-1) == 1) {
                    if (message.has("error")) throw new IOException("Codex initialization failed");
                    send(writer, Map.of("method", "initialized"));
                    send(writer, Map.of("id", 2, "method", "thread/list", "params", Map.of("limit", 50, "modelProviders", List.of(), "sourceKinds", List.of("cli", "vscode", "appServer", "exec", "unknown"))));
                } else if (message.path("id").asInt(-1) == 2) {
                    if (message.has("error")) throw new IOException("Codex list failed");
                    return message.path("result");
                }
            }
            throw new EOFException("Codex server closed");
        }
    }
    private void send(BufferedWriter writer, Object value) throws IOException { writer.write(mapper.writeValueAsString(value)); writer.newLine(); writer.flush(); }
}
