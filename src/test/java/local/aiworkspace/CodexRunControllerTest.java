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
    @Test void preservesDeliveryStateAndTreatsInterruptedStartupAsUncertain() throws Exception {
        var mapper = new ObjectMapper();
        var run = new CodexRunController.Run(directory.toString(), "요청", "thread", "read-only");
        assertEquals("NOT_SENT", run.view().deliveryStatus());
        run.delivery("UNKNOWN");
        run.delivery("ACCEPTED");
        assertEquals("ACCEPTED", new CodexRunController.Run(mapper.readValue(mapper.writeValueAsString(run.view()), CodexRunController.RunView.class)).view().deliveryStatus());
        assertNull(mapper.readValue("{\"status\":\"COMPLETED\"}", CodexRunController.RunView.class).deliveryStatus());

        var tasks = new TaskController(mapper, directory.toString());
        var task = tasks.create(new TaskController.Task(null, "테스트", null, "요청", null, null, null, null));
        mapper.writeValue(directory.resolve("runs.json").toFile(), java.util.Map.of(task.id(), java.util.List.of(java.util.Map.of("status", "STARTING", "deliveryStatus", "NOT_SENT"))));
        var runner = new CodexRunController(mapper, tasks, mock(CodexController.class), directory.toString());
        try { assertEquals("UNKNOWN", runner.status(task.id()).deliveryStatus()); }
        finally { runner.shutdown(); }
    }
    @Test void resumesOnlyTheLinkedThreadInReadOnlyMode() throws Exception {
        var mapper = new ObjectMapper();
        var tasks = new TaskController(mapper, directory.toString());
        var task = tasks.create(new TaskController.Task(null, "연결 테스트", null, "저장된 요청", null, null, null, null));
        var codex = mock(CodexController.class);
        when(codex.findCodex()).thenReturn(directory.resolve("missing-codex").toString());
        var runner = new CodexRunController(mapper, tasks, codex, directory.toString());
        try {
            var request = new CodexRunController.RunRequest(directory.toString(), false, "read-only", false, false);
            assertThrows(ResponseStatusException.class, () -> runner.startLinked(task.id(), request));
            String threadId = java.util.UUID.randomUUID().toString();
            tasks.selectThread(task.id(), new TaskController.ThreadSelection(threadId, "기존 대화"));
            assertThrows(ResponseStatusException.class, () -> runner.startLinked(task.id(), new CodexRunController.RunRequest(directory.toString(), false, "workspace-write", false, false)));
            assertThrows(ResponseStatusException.class, () -> runner.startLinked(task.id(), new CodexRunController.RunRequest(directory.toString(), false, "read-only", false, true)));
            assertTrue(runner.history(task.id()).isEmpty());
            var started = runner.startLinked(task.id(), request);
            assertEquals(threadId, started.threadId());
            assertEquals("저장된 요청", started.prompt());
            assertEquals("read-only", started.mode());
            assertEquals(directory.toRealPath().toString(), started.cwd());
        } finally { runner.shutdown(); }
    }
    @Test void linkedResumeRequiresReviewOfAnOlderUncertainRun() throws Exception {
        var mapper = new ObjectMapper();
        var tasks = new TaskController(mapper, directory.toString());
        var task = tasks.create(new TaskController.Task(null, "연결 테스트", null, "저장된 요청", null, null, null, null));
        String threadId = java.util.UUID.randomUUID().toString();
        tasks.selectThread(task.id(), new TaskController.ThreadSelection(threadId, "기존 대화"));
        mapper.writeValue(directory.resolve("runs.json").toFile(), java.util.Map.of(task.id(), java.util.List.of(
            java.util.Map.of("status", "UNKNOWN", "threadId", threadId, "cwd", directory.toString(), "mode", "read-only"),
            java.util.Map.of("status", "COMPLETED", "threadId", java.util.UUID.randomUUID().toString(), "cwd", directory.toString(), "mode", "read-only"))));
        var codex = mock(CodexController.class);
        when(codex.findCodex()).thenReturn(directory.resolve("missing-codex").toString());
        var runner = new CodexRunController(mapper, tasks, codex, directory.toString());
        try {
            assertThrows(ResponseStatusException.class, () -> runner.startLinked(task.id(), new CodexRunController.RunRequest(directory.toString(), false, "read-only", false, false)));
            assertEquals(2, runner.history(task.id()).size());
            assertEquals(threadId, runner.startLinked(task.id(), new CodexRunController.RunRequest(directory.toString(), true, "read-only", false, false)).threadId());
        } finally { runner.shutdown(); }
    }
    @Test void steersActiveTurnAndRecordsUncertainDeliveryWithoutRetry() throws Exception {
        var mapper = new ObjectMapper();
        var tasks = new TaskController(mapper, directory.toString());
        var task = tasks.create(new TaskController.Task(null, "test", null, "prompt", null, null, null, null));
        var runner = new CodexRunController(mapper, tasks, mock(CodexController.class), directory.toString());
        var run = new CodexRunController.Run(directory.toString(), "prompt", "thread", "read-only");
        var output = new java.io.StringWriter(); run.writer = new java.io.BufferedWriter(output); run.status = "RUNNING"; run.turnId = "turn";
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var runsField = CodexRunController.class.getDeclaredField("runs"); runsField.setAccessible(true);
            @SuppressWarnings("unchecked") var runs = (java.util.Map<String, CodexRunController.Run>) runsField.get(runner); runs.put(task.id(), run);
            var historyField = CodexRunController.class.getDeclaredField("history"); historyField.setAccessible(true);
            @SuppressWarnings("unchecked") var history = (java.util.Map<String, java.util.List<CodexRunController.Run>>) historyField.get(runner); history.put(task.id(), new java.util.ArrayList<>(java.util.List.of(run)));
            assertThrows(ResponseStatusException.class, () -> runner.steer(task.id(), new CodexRunController.SteerRequest("stale", "변경")));
            var future = executor.submit(() -> runner.steer(task.id(), new CodexRunController.SteerRequest(run.runId, "먼저 테스트해줘")));
            for (int i = 0; i < 200 && output.toString().isBlank(); i++) Thread.sleep(10);
            var sent = mapper.readTree(output.toString());
            assertEquals("turn/steer", sent.path("method").asText());
            assertEquals("turn", sent.path("params").path("expectedTurnId").asText());
            assertEquals("PENDING", mapper.readTree(directory.resolve("runs.json").toFile()).path(task.id()).get(0).path("steers").get(0).path("status").asText());
            assertFalse(runner.summaries().get(task.id()).steerUncertain());
            assertTrue(runner.handleSteerResponse(run, mapper.readTree("{\"id\":" + sent.path("id").asLong() + ",\"result\":{\"turnId\":\"turn\"}}")));
            assertEquals("ACCEPTED", future.get(2, java.util.concurrent.TimeUnit.SECONDS).steers().get(0).status());
            var next = executor.submit(() -> runner.steer(task.id(), new CodexRunController.SteerRequest(run.runId, "확인되지 않은 요청")));
            for (int i = 0; i < 200 && output.toString().lines().count() < 2; i++) Thread.sleep(10);
            var second = mapper.readTree(output.toString().lines().toList().get(1));
            assertTrue(runner.handleSteerResponse(run, mapper.readTree("{\"id\":" + second.path("id").asLong() + ",\"result\":{}}")));
            assertThrows(java.util.concurrent.ExecutionException.class, () -> next.get(2, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals("UNKNOWN", run.view().steers().get(1).status());
            assertTrue(runner.summaries().get(task.id()).steerUncertain());
            assertFalse(mapper.writeValueAsString(runner.summaries().get(task.id())).contains("확인되지 않은 요청"));
            assertThrows(ResponseStatusException.class, () -> runner.steer(task.id(), new CodexRunController.SteerRequest(run.runId, "중복")));
            assertTrue(runner.handleSteerResponse(run, mapper.readTree("{\"id\":" + second.path("id").asLong() + ",\"error\":{\"message\":\"late\"}}")));
            var restored = new CodexRunController.Run(mapper.readValue(mapper.writeValueAsString(run.view()), CodexRunController.RunView.class));
            assertEquals("UNKNOWN", restored.view().steers().get(1).status());
        } finally { executor.shutdownNow(); runner.shutdown(); }
    }
    @Test void capturesOnlyExplicitFinalAnswerAndPreservesItInHistory() throws Exception {
        var mapper = new ObjectMapper();
        var run = new CodexRunController.Run(directory.toString(), "prompt", "thread", "read-only");
        run.appendMessageDelta("progress", "진행 설명");
        run.captureFinalMessage(mapper.readTree("{\"type\":\"agentMessage\",\"phase\":\"commentary\",\"text\":\"진행 설명\"}"));
        assertNull(run.view().finalAnswer());
        run.captureFinalMessage(mapper.readTree("{\"type\":\"agentMessage\",\"text\":\"구분 없음\"}"));
        assertNull(run.view().finalAnswer());
        run.captureFinalMessage(mapper.readTree("{\"type\":\"agentMessage\",\"phase\":\"final_answer\",\"text\":\"최종 템플릿\"}"));
        var restored = new CodexRunController.Run(mapper.readValue(mapper.writeValueAsString(run.view()), CodexRunController.RunView.class));
        assertEquals("최종 템플릿", restored.view().finalAnswer());
        run.captureFinalMessage(mapper.createObjectNode().put("type", "agentMessage").put("phase", "final_answer").put("text", "x".repeat(100_001)));
        assertEquals(100_000, run.view().finalAnswer().length());
        assertTrue(run.view().finalAnswerTruncated());
        assertNull(mapper.readValue("{\"status\":\"COMPLETED\"}", CodexRunController.RunView.class).finalAnswer());
    }
    @Test void commandDetailsAreBoundedAndNotIncludedInSavedHistory() throws Exception {
        var mapper = new ObjectMapper();
        var run = new CodexRunController.Run(directory.toString(), "prompt", "thread", "read-only");
        var started = mapper.createObjectNode().put("id", "cmd").put("type", "commandExecution").put("command", "secret-" + "x".repeat(4000)).put("cwd", directory.toString());
        run.commandDetail(started);
        run.appendCommandOutput("unknown", "ignored");
        run.appendCommandOutput("cmd", "시작\n");
        run.appendCommandOutput("cmd", "결과");
        assertEquals("시작\n결과", run.commandDetails.get("cmd").output());
        run.commandDetail(mapper.readTree("{\"id\":\"cmd\",\"type\":\"commandExecution\",\"exitCode\":2}"));
        var detail = run.commandDetails.get("cmd");
        assertEquals(4000, detail.command().length());
        assertTrue(detail.truncated());
        assertEquals(2, detail.exitCode());
        run.commandDetail(mapper.createObjectNode().put("id", "cmd").put("type", "commandExecution").put("aggregatedOutput", "z".repeat(20_000) + "끝"));
        assertTrue(run.commandDetails.get("cmd").outputTruncated());
        assertEquals(20_000, run.commandDetails.get("cmd").output().length());
        assertTrue(run.commandDetails.get("cmd").output().endsWith("끝"));
        assertFalse(mapper.writeValueAsString(run.view()).contains("secret-"));
        assertFalse(mapper.writeValueAsString(run.view()).contains("commandDetails"));
        assertFalse(mapper.writeValueAsString(run.view()).contains("시작"));
        var tasks = new TaskController(mapper, directory.toString());
        var task = tasks.create(new TaskController.Task(null, "test", null, "prompt", null, null, null, null));
        var runner = new CodexRunController(mapper, tasks, mock(CodexController.class), directory.toString());
        try {
            var field = CodexRunController.class.getDeclaredField("runs"); field.setAccessible(true);
            @SuppressWarnings("unchecked") var runs = (java.util.Map<String, CodexRunController.Run>) field.get(runner);
            runs.put(task.id(), run);
            assertTrue(runner.commandDetails(task.id(), run.runId).getHeaders().getCacheControl().contains("no-store"));
            assertThrows(ResponseStatusException.class, () -> runner.commandDetails(task.id(), "stale"));
        } finally { runner.shutdown(); }
    }
    @Test void summarizesPendingInputWithoutExposingItsContents() throws Exception {
        var mapper = new ObjectMapper();
        var runner = new CodexRunController(mapper, new TaskController(mapper, directory.toString()), mock(CodexController.class), directory.toString());
        var run = new CodexRunController.Run(directory.toString(), "private prompt", "thread", "read-only");
        run.status = "RUNNING"; run.turnId = "turn";
        try {
            var field = CodexRunController.class.getDeclaredField("runs"); field.setAccessible(true);
            @SuppressWarnings("unchecked") var runs = (java.util.Map<String, CodexRunController.Run>) field.get(runner);
            runs.put("task", run);
            assertTrue(runner.registerInput(run, mapper.readTree("{\"id\":1,\"params\":{\"threadId\":\"thread\",\"turnId\":\"turn\",\"questions\":[{\"id\":\"q\",\"question\":\"private question\"}]}}")));
            var summary = runner.summaries().get("task");
            assertTrue(summary.waitingInput());
            assertFalse(summary.waitingApproval());
            assertFalse(mapper.writeValueAsString(summary).contains("private"));
            run.status = "COMPLETED";
            assertFalse(runner.summaries().get("task").waitingInput());
        } finally { runner.shutdown(); }
    }
    @Test void validatesAndRestoresPerTurnTimeout() throws Exception {
        assertEquals(30, CodexRunController.timeoutMinutes(null));
        assertEquals(60, CodexRunController.timeoutMinutes(60));
        assertThrows(ResponseStatusException.class, () -> CodexRunController.timeoutMinutes(0));
        assertThrows(ResponseStatusException.class, () -> CodexRunController.timeoutMinutes(120));
        var mapper = new ObjectMapper();
        var run = new CodexRunController.Run(directory.toString(), "prompt", "thread", "read-only", false, false, 60);
        assertEquals(60, new CodexRunController.Run(mapper.readValue(mapper.writeValueAsString(run.view()), CodexRunController.RunView.class)).timeoutMinutes);
        assertEquals(5, new CodexRunController.Run(mapper.readValue("{\"status\":\"COMPLETED\"}", CodexRunController.RunView.class)).timeoutMinutes);
    }
    @Test void retriesOnlyTheMatchingFinishedRunAndKeepsWarningOnFailure() throws Exception {
        var mapper = new ObjectMapper();
        Path data = directory.resolve("data"), backup = directory.resolve("backup");
        var tasks = new TaskController(mapper, data.toString());
        var task = tasks.create(new TaskController.Task(null, "test", null, "prompt", null, null, null, null));
        var original = new CodexRunController.Run(directory.toString(), "prompt", "thread", "read-only");
        original.status = "COMPLETED"; original.append("saved response");
        JsonStorage.write(mapper, data.resolve("runs.json"), java.util.Map.of(task.id(), java.util.List.of(original.view())));
        var runner = new CodexRunController(mapper, tasks, mock(CodexController.class), data.toString());
        try {
            var field = CodexRunController.class.getDeclaredField("runs"); field.setAccessible(true);
            @SuppressWarnings("unchecked") var runs = (java.util.Map<String, CodexRunController.Run>) field.get(runner);
            var run = runs.get(task.id()); run.saveWarning = true;
            assertThrows(ResponseStatusException.class, () -> runner.retrySave(task.id(), new CodexRunController.SaveRetryRequest("stale")));
            run.finalized = false;
            assertThrows(ResponseStatusException.class, () -> runner.retrySave(task.id(), new CodexRunController.SaveRetryRequest(run.runId)));
            run.finalized = true;
            java.nio.file.Files.move(data, backup);
            java.nio.file.Files.writeString(data, "blocks directory creation");
            assertThrows(ResponseStatusException.class, () -> runner.retrySave(task.id(), new CodexRunController.SaveRetryRequest(run.runId)));
            assertTrue(run.view().saveWarning());
            java.nio.file.Files.delete(data);
            java.nio.file.Files.move(backup, data);
            assertFalse(runner.retrySave(task.id(), new CodexRunController.SaveRetryRequest(run.runId)).saveWarning());
            assertEquals("saved response", mapper.readTree(data.resolve("runs.json").toFile()).path(task.id()).get(0).path("output").asText());
        } finally { runner.shutdown(); }
    }
    @Test void reportsCheckpointFailureAndClearsWarningAfterRetry() throws Exception {
        var mapper = new ObjectMapper();
        Path data = directory.resolve("data"), backup = directory.resolve("backup");
        java.nio.file.Files.createDirectory(data);
        var runner = new CodexRunController(mapper, new TaskController(mapper, data.toString()), mock(CodexController.class), data.toString());
        var run = new CodexRunController.Run(directory.toString(), "prompt", "thread", "read-only");
        try {
            run.append("partial response");
            java.nio.file.Files.move(data, backup);
            java.nio.file.Files.writeString(data, "blocks directory creation");
            assertThrows(java.io.IOException.class, () -> runner.checkpoint(run));
            assertTrue(run.view().saveWarning());
            java.nio.file.Files.delete(data);
            java.nio.file.Files.move(backup, data);
            runner.checkpoint(run);
            assertFalse(run.view().saveWarning());
            assertFalse(mapper.readValue("{\"status\":\"COMPLETED\"}", CodexRunController.RunView.class).saveWarning());
        } finally { runner.shutdown(); }
    }
    @Test void checkpointsPartialResponseAndRecoversItAsUncertain() throws Exception {
        var mapper = new ObjectMapper();
        var original = new CodexRunController.Run(directory.toString(), "prompt", "thread", "read-only");
        original.status = "RUNNING";
        JsonStorage.write(mapper, directory.resolve("runs.json"), java.util.Map.of("task", java.util.List.of(original.view())));
        var tasks = new TaskController(mapper, directory.toString());
        var runner = new CodexRunController(mapper, tasks, mock(CodexController.class), directory.toString());
        try {
            var field = CodexRunController.class.getDeclaredField("runs"); field.setAccessible(true);
            @SuppressWarnings("unchecked") var runs = (java.util.Map<String, CodexRunController.Run>) field.get(runner);
            var run = runs.get("task"); run.status = "RUNNING";
            run.appendMessageDelta("message", "저장된 부분 응답");
            run.activity(new CodexRunController.Activity("tool", "commandExecution", "running"));
            runner.checkpoint(run);
            var restored = new CodexRunController(mapper, tasks, mock(CodexController.class), directory.toString());
            try {
                var saved = mapper.readTree(directory.resolve("runs.json").toFile()).path("task").get(0);
                assertEquals("UNKNOWN", saved.path("status").asText());
                assertEquals("저장된 부분 응답", saved.path("output").asText());
                assertEquals("tool", saved.path("activities").get(0).path("id").asText());
            } finally { restored.shutdown(); }
        } finally { runner.shutdown(); }
    }
    @Test void fileApprovalShowsCompleteChangesAndRefusesSessionWideGrants() throws Exception {
        var mapper = new ObjectMapper();
        var runner = new CodexRunController(mapper, new TaskController(mapper, directory.toString()), mock(CodexController.class), directory.toString());
        var run = new CodexRunController.Run(directory.toString(), "prompt", "thread", "read-only", false, true);
        var output = new java.io.StringWriter(); run.writer = new java.io.BufferedWriter(output); run.status = "RUNNING"; run.turnId = "turn";
        var event = mapper.readTree("{\"id\":77,\"method\":\"item/fileChange/requestApproval\",\"params\":{\"threadId\":\"thread\",\"turnId\":\"turn\",\"itemId\":\"patch\"}}");
        try {
            assertFalse(runner.registerFileApproval(run, event));
            run.approvalItems.put("patch", mapper.readTree("{\"type\":\"fileChange\",\"changes\":[{\"path\":\"file.txt\",\"kind\":{\"type\":\"update\",\"move_path\":\"next.txt\"},\"diff\":\"-old\\n+new\"}]}"));
            var broad = event.deepCopy(); ((com.fasterxml.jackson.databind.node.ObjectNode)broad.path("params")).put("grantRoot", "C:\\outside");
            assertFalse(runner.registerFileApproval(run, broad));
            var huge = (com.fasterxml.jackson.databind.node.ObjectNode)run.approvalItems.get("patch").deepCopy();
            ((com.fasterxml.jackson.databind.node.ObjectNode)huge.path("changes").get(0)).put("diff", "x".repeat(500_001));
            run.approvalItems.put("patch", huge);
            assertFalse(runner.registerFileApproval(run, event));
            run.approvalItems.put("patch", mapper.readTree("{\"type\":\"fileChange\",\"changes\":[{\"path\":\"file.txt\",\"kind\":{\"type\":\"update\",\"move_path\":\"next.txt\"},\"diff\":\"-old\\n+new\"}]}"));
            assertTrue(runner.registerFileApproval(run, event));
            var approval = CodexRunController.approvalView(run);
            assertEquals("fileChange", approval.type());
            assertEquals("-old\n+new", approval.changes().get(0).path("diff").asText());
            assertEquals("next.txt", approval.changes().get(0).path("kind").path("move_path").asText());
            runner.respondToApproval(run, new CodexRunController.ApprovalResponse(approval.token(), "accept"));
            assertEquals("accept", mapper.readTree(output.toString()).path("result").path("decision").asText());
            assertNull(CodexRunController.approvalView(run));
        } finally { runner.shutdown(); }
    }
    @Test void requiresExplicitApprovalAndRejectsUnclearScopes() throws Exception {
        var mapper = new ObjectMapper();
        var runner = new CodexRunController(mapper, new TaskController(mapper, directory.toString()), mock(CodexController.class), directory.toString());
        var request = mapper.readTree("{\"id\":42,\"method\":\"item/commandExecution/requestApproval\",\"params\":{\"threadId\":\"thread\",\"turnId\":\"turn\",\"itemId\":\"item\",\"command\":\"echo ok\",\"cwd\":\"C:\\\\test\"}}");
        var run = new CodexRunController.Run(directory.toString(), "prompt", "thread", "read-only", false, true);
        var output = new java.io.StringWriter(); run.writer = new java.io.BufferedWriter(output); run.status = "RUNNING"; run.turnId = "turn";
        try {
            assertFalse(runner.registerApproval(new CodexRunController.Run(directory.toString(), "p", "thread", "read-only"), request));
            var network = request.deepCopy(); ((com.fasterxml.jackson.databind.node.ObjectNode)network.path("params")).putObject("networkApprovalContext").put("host", "example.test");
            assertFalse(runner.registerApproval(run, network));
            var unclear = request.deepCopy(); ((com.fasterxml.jackson.databind.node.ObjectNode)unclear.path("params")).remove("command");
            assertFalse(runner.registerApproval(run, unclear));
            assertTrue(runner.registerApproval(run, request));
            assertFalse(runner.registerApproval(run, request));
            var approval = CodexRunController.approvalView(run);
            assertEquals("echo ok", approval.command());
            assertThrows(ResponseStatusException.class, () -> runner.respondToApproval(run, new CodexRunController.ApprovalResponse("stale", "accept")));
            assertThrows(ResponseStatusException.class, () -> runner.respondToApproval(run, new CodexRunController.ApprovalResponse(approval.token(), "acceptForSession")));
            runner.respondToApproval(run, new CodexRunController.ApprovalResponse(approval.token(), "decline"));
            assertEquals("decline", mapper.readTree(output.toString()).path("result").path("decision").asText());
            assertNull(CodexRunController.approvalView(run));
            assertThrows(ResponseStatusException.class, () -> runner.respondToApproval(run, new CodexRunController.ApprovalResponse(approval.token(), "accept")));
            var cancelOnly = request.deepCopy();
            ((com.fasterxml.jackson.databind.node.ObjectNode)cancelOnly.path("params")).putArray("availableDecisions").add("accept").add("cancel");
            assertTrue(runner.registerApproval(run, cancelOnly));
            var next = CodexRunController.approvalView(run);
            assertEquals("cancel", next.rejectDecision());
            assertThrows(ResponseStatusException.class, () -> runner.respondToApproval(run, new CodexRunController.ApprovalResponse(next.token(), "decline")));
            runner.respondToApproval(run, new CodexRunController.ApprovalResponse(next.token(), "cancel"));
            run.approvalItems.put("item", mapper.readTree("{\"command\":\"different display command\",\"cwd\":\"C:\\\\other\"}"));
            assertTrue(runner.registerApproval(run, request));
            var accept = CodexRunController.approvalView(run);
            assertEquals("different display command", accept.itemCommand());
            assertEquals("C:\\other", accept.itemCwd());
            runner.respondToApproval(run, new CodexRunController.ApprovalResponse(accept.token(), "accept"));
            assertEquals("accept", mapper.readTree(output.toString().lines().toList().get(2)).path("result").path("decision").asText());
        } finally { runner.shutdown(); }
    }
    @Test void answersOnlyTheCurrentUserInputRequest() throws Exception {
        var mapper = new ObjectMapper();
        var runner = new CodexRunController(mapper, new TaskController(mapper, directory.toString()), mock(CodexController.class), directory.toString());
        var run = new CodexRunController.Run(directory.toString(), "prompt", "thread", "read-only");
        var output = new java.io.StringWriter();
        run.status = "RUNNING"; run.turnId = "turn"; run.writer = new java.io.BufferedWriter(output);
        try {
            var event = mapper.readTree("{\"id\":42,\"method\":\"item/tool/requestUserInput\",\"params\":{\"threadId\":\"thread\",\"turnId\":\"turn\",\"questions\":[{\"id\":\"choice\",\"question\":\"Which?\",\"options\":[{\"label\":\"A\",\"description\":\"first\"}]},{\"id\":\"secret\",\"question\":\"Value?\",\"isSecret\":true}]}}");
            assertTrue(runner.registerInput(run, event));
            assertFalse(runner.registerInput(run, event));
            String token = CodexRunController.inputView(run).token();
            assertThrows(ResponseStatusException.class, () -> runner.respondToInput(run, new CodexRunController.InputResponse("stale", java.util.Map.of("choice", "A", "secret", "x"))));
            assertThrows(ResponseStatusException.class, () -> runner.respondToInput(run, new CodexRunController.InputResponse(token, java.util.Map.of("choice", "B", "secret", "x"))));
            runner.respondToInput(run, new CodexRunController.InputResponse(token, java.util.Map.of("choice", "A", "secret", "x")));
            assertEquals("A", mapper.readTree(output.toString()).path("result").path("answers").path("choice").path("answers").get(0).asText());
            assertNull(CodexRunController.inputView(run));
            assertThrows(ResponseStatusException.class, () -> runner.respondToInput(run, new CodexRunController.InputResponse(token, java.util.Map.of("choice", "A", "secret", "x"))));
            assertFalse(mapper.writeValueAsString(run.view()).contains("secret"));
        } finally { runner.shutdown(); }
    }
    @Test void recordsAndRejectsUnsupportedServerRequests() throws Exception {
        var mapper = new ObjectMapper();
        var runner = new CodexRunController(mapper, new TaskController(mapper, directory.toString()), mock(CodexController.class), directory.toString());
        var run = new CodexRunController.Run(directory.toString(), "prompt", "thread", "read-only");
        var output = new java.io.StringWriter();
        try {
            runner.rejectUnsupportedRequest(run, new java.io.BufferedWriter(output), mapper.readTree("{\"id\":42,\"method\":\"item/tool/requestUserInput\"}"));
            var response = mapper.readTree(output.toString());
            assertEquals(42, response.path("id").asInt());
            assertEquals(-32000, response.path("error").path("code").asInt());
            assertEquals(1, run.view().rejectedRequests());
        } finally { runner.shutdown(); }
    }
    @Test void separatesStreamedAgentMessagesWithoutSplittingTheirDeltas() {
        var run = new CodexRunController.Run(directory.toString(), "prompt", "thread", "read-only");
        run.appendMessageDelta("first", "진행 ");
        run.appendMessageDelta("first", "설명");
        run.appendMessageDelta("second", "");
        run.appendMessageDelta("second", "최종 ");
        run.appendMessageDelta("second", "답변");
        assertEquals("진행 설명\n\n최종 답변", run.view().output());
    }
    @Test void tracksTruncatedOutputAcrossSavedRuns() throws Exception {
        var run = new CodexRunController.Run(directory.toString(), "prompt", "thread", "read-only");
        run.append("a".repeat(100_000));
        assertEquals(false, run.view().outputTruncated());
        run.append("b");
        assertEquals(100_000, run.view().output().length());
        assertEquals(true, run.view().outputTruncated());
        var mapper = new ObjectMapper();
        run.rejectedRequests = 2;
        var restored = new CodexRunController.Run(mapper.readValue(mapper.writeValueAsString(run.view()), CodexRunController.RunView.class));
        assertEquals(true, restored.view().outputTruncated());
        assertEquals(2, restored.view().rejectedRequests());
        assertNull(mapper.readValue("{\"status\":\"COMPLETED\"}", CodexRunController.RunView.class).outputTruncated());
        assertEquals(0, mapper.readValue("{\"status\":\"COMPLETED\"}", CodexRunController.RunView.class).rejectedRequests());
    }
    @Test void reportsMissingCodexExecutableSeparately() throws Exception {
        var mapper = new ObjectMapper();
        var tasks = new TaskController(mapper, directory.toString());
        var task = tasks.create(new TaskController.Task(null, "요청", null, "내용", null, null, null, null));
        var codex = mock(CodexController.class);
        when(codex.findCodex()).thenThrow(new CodexController.CodexLookupFailure("not found"));
        var runner = new CodexRunController(mapper, tasks, codex, directory.toString());
        try {
            runner.start(task.id(), new CodexRunController.RunRequest(directory.toString(), false, "read-only", false, false));
            long deadline = System.nanoTime() + 3_000_000_000L;
            while ((runner.status(task.id()).status().equals("STARTING") || !savedContains(directory.resolve("runs.json"), "실행 파일")) && System.nanoTime() < deadline) Thread.sleep(10);
            assertEquals("FAILED", runner.status(task.id()).status());
            assertTrue(runner.status(task.id()).error().contains("실행 파일"));
            assertTrue(savedContains(directory.resolve("runs.json"), "실행 파일"));
        } finally { runner.shutdown(); }
    }
    @Test void reportsStartupFailureAndRejectsInvalidFolder() throws Exception {
        var tasks = new TaskController(new ObjectMapper(), directory.toString());
        var task = tasks.create(new TaskController.Task(null, "요청", "01", "내용", null, null, null, null));
        var codex = mock(CodexController.class);
        when(codex.findCodex()).thenReturn(directory.resolve("not-a-codex-executable").toString());
        when(codex.sandboxReadiness()).thenReturn(new ObjectMapper().readTree("{\"status\":\"ready\"}"));
        var runner = new CodexRunController(new ObjectMapper(), tasks, codex, directory.toString());
        try {
            assertThrows(ResponseStatusException.class, () -> runner.start(task.id(), new CodexRunController.RunRequest("not-an-absolute-path", false, "read-only", false, false)));
            assertThrows(ResponseStatusException.class, () -> runner.start(task.id(), new CodexRunController.RunRequest(directory.toString(), false, "danger-full-access", false, false)));
            runner.start(task.id(), new CodexRunController.RunRequest(directory.toString(), false, "read-only", false, false));
            long deadline = System.nanoTime() + 3_000_000_000L;
            while ((runner.status(task.id()).status().equals("STARTING") || !savedContains(directory.resolve("runs.json"), "FAILED")) && System.nanoTime() < deadline) Thread.sleep(10);
            var result = runner.status(task.id());
            assertEquals("FAILED", result.status());
            assertNotNull(result.error());
            tasks.updateDraft(task.id(), new TaskController.DraftUpdate("변경", "새 요청"));
            runner.start(task.id(), new CodexRunController.RunRequest(directory.toString(), false, "workspace-write", false, false));
            deadline = System.nanoTime() + 3_000_000_000L;
            while (runner.status(task.id()).status().equals("STARTING") && System.nanoTime() < deadline) Thread.sleep(10);
            assertEquals(2, runner.history(task.id()).size());
            assertEquals("새 요청", runner.history(task.id()).get(0).prompt());
            assertEquals("workspace-write", runner.history(task.id()).get(0).mode());
            assertEquals("내용", runner.history(task.id()).get(1).prompt());
            while (!savedContains(directory.resolve("runs.json"), "새 요청") && System.nanoTime() < deadline) Thread.sleep(10);
        } finally { runner.shutdown(); }
        var reopened = new CodexRunController(new ObjectMapper(), tasks, codex, directory.toString());
        try { assertEquals(2, reopened.history(task.id()).size()); } finally { reopened.shutdown(); }
    }
    private static boolean savedContains(Path path, String text) throws Exception {
        try { return java.nio.file.Files.readString(path).contains(text); }
        catch (java.nio.file.NoSuchFileException e) { return false; }
    }
    @Test void marksInterruptedExecutionUnknownAndRequiresAcknowledgement() throws Exception {
        var mapper = new ObjectMapper();
        var tasks = new TaskController(mapper, directory.toString());
        var task = tasks.create(new TaskController.Task(null, "요청", "01", "내용", null, null, null, null));
        var running = new CodexRunController.RunView("RUNNING", "thread", "partial", null, directory.toString(), null, null, null, null, 0, false, null, null, null, 0, false, false, false, false, null, null, false, null, null);
        mapper.writeValue(directory.resolve("runs.json").toFile(), java.util.Map.of(task.id(), running));
        var runner = new CodexRunController(mapper, tasks, mock(CodexController.class), directory.toString());
        try {
            assertEquals("UNKNOWN", runner.status(task.id()).status());
            assertThrows(ResponseStatusException.class, () -> runner.start(task.id(), new CodexRunController.RunRequest(directory.toString(), false, "read-only", false, false)));
            assertThrows(ResponseStatusException.class, () -> runner.followup(task.id(), new CodexRunController.FollowupRequest("재전송", null, false, false, false)));
            var resumed = runner.followup(task.id(), new CodexRunController.FollowupRequest("이어서 질문", null, true, false, false));
            assertEquals("thread", resumed.threadId());
            assertEquals("UNKNOWN", runner.history(task.id()).get(1).status());
        } finally { runner.shutdown(); }
    }
    @Test void followupUsesExistingConversationAndKeepsPriorRun() throws Exception {
        var mapper = new ObjectMapper();
        var tasks = new TaskController(mapper, directory.toString());
        var task = tasks.create(new TaskController.Task(null, "요청", "01", "첫 질문", null, null, null, null));
        var previous = new CodexRunController.RunView("COMPLETED", "thread-id", "첫 응답", null, directory.toString(), "run-id", "2026-01-01T00:00:00Z", "첫 질문", "workspace-write", 0, false, null, null, null, 0, false, false, false, false, null, null, false, null, null);
        mapper.writeValue(directory.resolve("runs.json").toFile(), java.util.Map.of(task.id(), java.util.List.of(previous)));
        var codex = mock(CodexController.class);
        when(codex.findCodex()).thenReturn(directory.resolve("missing-executable").toString());
        when(codex.sandboxReadiness()).thenReturn(mapper.readTree("{\"status\":\"ready\"}"));
        var runner = new CodexRunController(mapper, tasks, codex, directory.toString());
        try {
            var next = runner.followup(task.id(), new CodexRunController.FollowupRequest("이어서 질문", null, false, true, false));
            assertEquals("thread-id", next.threadId());
            assertEquals("이어서 질문", next.prompt());
            assertEquals("workspace-write", next.mode());
            assertTrue(next.plan());
            assertEquals(2, runner.history(task.id()).size());
            assertEquals("첫 응답", runner.history(task.id()).get(1).output());
        } finally { runner.shutdown(); }
    }
    @Test void identifiesOnlyFailedCompletedToolEvents() throws Exception {
        var mapper = new ObjectMapper();
        assertTrue(CodexRunController.isFailedToolEvent(mapper.readTree("{\"method\":\"item/completed\",\"params\":{\"item\":{\"type\":\"fileChange\",\"status\":\"failed\"}}}")));
        assertFalse(CodexRunController.isFailedToolEvent(mapper.readTree("{\"method\":\"item/completed\",\"params\":{\"item\":{\"type\":\"agentMessage\",\"status\":\"failed\"}}}")));
        assertFalse(CodexRunController.isFailedToolEvent(mapper.readTree("{\"method\":\"item/started\",\"params\":{\"item\":{\"type\":\"fileChange\",\"status\":\"failed\"}}}")));
    }
    @Test void capturesToolProgressWithoutCommandContents() throws Exception {
        var mapper = new ObjectMapper();
        var started = mapper.readTree("{\"method\":\"item/started\",\"params\":{\"item\":{\"id\":\"tool-1\",\"type\":\"commandExecution\",\"command\":\"private command\"}}}");
        var completed = mapper.readTree("{\"method\":\"item/completed\",\"params\":{\"item\":{\"id\":\"tool-1\",\"type\":\"commandExecution\",\"status\":\"failed\"}}}");
        assertEquals(new CodexRunController.Activity("tool-1", "commandExecution", "running"), CodexRunController.activityFrom(started));
        assertEquals(new CodexRunController.Activity("tool-1", "commandExecution", "failed"), CodexRunController.activityFrom(completed));
        assertNull(CodexRunController.activityFrom(mapper.readTree("{\"method\":\"item/started\",\"params\":{\"item\":{\"id\":\"1\",\"type\":\"agentMessage\"}}}")));
    }
    @Test void followupCanSelectOlderConversationButNotAnotherTasksThread() throws Exception {
        var mapper = new ObjectMapper();
        var tasks = new TaskController(mapper, directory.toString());
        var task = tasks.create(new TaskController.Task(null, "요청", "01", "본문", null, null, null, null));
        var old = new CodexRunController.RunView("INTERRUPTED", "older-thread", "이전 답변", null, directory.toString(), "old-run", null, "이전 질문", "read-only", 0, false, null, null, null, 0, false, false, false, false, null, null, false, null, null);
        var newer = new CodexRunController.RunView("COMPLETED", "newer-thread", "새 답변", null, directory.toString(), "new-run", null, "새 질문", "read-only", 0, false, null, null, null, 0, false, false, false, false, null, null, false, null, null);
        mapper.writeValue(directory.resolve("runs.json").toFile(), java.util.Map.of(task.id(), java.util.List.of(old, newer)));
        var codex = mock(CodexController.class);
        when(codex.findCodex()).thenReturn(directory.resolve("missing-executable").toString());
        var runner = new CodexRunController(mapper, tasks, codex, directory.toString());
        try {
            assertThrows(ResponseStatusException.class, () -> runner.followup(task.id(), new CodexRunController.FollowupRequest("질문", "unknown-thread", false, false, false)));
            assertThrows(ResponseStatusException.class, () -> runner.interrupt(task.id()));
            var next = runner.followup(task.id(), new CodexRunController.FollowupRequest("이전 대화에 질문", "older-thread", false, false, false));
            assertEquals("older-thread", next.threadId());
            assertEquals(3, runner.history(task.id()).size());
        } finally { runner.shutdown(); }
    }
    @Test void refusesWorkspaceExecutionWhenWindowsSandboxNeedsSetup() throws Exception {
        if (!System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win")) return;
        var mapper = new ObjectMapper();
        var tasks = new TaskController(mapper, directory.toString());
        var task = tasks.create(new TaskController.Task(null, "요청", "01", "내용", null, null, null, null));
        var codex = mock(CodexController.class);
        when(codex.sandboxReadiness()).thenReturn(mapper.readTree("{\"status\":\"updateRequired\"}"));
        var runner = new CodexRunController(mapper, tasks, codex, directory.toString());
        try {
            assertThrows(ResponseStatusException.class, () -> runner.start(task.id(), new CodexRunController.RunRequest(directory.toString(), false, "workspace-write", false, false)));
            assertTrue(runner.history(task.id()).isEmpty());
        } finally { runner.shutdown(); }
    }
}
