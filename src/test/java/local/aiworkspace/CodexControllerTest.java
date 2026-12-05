package local.aiworkspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import java.io.ByteArrayInputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CodexControllerTest {
    @Test void limitsLookupTimeAndStopsTheProcess() throws Exception {
        Process complete = mock(Process.class, CALLS_REAL_METHODS);
        when(complete.getInputStream()).thenReturn(new ByteArrayInputStream("first\nsecond\n".getBytes(StandardCharsets.UTF_8)));
        assertEquals(List.of("first", "second"), CodexController.readLookupOutput(complete, 1));

        Process stuck = mock(Process.class, CALLS_REAL_METHODS);
        var input = new PipedInputStream();
        try (var output = new PipedOutputStream(input)) {
            when(stuck.getInputStream()).thenReturn(input);
            when(stuck.isAlive()).thenReturn(true);
            doAnswer(invocation -> { output.close(); return stuck; }).when(stuck).destroyForcibly();
            assertThrows(CodexController.CodexLookupFailure.class, () -> CodexController.readLookupOutput(stuck, 1));
            verify(stuck).destroyForcibly();
        }
    }
    @Test void appliesTitleSearchAndCursorToTheSameQuery() {
        var params = CodexController.threadListParams("next", "  Report  ");
        assertEquals("Report", params.get("searchTerm"));
        assertEquals("next", params.get("cursor"));
        assertFalse(CodexController.threadListParams(null, "  ").containsKey("searchTerm"));
        assertThrows(ResponseStatusException.class, () -> CodexController.threadListParams(null, "x".repeat(201)));
    }
    @Test void identifiesWriterConflictsWithoutMistakingOtherErrors() {
        assertTrue(new CodexController.RpcFailure("thread 123 already has an active writer").isWriterConflict());
        assertFalse(new CodexController.RpcFailure("network unavailable").isWriterConflict());
    }
    @Test void keepsUserAndAssistantMessagesInChronologicalOrder() throws Exception {
        var data = new ObjectMapper().readTree("""
          {"nextCursor":"older","data":[
            {"items":[{"type":"agentMessage","text":"두 번째 응답"}]},
            {"items":[{"type":"userMessage","content":[{"type":"text","text":"첫 질문"}]},{"type":"commandExecution","aggregatedOutput":"숨김"},{"type":"agentMessage","text":"첫 응답"}]}
          ]}
          """);
        var history = CodexController.extractMessages(data);
        assertTrue(history.hasMore());
        assertEquals("older", history.nextCursor());
        assertEquals(3, history.messages().size());
        assertEquals("첫 질문", history.messages().get(0).text());
        assertEquals("첫 응답", history.messages().get(1).text());
        assertEquals("두 번째 응답", history.messages().get(2).text());
        assertFalse(CodexController.extractMessages(new ObjectMapper().readTree("{\"data\":[],\"nextCursor\":null}")).hasMore());
    }
}
