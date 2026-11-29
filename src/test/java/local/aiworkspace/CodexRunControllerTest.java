package local.aiworkspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CodexRunControllerTest {
    @TempDir Path directory;
    @Test void reportsStartupFailureAndRejectsInvalidFolder() throws Exception {
        var tasks = new TaskController(new ObjectMapper(), directory.toString());
        var task = tasks.create(new TaskController.Task(null, "요청", "01", "내용", null, null, null, null));
        var codex = mock(CodexController.class);
        when(codex.findCodex()).thenReturn(directory.resolve("not-a-codex-executable").toString());
        var runner = new CodexRunController(new ObjectMapper(), tasks, codex);
        try {
            assertThrows(ResponseStatusException.class, () -> runner.start(task.id(), new CodexRunController.RunRequest("not-an-absolute-path")));
            runner.start(task.id(), new CodexRunController.RunRequest(directory.toString()));
            long deadline = System.nanoTime() + 3_000_000_000L;
            while (runner.status(task.id()).status().equals("STARTING") && System.nanoTime() < deadline) Thread.sleep(10);
            var result = runner.status(task.id());
            assertEquals("FAILED", result.status());
            assertNotNull(result.error());
        } finally { runner.shutdown(); }
    }
}
