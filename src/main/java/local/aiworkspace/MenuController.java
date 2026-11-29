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
@RequestMapping("/api/menus")
public class MenuController {
    public record Menu(String id, String label, String icon, boolean visible) {}
    private static final List<Menu> DEFAULTS = List.of(new Menu("home", "대시보드", "◫", true), new Menu("templates", "템플릿 관리", "▤", true), new Menu("tasks", "작업 관리", "◷", true), new Menu("settings", "설정", "⚙", true));
    private final ObjectMapper mapper;
    private final Path file;
    private List<Menu> menus;

    public MenuController(ObjectMapper mapper, @Value("${workspace.data-dir:data}") String dataDir) throws IOException {
        this.mapper = mapper;
        file = Path.of(dataDir, "menus.json");
        menus = Files.exists(file) ? mapper.readValue(file.toFile(), new TypeReference<List<Menu>>() {}) : DEFAULTS;
    }

    @GetMapping public synchronized List<Menu> list() { return List.copyOf(menus); }

    @PutMapping public synchronized List<Menu> update(@RequestBody List<Menu> proposed) throws IOException {
        var ids = new HashSet<String>();
        for (var menu : proposed) {
            if (menu == null || menu.id() == null || menu.label() == null || menu.label().isBlank() || menu.label().length() > 30 || !ids.add(menu.id())) throw invalid();
        }
        if (!ids.equals(Set.of("home", "templates", "tasks", "settings")) || proposed.stream().noneMatch(m -> m.id().equals("settings") && m.visible())) throw invalid();
        var next = proposed.stream().map(m -> new Menu(m.id(), m.label().trim(), DEFAULTS.stream().filter(d -> d.id().equals(m.id())).findFirst().orElseThrow().icon(), m.visible())).toList();
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "menus-", ".tmp");
        try { mapper.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), next); Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING); }
        finally { Files.deleteIfExists(temp); }
        menus = next;
        return menus;
    }
    private ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST, "메뉴 구성이 올바르지 않습니다."); }
}
