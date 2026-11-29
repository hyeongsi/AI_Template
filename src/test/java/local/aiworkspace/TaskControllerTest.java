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
        var task = controller.create(new TaskController.Task(null, "요청", "01", "요청 내용", "COMPLETED", null, null, null));
        assertEquals("DRAFT", task.status());
        var reloaded = new TaskController(mapper, directory.toString());
        assertEquals(task.id(), reloaded.list().get(0).id());
        assertEquals("요청 내용", reloaded.list().get(0).prompt());
    }
    @Test void savesConversationSelectionWithoutExecuting() throws Exception {
        var mapper = new ObjectMapper();
        var controller = new TaskController(mapper, directory.toString());
        var task = controller.create(new TaskController.Task(null, "요청", "01", "본문", null, null, null, null));
        String id = "01a22730-8d9a-76d1-847f-8f065c85b33b";
        controller.selectThread(task.id(), new TaskController.ThreadSelection(id, "대화"));
        var loaded = new TaskController(mapper, directory.toString()).list().get(0);
        assertEquals(id, loaded.threadId());
        assertEquals("대화", loaded.threadTitle());
        assertEquals("DRAFT", loaded.status());
    }
}
