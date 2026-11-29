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
        var runner = new CodexRunController(new ObjectMapper(), tasks, codex, directory.toString());
        try {
            assertThrows(ResponseStatusException.class, () -> runner.start(task.id(), new CodexRunController.RunRequest("not-an-absolute-path", false)));
            runner.start(task.id(), new CodexRunController.RunRequest(directory.toString(), false));
            long deadline = System.nanoTime() + 3_000_000_000L;
            while ((runner.status(task.id()).status().equals("STARTING") || !java.nio.file.Files.readString(directory.resolve("runs.json")).contains("FAILED")) && System.nanoTime() < deadline) Thread.sleep(10);
            var result = runner.status(task.id());
            assertEquals("FAILED", result.status());
            assertNotNull(result.error());
        } finally { runner.shutdown(); }
        var reopened = new CodexRunController(new ObjectMapper(), tasks, codex, directory.toString());
        try { assertEquals("FAILED", reopened.status(task.id()).status()); } finally { reopened.shutdown(); }
    }
    @Test void marksInterruptedExecutionUnknownAndRequiresAcknowledgement() throws Exception {
        var mapper = new ObjectMapper();
        var tasks = new TaskController(mapper, directory.toString());
        var task = tasks.create(new TaskController.Task(null, "요청", "01", "내용", null, null, null, null));
        var running = new CodexRunController.RunView("RUNNING", "thread", "partial", null, directory.toString());
        mapper.writeValue(directory.resolve("runs.json").toFile(), java.util.Map.of(task.id(), running));
        var runner = new CodexRunController(mapper, tasks, mock(CodexController.class), directory.toString());
        try {
            assertEquals("UNKNOWN", runner.status(task.id()).status());
            assertThrows(ResponseStatusException.class, () -> runner.start(task.id(), new CodexRunController.RunRequest(directory.toString(), false)));
        } finally { runner.shutdown(); }
    }
}
