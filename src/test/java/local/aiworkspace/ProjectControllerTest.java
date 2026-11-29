package local.aiworkspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class ProjectControllerTest {
    @TempDir Path directory;
    @Test void projectCanBeSavedEditedAndRemovedWithoutDeletingFolder() throws Exception {
        var mapper = new ObjectMapper();
        var dataDir = directory.resolve("data");
        var projectDir = Files.createDirectory(directory.resolve("project"));
        var controller = new ProjectController(mapper, dataDir.toString());
        var project = controller.create(new ProjectController.Project(null, "프로젝트", projectDir.toString(), "설명"));
        controller.update(project.id(), new ProjectController.Project(null, "수정", projectDir.toString(), "새 설명"));
        var reloaded = new ProjectController(mapper, dataDir.toString());
        assertEquals("수정", reloaded.list().get(0).name());
        reloaded.remove(project.id());
        assertTrue(Files.isDirectory(projectDir));
        assertTrue(new ProjectController(mapper, dataDir.toString()).list().isEmpty());
    }
    @Test void rejectsRelativeOrMissingFolders() throws Exception {
        var controller = new ProjectController(new ObjectMapper(), directory.toString());
        assertThrows(ResponseStatusException.class, () -> controller.create(new ProjectController.Project(null, "이름", "relative", "")));
        assertTrue(controller.list().isEmpty());
    }
}
