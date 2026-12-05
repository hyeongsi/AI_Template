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

    @GetMapping("/threads") public JsonNode threads(@RequestParam(required = false) String cursor, @RequestParam(required = false) String search) {
        return call("thread/list", threadListParams(cursor, search));
    }
    static Map<String, Object> threadListParams(String cursor, String search) {
        validateCursor(cursor);
        Map<String, Object> params = new HashMap<>(Map.of("limit", 50, "modelProviders", List.of(), "sourceKinds", List.of("cli", "vscode", "appServer", "exec", "unknown")));
        if (cursor != null) params.put("cursor", cursor);
        if (search != null && !search.isBlank()) {
            if (search.length() > 200) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "검색어는 200자 이하여야 합니다.");
            params.put("searchTerm", search.trim());
        }
        return params;
    }
    @GetMapping("/sandbox-readiness") public JsonNode sandboxReadiness() {
        if (!System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")) return mapper.createObjectNode().put("status", "notRequired");
        return call("windowsSandbox/readiness", Map.of());
    }
    public record ChatMessage(String role, String text) {}
    public record History(List<ChatMessage> messages, boolean hasMore, String nextCursor) {}
    public record Availability(String status, String message) {}

    @PostMapping("/threads/{id}/availability") public Availability availability(@PathVariable String id) {
        try { UUID.fromString(id); } catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "대화 ID가 올바르지 않습니다."); }
        try {
            call("thread/resume", Map.of("threadId", id, "excludeTurns", true));
            return new Availability("available_at_check", "확인 시점에 재개할 수 있었습니다. 실행 전 다시 확인해야 합니다.");
        } catch (ResponseStatusException e) {
            if (e.getCause() instanceof RpcFailure failure && failure.isWriterConflict()) return new Availability("in_use", "이 대화는 다른 Codex 프로세스에서 열려 있어 직접 실행할 수 없습니다.");
            return new Availability("unknown", "대화 재개 가능 여부를 확인하지 못했습니다. 잠시 후 다시 시도하세요.");
        }
    }
    static class RpcFailure extends IOException {
        RpcFailure(String message) { super(message); }
        boolean isWriterConflict() { return getMessage() != null && getMessage().contains("already has an active writer"); }
    }
    static class CodexLookupFailure extends IOException {
        CodexLookupFailure(String message) { super(message); }
    }

    @GetMapping("/threads/{id}/messages") public History messages(@PathVariable String id, @RequestParam(required = false) String cursor) {
        try { UUID.fromString(id); } catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "대화 ID가 올바르지 않습니다."); }
        validateCursor(cursor);
        Map<String, Object> params = new HashMap<>(Map.of("threadId", id, "limit", 20, "itemsView", "full", "sortDirection", "desc"));
        if (cursor != null) params.put("cursor", cursor);
        return extractMessages(call("thread/turns/list", params));
    }
    private static void validateCursor(String cursor) {
        if (cursor != null && (cursor.isBlank() || cursor.length() > 4096)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "대화 위치가 올바르지 않습니다.");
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
        String nextCursor = data.path("nextCursor").isTextual() && !data.path("nextCursor").asText().isBlank() ? data.path("nextCursor").asText() : null;
        return new History(messages, nextCursor != null, nextCursor);
    }
    private JsonNode call(String method, Map<String, Object> params) {
        Process process = null;
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            process = new ProcessBuilder(findCodex(), "app-server").redirectError(ProcessBuilder.Redirect.DISCARD).start();
            Process running = process;
            Future<JsonNode> response = executor.submit(() -> query(running, method, params));
            return response.get(20, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Codex 요청을 처리하지 못했습니다.", e.getCause());
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Codex 대화를 불러오지 못했습니다. Codex 설치 및 로그인 상태를 확인하세요.", e);
        } finally {
            if (process != null) process.destroyForcibly();
            executor.shutdownNow();
        }
    }
    String findCodex() throws IOException, InterruptedException {
        if (!System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")) return "codex";
        Process where = new ProcessBuilder("where.exe", "codex").redirectError(ProcessBuilder.Redirect.DISCARD).start();
        List<String> paths = readLookupOutput(where, 3);
        Optional<String> onPath = paths.stream().filter(p -> p.toLowerCase(Locale.ROOT).contains("windowsapps") && p.toLowerCase(Locale.ROOT).endsWith("codex.exe") && Files.isRegularFile(Path.of(p))).findFirst();
        if (onPath.isPresent()) return onPath.get();
        // A running server can retain an obsolete PATH after the desktop package updates.
        Process packageQuery = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", "[Console]::OutputEncoding = [System.Text.Encoding]::UTF8; (Get-AppxPackage -Name 'OpenAI.Codex').InstallLocation").redirectError(ProcessBuilder.Redirect.DISCARD).start();
        for (String location : readLookupOutput(packageQuery, 10)) {
            if (location.isBlank()) continue;
            Path executable = Path.of(location.trim(), "app", "resources", "codex.exe");
            if (Files.isRegularFile(executable)) return executable.toString();
        }
        throw new CodexLookupFailure("Codex desktop executable not found");
    }
    static List<String> readLookupOutput(Process process, long timeoutSeconds) throws IOException, InterruptedException {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        Future<List<String>> output = executor.submit(() -> {
            try (var reader = process.inputReader(StandardCharsets.UTF_8)) {
                List<String> lines = reader.lines().toList();
                process.waitFor();
                return lines;
            }
        });
        try { return output.get(timeoutSeconds, TimeUnit.SECONDS); }
        catch (TimeoutException e) { throw new CodexLookupFailure("Codex executable lookup timed out"); }
        catch (ExecutionException e) { throw new IOException("Codex executable lookup failed", e.getCause()); }
        finally { if (process.isAlive()) process.destroyForcibly(); output.cancel(true); executor.shutdownNow(); }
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
                    if (message.has("error")) throw new RpcFailure(message.path("error").path("message").asText());
                    return message.path("result");
                }
            }
            throw new EOFException("Codex server closed");
        }
    }
    private void send(BufferedWriter writer, Object value) throws IOException { writer.write(mapper.writeValueAsString(value)); writer.newLine(); writer.flush(); }
}
