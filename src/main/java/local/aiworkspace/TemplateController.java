package local.aiworkspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

@RestController
@RequestMapping("/api/templates")
public class TemplateController {
    private final ObjectMapper mapper;
    private final Path file;
    private final List<Template> templates;

    public record Template(String id, String cat, String title, String when, String pattern,
                           String env, String example, String prompt, String done, boolean favorite) {
        public Template(String id, String cat, String title, String when, String pattern, String env, String example, String prompt, String done) {
            this(id, cat, title, when, pattern, env, example, prompt, done, false);
        }
    }
    public record FavoriteRequest(Boolean favorite) {}

    public TemplateController(ObjectMapper mapper, @Value("${workspace.data-dir:data}") String dataDir) throws IOException {
        this.mapper = mapper;
        this.file = Path.of(dataDir, "templates.json");
        var type = new TypeReference<List<Template>>() {};
        if (Files.exists(file)) templates = new ArrayList<>(mapper.readValue(file.toFile(), type));
        else try (var input = getClass().getResourceAsStream("/templates.json")) {
            templates = new ArrayList<>(mapper.readValue(input, type));
        }
        for (String resource : List.of("/common-template.json", "/generator-template.json")) try (var input = getClass().getResourceAsStream(resource)) {
            Template bundled = mapper.readValue(input, Template.class);
            if (templates.stream().noneMatch(template -> bundled.id().equals(template.id()))) templates.add(bundled);
        }
    }

    @GetMapping public synchronized List<Template> list() { return List.copyOf(templates); }

    @PostMapping public synchronized Template create(@RequestBody Template t) throws IOException {
        validate(t);
        var created = new Template(UUID.randomUUID().toString(), t.cat(), t.title(), t.when(), t.pattern(), t.env(), t.example(), t.prompt(), t.done());
        var next = new ArrayList<>(templates);
        next.add(created); save(next); templates.add(created); return created;
    }

    @PutMapping("/{id}") public synchronized Template update(@PathVariable String id, @RequestBody Template t) throws IOException {
        validate(t);
        for (int i = 0; i < templates.size(); i++) if (templates.get(i).id().equals(id)) {
            var updated = new Template(id, t.cat(), t.title(), t.when(), t.pattern(), t.env(), t.example(), t.prompt(), t.done(), templates.get(i).favorite());
            var next = new ArrayList<>(templates);
            next.set(i, updated); save(next); templates.set(i, updated); return updated;
        }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    @PutMapping("/{id}/favorite") public synchronized Template setFavorite(@PathVariable String id, @RequestBody FavoriteRequest input) throws IOException {
        if (input.favorite() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "즐겨찾기 상태가 필요합니다.");
        for (int i = 0; i < templates.size(); i++) if (templates.get(i).id().equals(id)) {
            var t = templates.get(i);
            var updated = new Template(t.id(), t.cat(), t.title(), t.when(), t.pattern(), t.env(), t.example(), t.prompt(), t.done(), input.favorite());
            var next = new ArrayList<>(templates); next.set(i, updated); save(next); templates.set(i, updated); return updated;
        }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    private void validate(Template t) {
        if (t.title() == null || t.title().isBlank() || t.prompt() == null || t.prompt().isBlank())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "제목과 본문을 입력하세요.");
    }
    private void save(List<Template> next) throws IOException {
        JsonStorage.write(mapper, file, next);
    }
}
