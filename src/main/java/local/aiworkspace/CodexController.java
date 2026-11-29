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
        return call("thread/list", Map.of("limit", 50, "modelProviders", List.of(), "sourceKinds", List.of("cli", "vscode", "appServer", "exec", "unknown")));
    }
    public record ChatMessage(String role, String text) {}
    public record History(List<ChatMessage> messages, boolean hasMore) {}

    @GetMapping("/threads/{id}/messages") public History messages(@PathVariable String id) {
        try { UUID.fromString(id); } catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "대화 ID가 올바르지 않습니다."); }
        return extractMessages(call("thread/turns/list", Map.of("threadId", id, "limit", 20, "itemsView", "full")));
    }
    static History extractMessages(JsonNode data) {
        List<JsonNode> turns = new ArrayList<>(); data.path("data").forEach(turns::add); Collections.reverse(turns);
        List<ChatMessage> messages = new ArrayList<>();
        for (JsonNode turn : turns) for (JsonNode item : turn.path("items")) {
            String type = item.path("type").asText();
            if (type.equals("agentMessage") && !item.path("text").asText().isBlank()) messages.add(new ChatMessage("assistant", item.path("text").asText()));
            if (type.equals("userMessage")) {
                List<String> texts = new ArrayList<>();
                for (JsonNode content : item.path("content")) if (content.path("type").asText().equals("text")) texts.add(content.path("text").asText());
                if (!texts.isEmpty()) messages.add(new ChatMessage("user", String.join("\n", texts)));
            }
        }
        return new History(messages, !data.path("nextCursor").isNull() && !data.path("nextCursor").isMissingNode());
    }
    private JsonNode call(String method, Map<String, Object> params) {
        Process process = null;
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            process = new ProcessBuilder(findCodex(), "app-server").redirectError(ProcessBuilder.Redirect.DISCARD).start();
            Process running = process;
            Future<JsonNode> response = executor.submit(() -> query(running, method, params));
            return response.get(20, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Codex 대화를 불러오지 못했습니다. Codex 설치 및 로그인 상태를 확인하세요.");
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
    private JsonNode query(Process process, String method, Map<String, Object> params) throws IOException {
        try (var writer = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
             var reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            send(writer, Map.of("id", 1, "method", "initialize", "params", Map.of("clientInfo", Map.of("name", "ai_workspace", "title", "AI Workspace", "version", "0.1.0"))));
            for (String line; (line = reader.readLine()) != null;) {
                JsonNode message = mapper.readTree(line);
                if (message.path("id").asInt(-1) == 1) {
                    if (message.has("error")) throw new IOException("Codex initialization failed");
                    send(writer, Map.of("method", "initialized"));
                    send(writer, Map.of("id", 2, "method", method, "params", params));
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
