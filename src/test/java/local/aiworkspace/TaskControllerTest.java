package local.aiworkspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class TaskControllerTest {
    @TempDir Path directory;
    @Test void savesSnapshotAsUnexecutedAndReloadsIt() throws Exception {
        var mapper = new ObjectMapper();
        var controller = new TaskController(mapper, directory.toString());
        var task = controller.create(new TaskController.Task(null, "요청", "01", "요청 내용", "COMPLETED", null));
        assertEquals("DRAFT", task.status());
        var reloaded = new TaskController(mapper, directory.toString());
        assertEquals(task.id(), reloaded.list().get(0).id());
        assertEquals("요청 내용", reloaded.list().get(0).prompt());
    }
}
