package local.aiworkspace;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/tasks")
public class TaskController {
    public record Task(String id, String title, String templateId, String prompt, String status, String createdAt) {}
    private final ObjectMapper mapper;
    private final Path file;
    private final List<Task> tasks;
    public TaskController(ObjectMapper mapper, @Value("${workspace.data-dir:data}") String dataDir) throws IOException {
        this.mapper = mapper;
        file = Path.of(dataDir, "tasks.json");
        tasks = Files.exists(file) ? new ArrayList<>(mapper.readValue(file.toFile(), new TypeReference<List<Task>>() {})) : new ArrayList<>();
    }
    @GetMapping public synchronized List<Task> list() { var copy = new ArrayList<>(tasks); Collections.reverse(copy); return copy; }
    @PostMapping public synchronized Task create(@RequestBody Task input) throws IOException {
        if (input.title() == null || input.title().isBlank() || input.prompt() == null || input.prompt().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "제목과 요청문을 입력하세요.");
        var task = new Task(UUID.randomUUID().toString(), input.title().trim(), input.templateId(), input.prompt(), "DRAFT", Instant.now().toString());
        var next = new ArrayList<>(tasks); next.add(task);
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "tasks-", ".tmp");
        try { mapper.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), next); Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING); }
        finally { Files.deleteIfExists(temp); }
        tasks.add(task); return task;
    }
}
