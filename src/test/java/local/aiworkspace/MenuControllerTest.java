package local.aiworkspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;
import java.nio.file.Path;
import java.util.ArrayList;
import static org.junit.jupiter.api.Assertions.*;

class MenuControllerTest {
    @TempDir Path directory;
    @Test void persistsOrderNamesAndVisibility() throws Exception {
        var mapper = new ObjectMapper();
        var service = new MenuController(mapper, directory.toString());
        var updated = new ArrayList<>(service.list());
        var home = updated.remove(0);
        updated.add(1, new MenuController.Menu(home.id(), "홈", home.icon(), false));
        service.update(updated);
        var reloaded = new MenuController(mapper, directory.toString()).list();
        assertEquals("templates", reloaded.get(0).id());
        assertEquals("홈", reloaded.get(1).label());
        assertFalse(reloaded.get(1).visible());
    }
    @Test void settingsCannotBeHidden() throws Exception {
        var service = new MenuController(new ObjectMapper(), directory.toString());
        var updated = new ArrayList<>(service.list());
        updated.set(3, new MenuController.Menu("settings", "설정", "⚙", false));
        assertThrows(ResponseStatusException.class, () -> service.update(updated));
    }
}
