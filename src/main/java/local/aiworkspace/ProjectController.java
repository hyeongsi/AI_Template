package local.aiworkspace;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

@RestController
@RequestMapping("/api/projects")
public class ProjectController {
    public record Project(String id, String name, String path, String description) {}
    private final ObjectMapper mapper;
    private final Path file;
    private final List<Project> projects;
    public ProjectController(ObjectMapper mapper, @Value("${workspace.data-dir:data}") String dataDir) throws IOException {
        this.mapper = mapper;
        file = Path.of(dataDir, "projects.json");
        projects = Files.exists(file) ? new ArrayList<>(mapper.readValue(file.toFile(), new TypeReference<List<Project>>() {})) : new ArrayList<>();
    }
    @GetMapping public synchronized List<Project> list() { return List.copyOf(projects); }
    @PostMapping public synchronized Project create(@RequestBody Project input) throws IOException {
        var project = validated(UUID.randomUUID().toString(), input);
        var next = new ArrayList<>(projects); next.add(project); save(next); projects.add(project); return project;
    }
    @PutMapping("/{id}") public synchronized Project update(@PathVariable String id, @RequestBody Project input) throws IOException {
        for (int i = 0; i < projects.size(); i++) if (projects.get(i).id().equals(id)) {
            var project = validated(id, input);
            var next = new ArrayList<>(projects); next.set(i, project); save(next); projects.set(i, project); return project;
        }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public synchronized void remove(@PathVariable String id) throws IOException {
        var next = new ArrayList<>(projects);
        if (!next.removeIf(project -> project.id().equals(id))) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        save(next); projects.removeIf(project -> project.id().equals(id));
    }
    private Project validated(String id, Project input) {
        if (input.name() == null || input.name().isBlank() || input.name().length() > 100 || input.path() == null || input.path().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이름과 폴더를 입력하세요.");
        try {
            Path path = Path.of(input.path());
            if (!path.isAbsolute() || !Files.isDirectory(path)) throw new IllegalArgumentException();
            return new Project(id, input.name().trim(), path.toRealPath().toString(), input.description() == null ? "" : input.description().trim());
        } catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "존재하는 절대 폴더 경로를 입력하세요."); }
    }
    private void save(List<Project> next) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "projects-", ".tmp");
        try { mapper.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), next); Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING); }
        finally { Files.deleteIfExists(temp); }
    }
}
