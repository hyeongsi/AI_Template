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
    public record Task(String id, String title, String templateId, String prompt, String status, String createdAt, String threadId, String threadTitle) {}
    public record ThreadSelection(String threadId, String threadTitle) {}
    public record DraftUpdate(String title, String prompt) {}
    private final ObjectMapper mapper;
    private final Path file;
    private final List<Task> tasks;
    public TaskController(ObjectMapper mapper, @Value("${workspace.data-dir:data}") String dataDir) throws IOException {
        this.mapper = mapper;
        file = Path.of(dataDir, "tasks.json");
        tasks = Files.exists(file) ? new ArrayList<>(mapper.readValue(file.toFile(), new TypeReference<List<Task>>() {})) : new ArrayList<>();
    }
    @GetMapping public synchronized List<Task> list() { var copy = new ArrayList<>(tasks); Collections.reverse(copy); return copy; }
    synchronized Task requireTask(String id) {
        return tasks.stream().filter(task -> task.id().equals(id)).findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "작업을 찾을 수 없습니다."));
    }
    @PostMapping public synchronized Task create(@RequestBody Task input) throws IOException {
        if (input.title() == null || input.title().isBlank() || input.prompt() == null || input.prompt().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "제목과 요청문을 입력하세요.");
        var task = new Task(UUID.randomUUID().toString(), input.title().trim(), input.templateId(), input.prompt(), "DRAFT", Instant.now().toString(), null, null);
        var next = new ArrayList<>(tasks); next.add(task);
        save(next); tasks.add(task); return task;
    }
    @PutMapping("/{id}/thread") public synchronized Task selectThread(@PathVariable String id, @RequestBody ThreadSelection selection) throws IOException {
        if (selection.threadId() == null || selection.threadTitle() == null || selection.threadTitle().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "대화를 선택하세요.");
        try { UUID.fromString(selection.threadId()); } catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "대화 ID가 올바르지 않습니다."); }
        for (int i = 0; i < tasks.size(); i++) if (tasks.get(i).id().equals(id)) {
            var original = tasks.get(i);
            if (!original.status().equals("DRAFT")) throw new ResponseStatusException(HttpStatus.CONFLICT, "실행 전 작업만 대화를 변경할 수 있습니다.");
            var updated = new Task(original.id(), original.title(), original.templateId(), original.prompt(), original.status(), original.createdAt(), selection.threadId(), selection.threadTitle().trim());
            var next = new ArrayList<>(tasks); next.set(i, updated); save(next); tasks.set(i, updated); return updated;
        }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    @PutMapping("/{id}/draft") public synchronized Task updateDraft(@PathVariable String id, @RequestBody DraftUpdate input) throws IOException {
        if (input.title() == null || input.title().isBlank() || input.prompt() == null || input.prompt().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "제목과 요청문을 입력하세요.");
        for (int i = 0; i < tasks.size(); i++) if (tasks.get(i).id().equals(id)) {
            var original = tasks.get(i);
            if (!"DRAFT".equals(original.status())) throw new ResponseStatusException(HttpStatus.CONFLICT, "실행 전 작업만 편집할 수 있습니다.");
            var updated = new Task(original.id(), input.title().trim(), original.templateId(), input.prompt(), original.status(), original.createdAt(), original.threadId(), original.threadTitle());
            var next = new ArrayList<>(tasks); next.set(i, updated); save(next); tasks.set(i, updated); return updated;
        }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    private void save(List<Task> next) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "tasks-", ".tmp");
        try { mapper.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), next); Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING); }
        finally { Files.deleteIfExists(temp); }
    }
}
