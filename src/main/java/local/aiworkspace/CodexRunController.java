package local.aiworkspace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

/** Execution uses an explicitly selected sandbox and user-selected approval policy. */
@RestController
@RequestMapping("/api/tasks/{taskId}/run")
public class CodexRunController {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(CodexRunController.class);
    public record RunRequest(String cwd, boolean acknowledgeUncertain, String mode, boolean plan, boolean commandApprovals, Integer timeoutMinutes) {
        public RunRequest(String cwd, boolean acknowledgeUncertain, String mode, boolean plan, boolean commandApprovals) { this(cwd, acknowledgeUncertain, mode, plan, commandApprovals, null); }
    }
    public record FollowupRequest(String prompt, String threadId, boolean acknowledgeUncertain, boolean plan, boolean commandApprovals, Integer timeoutMinutes) {
        public FollowupRequest(String prompt, String threadId, boolean acknowledgeUncertain, boolean plan, boolean commandApprovals) { this(prompt, threadId, acknowledgeUncertain, plan, commandApprovals, null); }
    }
    public record SaveRetryRequest(String runId) {}
    public record SteerRequest(String runId, String message) {}
    public record SteerMessage(String id, String text, String status, String createdAt) {}
    private record PendingSteer(long rpcId, String messageId, CompletableFuture<String> response) {}
    public record InputResponse(String token, Map<String, String> answers) {}
    public record InputView(String token, JsonNode questions) {}
    private record PendingInput(String token, JsonNode requestId, JsonNode questions) {}
    public record ApprovalResponse(String token, String decision) {}
    public record ApprovalView(String token, String command, String cwd, String reason, String itemCommand, String itemCwd, String rejectDecision, String type, JsonNode changes) {}
    private record PendingApproval(ApprovalView view, JsonNode requestId) {}
    public record Activity(String id, String type, String status) {}
    public record CommandDetail(String id, String command, String cwd, Integer exitCode, boolean truncated, String output, boolean outputTruncated) {}
    public record RunSummary(String status, boolean finalizing, boolean waitingInput, boolean waitingApproval, boolean saveWarning, int failedTools, int rejectedRequests, boolean steerUncertain) {}
    public record RunView(String status, String threadId, String output, String error, String cwd, String runId, String startedAt, String prompt, String mode, int failedTools, boolean interruptRequested, String interruptError, List<Activity> activities, Boolean outputTruncated, int rejectedRequests, boolean plan, boolean commandApprovals, boolean saveWarning, boolean finalizing, Integer timeoutMinutes, String finalAnswer, boolean finalAnswerTruncated, List<SteerMessage> steers, String deliveryStatus) {}
    static class Run {
        volatile String status = "STARTING", threadId, turnId, error, interruptError;
        volatile Process process;
        volatile BufferedWriter writer;
        volatile boolean turnSent;
        volatile String deliveryStatus = "NOT_SENT";
        volatile boolean interruptRequested, saveWarning, finalized;
        volatile int failedTools, rejectedRequests;
        volatile PendingInput pendingInput;
        volatile PendingApproval pendingApproval;
        volatile PendingSteer pendingSteer;
        Boolean outputTruncated = false;
        String finalAnswer;
        boolean finalAnswerTruncated;
        long revision, checkpointedRevision;
        String lastMessageId;
        final String cwd, runId, startedAt, prompt, mode;
        final boolean plan, commandApprovals;
        final int timeoutMinutes;
        final StringBuilder output = new StringBuilder();
        final LinkedHashMap<String, Activity> activities = new LinkedHashMap<>();
        final Map<String, CommandDetail> commandDetails = new LinkedHashMap<>();
        final Map<String, JsonNode> approvalItems = new HashMap<>();
        final List<SteerMessage> steers = new ArrayList<>();
        final Set<Long> steerRpcIds = new HashSet<>();
        long nextSteerId = 1000;
        Run(String cwd, String prompt, String threadId, String mode) { this(cwd, prompt, threadId, mode, false, false); }
        Run(String cwd, String prompt, String threadId, String mode, boolean plan, boolean commandApprovals) { this(cwd, prompt, threadId, mode, plan, commandApprovals, 30); }
        Run(String cwd, String prompt, String threadId, String mode, boolean plan, boolean commandApprovals, int timeoutMinutes) { this.cwd = cwd; this.prompt = prompt; this.threadId = threadId; this.mode = mode; this.plan = plan; this.commandApprovals = commandApprovals; this.timeoutMinutes = timeoutMinutes; this.runId = UUID.randomUUID().toString(); this.startedAt = Instant.now().toString(); }
        Run(RunView view) { this.cwd = view.cwd(); this.status = view.status(); this.threadId = view.threadId(); this.error = view.error(); this.runId = view.runId() == null ? UUID.randomUUID().toString() : view.runId(); this.startedAt = view.startedAt(); this.prompt = view.prompt(); this.mode = view.mode() == null ? "read-only" : view.mode(); this.plan = view.plan(); this.commandApprovals = view.commandApprovals(); this.timeoutMinutes = view.timeoutMinutes() == null ? 5 : view.timeoutMinutes(); this.failedTools = view.failedTools(); this.rejectedRequests = view.rejectedRequests(); this.outputTruncated = view.outputTruncated(); this.finalAnswer = view.finalAnswer(); this.finalAnswerTruncated = view.finalAnswerTruncated(); this.deliveryStatus = view.deliveryStatus(); this.finalized = true; if (view.output() != null) this.output.append(view.output()); if (view.activities() != null) view.activities().forEach(activity -> activities.put(activity.id(), activity)); if (view.steers() != null) view.steers().forEach(steer -> steers.add("PENDING".equals(steer.status()) ? new SteerMessage(steer.id(), steer.text(), "UNKNOWN", steer.createdAt()) : steer)); }
        synchronized void delivery(String value) { if (!Objects.equals(deliveryStatus, value)) { deliveryStatus = value; revision++; } }
        synchronized void append(String value) { int remaining = Math.max(0, 100_000 - output.length()); if (value.length() > remaining && !Boolean.TRUE.equals(outputTruncated)) { outputTruncated = true; revision++; } if (remaining > 0 && !value.isEmpty()) { output.append(value, 0, Math.min(remaining, value.length())); revision++; } }
        synchronized void appendMessageDelta(String itemId, String value) {
            if (value.isEmpty()) return;
            if (itemId != null && !itemId.isBlank()) {
                if (lastMessageId != null && !lastMessageId.equals(itemId)) append("\n\n");
                lastMessageId = itemId;
            }
            append(value);
        }
        synchronized void captureFinalMessage(JsonNode item) {
            if (!"agentMessage".equals(item.path("type").asText()) || !"final_answer".equals(item.path("phase").asText()) || !item.path("text").isTextual() || item.path("text").asText().isBlank()) return;
            String text = item.path("text").asText();
            finalAnswerTruncated = text.length() > 100_000;
            finalAnswer = text.substring(0, Math.min(text.length(), 100_000));
            revision++;
        }
        synchronized void activity(Activity activity) { if (activities.containsKey(activity.id()) || activities.size() < 200) { if (!activity.equals(activities.put(activity.id(), activity))) revision++; } }
        synchronized void commandDetail(JsonNode item) {
            String id = item.path("id").asText();
            if (id.isBlank() || !item.path("type").asText().equals("commandExecution") || (!commandDetails.containsKey(id) && commandDetails.size() >= 200)) return;
            CommandDetail previous = commandDetails.get(id);
            String command = item.path("command").isTextual() ? item.path("command").asText() : previous == null ? "" : previous.command();
            String cwd = item.path("cwd").isTextual() ? item.path("cwd").asText() : previous == null ? "" : previous.cwd();
            boolean truncated = command.length() > 4000 || cwd.length() > 1024 || (previous != null && previous.truncated());
            Integer exitCode = item.path("exitCode").isIntegralNumber() && item.path("exitCode").canConvertToInt() ? Integer.valueOf(item.path("exitCode").asInt()) : previous == null ? null : previous.exitCode();
            String output = previous == null ? "" : previous.output();
            if (item.path("aggregatedOutput").isTextual() && !item.path("aggregatedOutput").asText().isEmpty()) output = item.path("aggregatedOutput").asText();
            boolean outputTruncated = output.length() > 20_000 || (previous != null && previous.outputTruncated());
            commandDetails.put(id, new CommandDetail(id, command.substring(0, Math.min(command.length(), 4000)), cwd.substring(0, Math.min(cwd.length(), 1024)), exitCode, truncated, output.substring(Math.max(0, output.length() - 20_000)), outputTruncated));
        }
        synchronized void appendCommandOutput(String id, String delta) {
            CommandDetail previous = commandDetails.get(id);
            if (previous == null || delta.isEmpty()) return;
            String output = previous.output() + delta;
            commandDetails.put(id, new CommandDetail(id, previous.command(), previous.cwd(), previous.exitCode(), previous.truncated(), output.substring(Math.max(0, output.length() - 20_000)), previous.outputTruncated() || output.length() > 20_000));
        }
        synchronized RunView view() { return new RunView(status, threadId, output.toString(), error, cwd, runId, startedAt, prompt, mode, failedTools, interruptRequested, interruptError, List.copyOf(activities.values()), outputTruncated, rejectedRequests, plan, commandApprovals, saveWarning, !finalized && !Set.of("STARTING", "RUNNING").contains(status), timeoutMinutes, finalAnswer, finalAnswerTruncated, List.copyOf(steers), deliveryStatus); }
    }
    private final Map<String, Run> runs = new ConcurrentHashMap<>();
    private final Map<String, List<Run>> history = new HashMap<>();
    private final ExecutorService workers = Executors.newCachedThreadPool();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    private final ObjectMapper mapper;
    private final TaskController tasks;
    private final CodexController codex;
    private final Path file;
    Map<String, RunSummary> summaries() {
        Map<String, RunSummary> result = new HashMap<>();
        runs.forEach((id, run) -> result.put(id, new RunSummary(run.status, !run.finalized && !Set.of("STARTING", "RUNNING").contains(run.status), inputView(run) != null, approvalView(run) != null, run.saveWarning, run.failedTools, run.rejectedRequests, hasUnknownSteer(run))));
        return result;
    }
    public CodexRunController(ObjectMapper mapper, TaskController tasks, CodexController codex, @Value("${workspace.data-dir:data}") String dataDir) throws IOException {
        this.mapper = mapper; this.tasks = tasks; this.codex = codex; this.file = Path.of(dataDir, "runs.json");
        if (Files.exists(file)) {
            JsonNode saved = mapper.readTree(file.toFile());
            if (!saved.isObject()) throw new IOException("Invalid run history");
            var entries = saved.fields();
            while (entries.hasNext()) {
                var entry = entries.next(); var records = new ArrayList<Run>();
                var values = entry.getValue().isArray() ? entry.getValue() : mapper.createArrayNode().add(entry.getValue());
                for (JsonNode value : values) {
                    Run run = new Run(mapper.treeToValue(value, RunView.class));
                    if (run.status == null) throw new IOException("Invalid run status");
                    if (run.status.equals("STARTING") || run.status.equals("RUNNING")) { run.status = "UNKNOWN"; if (run.deliveryStatus != null && !run.deliveryStatus.equals("ACCEPTED")) run.deliveryStatus = "UNKNOWN"; run.error = "서버가 실행 중 종료되어 결과를 확인해야 합니다. 재실행 전에 Codex 대화를 확인하세요."; }
                    records.add(run);
                }
                if (!records.isEmpty()) { history.put(entry.getKey(), records); runs.put(entry.getKey(), records.get(records.size() - 1)); }
            }
            persist();
        }
    }

    @PostMapping public synchronized RunView start(@PathVariable String taskId, @RequestBody RunRequest request) {
        return start(taskId, request, false);
    }
    @PostMapping("/linked") public synchronized RunView startLinked(@PathVariable String taskId, @RequestBody RunRequest request) {
        return start(taskId, request, true);
    }
    private RunView start(String taskId, RunRequest request, boolean linked) {
        var task = tasks.requireTask(taskId);
        if (!"DRAFT".equals(task.status())) throw new ResponseStatusException(HttpStatus.CONFLICT, "실행 전 작업만 실행할 수 있습니다.");
        if (linked && (task.threadId() == null || task.threadId().isBlank())) throw new ResponseStatusException(HttpStatus.CONFLICT, "연결된 대화가 없습니다.");
        if (request.cwd() == null || request.cwd().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "작업 폴더를 입력하세요.");
        String mode = request.mode() == null ? "read-only" : request.mode();
        if (!Set.of("read-only", "workspace-write").contains(mode)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "지원하지 않는 작업 권한입니다.");
        if (linked && (!mode.equals("read-only") || request.commandApprovals())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "기존 대화는 승인 없는 읽기 전용으로만 실행할 수 있습니다.");
        requireSandboxReady(mode);
        Path cwd;
        try { cwd = Path.of(request.cwd()); if (!cwd.isAbsolute() || !Files.isDirectory(cwd)) throw new IllegalArgumentException(); cwd = cwd.toRealPath(); }
        catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "존재하는 절대 폴더 경로를 입력하세요."); }
        Run old = runs.get(taskId);
        if (old != null && !old.finalized) throw new ResponseStatusException(HttpStatus.CONFLICT, "이전 실행을 저장하고 있습니다. 잠시 후 다시 시도하세요.");
        if (old != null && (old.status.equals("STARTING") || old.status.equals("RUNNING"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 실행 중인 작업입니다.");
        if (old != null && old.status.equals("UNKNOWN") && !request.acknowledgeUncertain()) throw new ResponseStatusException(HttpStatus.CONFLICT, "이전 실행의 결과를 확인한 후 재실행을 선택하세요.");
        if (old != null && hasUncertainSteer(old) && !request.acknowledgeUncertain()) throw new ResponseStatusException(HttpStatus.CONFLICT, "이전 추가 지시의 전달 결과를 확인하세요.");
        if (linked && !request.acknowledgeUncertain()) {
            Run prior = null;
            for (Run candidate : history.getOrDefault(taskId, List.of())) if (task.threadId().equals(candidate.threadId)) prior = candidate;
            if (prior != null && ("UNKNOWN".equals(prior.status) || hasUncertainSteer(prior))) throw new ResponseStatusException(HttpStatus.CONFLICT, "연결된 대화의 이전 실행 결과를 확인하세요.");
        }
        var run = new Run(cwd.toString(), task.prompt(), linked ? task.threadId() : null, mode, request.plan(), request.commandApprovals(), timeoutMinutes(request.timeoutMinutes()));
        return queue(taskId, old, run);
    }
    @PostMapping("/followup") public synchronized RunView followup(@PathVariable String taskId, @RequestBody FollowupRequest input) {
        tasks.requireTask(taskId);
        if (input.prompt() == null || input.prompt().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "메시지를 입력하세요.");
        Run latest = runs.get(taskId);
        if (latest != null && !latest.finalized) throw new ResponseStatusException(HttpStatus.CONFLICT, "이전 실행을 저장하고 있습니다. 잠시 후 다시 시도하세요.");
        if (latest != null && ("STARTING".equals(latest.status) || "RUNNING".equals(latest.status) || ("UNKNOWN".equals(latest.status) && !input.acknowledgeUncertain()))) throw new ResponseStatusException(HttpStatus.CONFLICT, "진행 중이거나 결과 확인이 필요한 작업이 있습니다.");
        if (latest != null && latest.process != null && latest.process.isAlive()) throw new ResponseStatusException(HttpStatus.CONFLICT, "이전 실행이 정리 중입니다. 잠시 후 다시 시도하세요.");
        if (latest != null && hasUncertainSteer(latest) && !input.acknowledgeUncertain()) throw new ResponseStatusException(HttpStatus.CONFLICT, "이전 추가 지시의 전달 결과를 확인하세요.");
        String threadId = input.threadId() == null ? (latest == null ? null : latest.threadId) : input.threadId();
        Run selected = null;
        for (Run candidate : history.getOrDefault(taskId, List.of())) if (threadId != null && threadId.equals(candidate.threadId)) selected = candidate;
        if (selected == null || !("COMPLETED".equals(selected.status) || "FAILED".equals(selected.status) || "INTERRUPTED".equals(selected.status) || ("UNKNOWN".equals(selected.status) && input.acknowledgeUncertain())) || selected.threadId.isBlank()) throw new ResponseStatusException(HttpStatus.CONFLICT, "결과를 확인한 대화에서만 이어서 보낼 수 있습니다.");
        if (hasUncertainSteer(selected) && !input.acknowledgeUncertain()) throw new ResponseStatusException(HttpStatus.CONFLICT, "선택한 대화의 추가 지시 전달 결과를 확인하세요.");
        requireSandboxReady(selected.mode);
        return queue(taskId, latest, new Run(selected.cwd, input.prompt(), selected.threadId, selected.mode, input.plan(), input.commandApprovals(), timeoutMinutes(input.timeoutMinutes())));
    }
    static int timeoutMinutes(Integer value) { if (value == null) return 30; if (!Set.of(5, 15, 30, 60).contains(value)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "지원하지 않는 실행 시간입니다."); return value; }
    static boolean hasUncertainSteer(Run run) { synchronized (run) { return run.steers.stream().anyMatch(steer -> "UNKNOWN".equals(steer.status()) || "PENDING".equals(steer.status())); } }
    static boolean hasUnknownSteer(Run run) { synchronized (run) { return run.steers.stream().anyMatch(steer -> "UNKNOWN".equals(steer.status())); } }
    private void requireSandboxReady(String mode) {
        if (!mode.equals("workspace-write") || !System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")) return;
        JsonNode readiness = codex.sandboxReadiness();
        if (!"ready".equals(readiness.path("status").asText())) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Windows 샌드박스 설정이 준비되지 않았습니다.");
    }
    private RunView queue(String taskId, Run old, Run run) {
        var records = history.computeIfAbsent(taskId, id -> new ArrayList<>());
        records.add(run);
        runs.put(taskId, run);
        try { persist(); } catch (IOException e) { records.remove(records.size() - 1); if (records.isEmpty()) history.remove(taskId); if (old == null) runs.remove(taskId); else runs.put(taskId, old); throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "실행 상태를 저장하지 못했습니다."); }
        if (old != null) synchronized (old) { old.commandDetails.clear(); }
        workers.submit(() -> execute(run, run.prompt));
        return run.view();
    }
    @GetMapping public RunView status(@PathVariable String taskId) {
        tasks.requireTask(taskId);
        Run run = runs.get(taskId);
        return run == null ? new RunView("NOT_STARTED", null, "", null, null, null, null, null, null, 0, false, null, List.of(), false, 0, false, false, false, false, null, null, false, List.of(), null) : run.view();
    }
    @PostMapping("/retry-save") public synchronized RunView retrySave(@PathVariable String taskId, @RequestBody SaveRetryRequest request) {
        tasks.requireTask(taskId);
        Run run = runs.get(taskId);
        if (run == null || request.runId() == null || !request.runId().equals(run.runId) || !run.finalized)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "저장할 실행이 변경되었거나 아직 종료되지 않았습니다.");
        if (!run.saveWarning) return run.view();
        run.saveWarning = false;
        try { persist(); }
        catch (IOException e) { run.saveWarning = true; throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "실행 결과를 저장하지 못했습니다."); }
        return run.view();
    }
    @PostMapping("/steer") public RunView steer(@PathVariable String taskId, @RequestBody SteerRequest request) {
        Run run;
        PendingSteer pending;
        synchronized (this) {
            tasks.requireTask(taskId);
            run = runs.get(taskId);
            if (request.message() == null || request.message().isBlank() || request.message().length() > 20_000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "추가 지시는 1자 이상 20,000자 이하로 입력하세요.");
            if (run == null || request.runId() == null || !request.runId().equals(run.runId) || !"RUNNING".equals(run.status) || run.writer == null || run.turnId == null || run.threadId == null || run.interruptRequested || hasUncertainSteer(run)) throw new ResponseStatusException(HttpStatus.CONFLICT, "추가 지시를 보낼 수 없는 실행입니다. 현재 상태를 확인하세요.");
            synchronized (run) {
                if (run.pendingSteer != null || run.steers.size() >= 30) throw new ResponseStatusException(HttpStatus.CONFLICT, "이 실행의 추가 지시를 더 받을 수 없습니다.");
                String messageId = UUID.randomUUID().toString();
                pending = new PendingSteer(run.nextSteerId++, messageId, new CompletableFuture<>());
                run.steerRpcIds.add(pending.rpcId());
                run.steers.add(new SteerMessage(messageId, request.message(), "PENDING", Instant.now().toString()));
                run.pendingSteer = pending;
            }
            try { persist(); }
            catch (IOException e) { synchronized (run) { run.steers.removeIf(steer -> steer.id().equals(pending.messageId())); run.steerRpcIds.remove(pending.rpcId()); run.pendingSteer = null; } throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "추가 지시를 저장하지 못했습니다."); }
            try { send(run.writer, Map.of("id", pending.rpcId(), "method", "turn/steer", "params", Map.of("threadId", run.threadId, "expectedTurnId", run.turnId, "input", List.of(Map.of("type", "text", "text", request.message()))))); }
            catch (IOException e) { finishSteer(run, pending.rpcId(), "UNKNOWN"); throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "추가 지시의 전달 여부를 확인하지 못했습니다."); }
        }
        try {
            String result = pending.response().get(15, TimeUnit.SECONDS);
            if ("REJECTED".equals(result)) throw new ResponseStatusException(HttpStatus.CONFLICT, "Codex가 추가 지시를 받지 않았습니다.");
            if (!"ACCEPTED".equals(result)) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "추가 지시의 전달 여부를 확인하지 못했습니다.");
            return run.view();
        } catch (TimeoutException e) {
            finishSteer(run, pending.rpcId(), "UNKNOWN");
            throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "추가 지시의 전달 여부를 확인하지 못했습니다.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); finishSteer(run, pending.rpcId(), "UNKNOWN");
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "추가 지시의 전달 여부를 확인하지 못했습니다.");
        } catch (ExecutionException e) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "추가 지시의 전달 여부를 확인하지 못했습니다."); }
    }
    private synchronized boolean finishSteer(Run run, long rpcId, String status) {
        PendingSteer pending;
        synchronized (run) {
            pending = run.pendingSteer;
            if (pending == null || pending.rpcId() != rpcId) return false;
            for (int i = 0; i < run.steers.size(); i++) {
                SteerMessage message = run.steers.get(i);
                if (message.id().equals(pending.messageId())) { run.steers.set(i, new SteerMessage(message.id(), message.text(), status, message.createdAt())); break; }
            }
            run.pendingSteer = null;
        }
        try { persist(); } catch (IOException e) { run.saveWarning = true; log.warn("Codex steer state save failed", e); }
        pending.response().complete(status);
        return true;
    }
    boolean handleSteerResponse(Run run, JsonNode event) {
        if (event.has("method") || !event.path("id").canConvertToLong()) return false;
        long id = event.path("id").asLong();
        PendingSteer steer;
        synchronized (run) { if (!run.steerRpcIds.contains(id)) return false; steer = run.pendingSteer; }
        if (steer == null || steer.rpcId() != id) return true;
        String outcome = event.has("error") ? "REJECTED" : run.turnId != null && run.turnId.equals(event.path("result").path("turnId").asText()) ? "ACCEPTED" : "UNKNOWN";
        finishSteer(run, steer.rpcId(), outcome);
        return true;
    }
    @PostMapping("/interrupt") public synchronized RunView interrupt(@PathVariable String taskId) {
        tasks.requireTask(taskId);
        Run run = runs.get(taskId);
        BufferedWriter writer = run == null ? null : run.writer;
        if (run == null || !"RUNNING".equals(run.status) || writer == null || run.turnId == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "중지할 수 있는 실행이 없습니다.");
        if (run.interruptRequested) return run.view();
        run.interruptRequested = true; run.interruptError = null;
        try { send(writer, Map.of("id", 4, "method", "turn/interrupt", "params", Map.of("threadId",run.threadId,"turnId",run.turnId))); }
        catch (IOException e) { run.interruptError = "중지 요청이 전달됐는지 확인할 수 없습니다. 현재 실행 상태를 확인하세요."; }
        return run.view();
    }
    @GetMapping("/input") public ResponseEntity<InputView> input(@PathVariable String taskId) {
        tasks.requireTask(taskId);
        Run run = runs.get(taskId);
        InputView pending = inputView(run);
        return pending == null ? ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build() : ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(pending);
    }
    static InputView inputView(Run run) { PendingInput pending = run == null ? null : run.pendingInput; return pending == null || !"RUNNING".equals(run.status) ? null : new InputView(pending.token(), pending.questions()); }
    @PostMapping("/input") public void respondToInput(@PathVariable String taskId, @RequestBody InputResponse response) throws IOException {
        tasks.requireTask(taskId);
        Run run = runs.get(taskId);
        if (run == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "답변할 요청이 없습니다.");
        respondToInput(run, response);
    }
    void respondToInput(Run run, InputResponse response) throws IOException {
        synchronized (run) {
            PendingInput pending = run.pendingInput;
            if (!"RUNNING".equals(run.status) || pending == null || run.writer == null || !pending.token().equals(response.token())) throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 종료되었거나 변경된 요청입니다.");
            Map<String, Object> answers = inputAnswers(pending.questions(), response.answers());
            try { send(run.writer, Map.of("id", pending.requestId(), "result", Map.of("answers", answers))); }
            finally { run.pendingInput = null; }
        }
    }
    @GetMapping("/approval") public ResponseEntity<ApprovalView> approval(@PathVariable String taskId) {
        tasks.requireTask(taskId);
        ApprovalView pending = approvalView(runs.get(taskId));
        return pending == null ? ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build() : ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(pending);
    }
    static ApprovalView approvalView(Run run) { PendingApproval pending = run == null ? null : run.pendingApproval; return pending == null || !"RUNNING".equals(run.status) ? null : pending.view(); }
    @PostMapping("/approval") public void respondToApproval(@PathVariable String taskId, @RequestBody ApprovalResponse response) throws IOException {
        tasks.requireTask(taskId);
        Run run = runs.get(taskId);
        if (run == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "처리할 승인 요청이 없습니다.");
        respondToApproval(run, response);
    }
    void respondToApproval(Run run, ApprovalResponse response) throws IOException {
        synchronized (run) {
            PendingApproval pending = run.pendingApproval;
            if (!"RUNNING".equals(run.status) || pending == null || run.writer == null || !pending.view().token().equals(response.token())) throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 종료되었거나 변경된 승인 요청입니다.");
            if (response.decision() == null || !(response.decision().equals("accept") || response.decision().equals(pending.view().rejectDecision()))) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "지원되는 승인 또는 거부를 선택하세요.");
            try { send(run.writer, Map.of("id", pending.requestId(), "result", Map.of("decision", response.decision()))); }
            finally { run.pendingApproval = null; }
        }
    }
    @GetMapping("/history") public synchronized List<RunView> history(@PathVariable String taskId) {
        tasks.requireTask(taskId);
        List<RunView> result = new ArrayList<>();
        for (Run run : history.getOrDefault(taskId, List.of())) result.add(run.view());
        Collections.reverse(result);
        return result;
    }
    @GetMapping("/command-details") public ResponseEntity<List<CommandDetail>> commandDetails(@PathVariable String taskId, @RequestParam String runId) {
        tasks.requireTask(taskId);
        Run run = runs.get(taskId);
        if (run == null || !run.runId.equals(runId)) throw new ResponseStatusException(HttpStatus.CONFLICT, "실행이 변경되었습니다.");
        synchronized (run) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(List.copyOf(run.commandDetails.values())); }
    }
    private void execute(Run run, String prompt) {
        ScheduledFuture<?> deadline = timer.schedule(() -> { synchronized (run) { if (run.status.equals("STARTING") || run.status.equals("RUNNING")) { run.error = "실행 시간이 초과됐습니다. Codex 대화에서 결과를 확인하세요."; run.status = run.turnSent ? "UNKNOWN" : "FAILED"; if (run.process != null) run.process.destroyForcibly(); } } }, run.timeoutMinutes, TimeUnit.MINUTES);
        ScheduledFuture<?> checkpoint = timer.scheduleWithFixedDelay(() -> { try { checkpoint(run); } catch (IOException e) { log.warn("Codex response checkpoint failed; will retry", e); } }, 3, 3, TimeUnit.SECONDS);
        try {
            Process process = new ProcessBuilder(codex.findCodex(), "app-server").redirectError(ProcessBuilder.Redirect.DISCARD).start();
            run.process = process;
            if (run.status.equals("FAILED")) return;
            try (var writer = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
                 var reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                run.writer = writer;
                send(writer, Map.of("id",1,"method","initialize","params",Map.of("clientInfo",Map.of("name","ai_workspace","title","AI Workspace","version","0.1.0"),"capabilities",Map.of("experimentalApi",true))));
                for (String line; (line = reader.readLine()) != null;) {
                    JsonNode event = mapper.readTree(line);
                    if (handleSteerResponse(run, event)) continue;
                    if (event.has("id") && event.has("error")) {
                        if (event.path("id").asInt(-1) == 4) { run.interruptRequested = false; run.interruptError = "중지 요청을 처리하지 못했습니다. 실행 상태를 확인하세요."; continue; }
                        if (event.path("id").asInt(-1) == 3) { run.turnSent = false; run.delivery("REJECTED"); }
                        throw new IOException(event.path("error").path("message").asText("Codex 요청 실패"));
                    }
                    if (event.path("id").asInt(-1) == 1 && event.has("result")) {
                        send(writer, Map.of("method","initialized"));
                        String policy = run.commandApprovals ? "on-request" : "never";
                        if (run.threadId == null) send(writer, Map.of("id",2,"method","thread/start","params",Map.of("cwd",run.cwd,"approvalPolicy",policy,"sandbox",run.mode)));
                        else send(writer, Map.of("id",2,"method","thread/resume","params",Map.of("threadId",run.threadId,"cwd",run.cwd,"excludeTurns",true,"approvalPolicy",policy,"sandbox",run.mode)));
                    } else if (event.path("id").asInt(-1) == 2 && event.has("result")) {
                        String resumedId = event.path("result").path("thread").path("id").asText();
                        if (resumedId.isBlank() || (run.threadId != null && !run.threadId.equals(resumedId))) throw new IOException("대화 ID를 확인하지 못했습니다.");
                        run.threadId = resumedId;
                        persist();
                        if (run.status.equals("FAILED") || run.status.equals("UNKNOWN")) return;
                        Map<String, Object> turnParams = new HashMap<>();
                        turnParams.put("threadId", run.threadId); turnParams.put("input", List.of(Map.of("type","text","text",prompt)));
                        String model = event.path("result").path("model").asText();
                        if (model.isBlank()) throw new IOException("실행 모델을 확인하지 못했습니다.");
                        turnParams.put("collaborationMode", Map.of("mode", run.plan ? "plan" : "default", "settings", Map.of("model", model)));
                        synchronized (run) {
                            if (run.status.equals("FAILED") || run.status.equals("UNKNOWN")) return;
                            run.turnSent = true;
                            run.delivery("UNKNOWN");
                        }
                        send(writer, Map.of("id",3,"method","turn/start","params",turnParams));
                    } else if (event.path("id").asInt(-1) == 3 && event.has("result")) {
                        run.turnId = event.path("result").path("turn").path("id").asText(null);
                        if (run.turnId == null || run.turnId.isBlank()) throw new IOException("실행 ID를 확인하지 못했습니다.");
                        run.delivery("ACCEPTED");
                        if (!run.status.equals("FAILED") && !run.status.equals("UNKNOWN")) run.status = "RUNNING";
                    } else if (event.path("method").asText().equals("item/agentMessage/delta")) {
                        run.appendMessageDelta(event.path("params").path("itemId").asText(null), event.path("params").path("delta").asText(""));
                    } else if (event.path("method").asText().equals("item/commandExecution/outputDelta")) {
                        run.appendCommandOutput(event.path("params").path("itemId").asText(""), event.path("params").path("delta").asText(""));
                    } else if (event.path("method").asText().equals("item/completed") && event.path("params").path("item").path("type").asText().equals("agentMessage")) {
                        run.captureFinalMessage(event.path("params").path("item"));
                    } else if (activityFrom(event) != null) {
                        JsonNode item = event.path("params").path("item");
                        if (event.path("method").asText().equals("item/started") && Set.of("commandExecution", "fileChange").contains(item.path("type").asText()) && run.approvalItems.size() < 200) run.approvalItems.put(item.path("id").asText(), item.deepCopy());
                        run.activity(activityFrom(event));
                        run.commandDetail(item);
                        if (isFailedToolEvent(event)) run.failedTools++;
                    } else if (event.path("method").asText().equals("turn/completed")) {
                        String status = event.path("params").path("turn").path("status").asText();
                        if (run.status.equals("FAILED") || run.status.equals("UNKNOWN")) return;
                        if (status.equals("completed")) run.status = "COMPLETED";
                        else if (status.equals("interrupted")) run.status = "INTERRUPTED";
                        else { run.status = "FAILED"; run.error = "Codex 실행이 완료되지 않았습니다: " + status; }
                        return;
                    } else if (event.path("method").asText().equals("serverRequest/resolved")) {
                        synchronized (run) {
                            JsonNode requestId = event.path("params").path("requestId");
                            if (run.pendingInput != null && run.pendingInput.requestId().equals(requestId)) run.pendingInput = null;
                            if (run.pendingApproval != null && run.pendingApproval.requestId().equals(requestId)) run.pendingApproval = null;
                        }
                    } else if (event.has("id") && event.path("method").asText().equals("item/tool/requestUserInput") && registerInput(run, event)) {
                        // Await a response through the local UI; the app-server may also resolve it.
                    } else if (event.has("id") && event.path("method").asText().equals("item/commandExecution/requestApproval") && registerApproval(run, event)) {
                        // The user decides for this command only.
                    } else if (event.has("id") && event.path("method").asText().equals("item/fileChange/requestApproval") && registerFileApproval(run, event)) {
                        // The user decides for the displayed changes only.
                    } else if (event.has("id") && event.has("method")) {
                        rejectUnsupportedRequest(run, writer, event);
                    }
                }
                if (!run.status.equals("FAILED") && !run.status.equals("UNKNOWN")) { run.status = run.turnSent ? "UNKNOWN" : "FAILED"; run.error = "Codex 연결이 완료 전에 종료됐습니다. 대화에서 결과를 확인하세요."; }
            }
        } catch (Exception e) {
            if (!run.status.equals("FAILED") && !run.status.equals("UNKNOWN")) {
                run.status = run.turnSent ? "UNKNOWN" : "FAILED";
                run.error = run.turnSent ? "실행 결과를 확인하지 못했습니다. Codex 대화를 확인하세요." : e instanceof CodexController.CodexLookupFailure ? "Codex 데스크톱 실행 파일을 찾거나 확인하지 못했습니다. 설치 상태를 확인하고 웹 앱 서버를 다시 시작하세요." : e.getMessage() != null && e.getMessage().contains("already has an active writer") ? "다른 Codex 프로세스가 이 대화를 사용 중입니다. 대화를 사용할 수 있게 된 후 다시 시도하세요." : "Codex 실행을 시작하지 못했습니다.";
            }
        } finally {
            synchronized (run) { run.pendingInput = null; run.pendingApproval = null; run.writer = null; }
            PendingSteer steer = run.pendingSteer;
            if (steer != null) finishSteer(run, steer.rpcId(), "UNKNOWN");
            deadline.cancel(false); checkpoint.cancel(false); if (run.process != null) run.process.destroyForcibly();
            finishSaving(run);
        }
    }
    static boolean isFailedToolEvent(JsonNode event) {
        JsonNode item = event.path("params").path("item");
        return event.path("method").asText().equals("item/completed") && item.path("status").asText().equals("failed") && Set.of("commandExecution", "fileChange", "mcpToolCall").contains(item.path("type").asText());
    }
    void rejectUnsupportedRequest(Run run, BufferedWriter writer, JsonNode event) throws IOException {
        run.rejectedRequests++;
        send(writer, Map.of("id",event.get("id"),"error",Map.of("code",-32000,"message","이 서버 요청은 지원하지 않습니다.")));
    }
    boolean registerApproval(Run run, JsonNode event) {
        JsonNode params = event.path("params");
        String turnId = params.path("turnId").asText(), itemId = params.path("itemId").asText();
        if (!run.commandApprovals || !params.path("threadId").asText().equals(run.threadId) || turnId.isBlank() || (run.turnId != null && !turnId.equals(run.turnId)) || itemId.isBlank()) return false;
        if (!params.path("networkApprovalContext").isMissingNode() && !params.path("networkApprovalContext").isNull()) return false;
        if (!params.path("additionalPermissions").isMissingNode() && !params.path("additionalPermissions").isNull()) return false;
        if (!params.path("kind").isMissingNode() && !params.path("kind").asText().equals("command")) return false;
        JsonNode available = params.path("availableDecisions");
        if (!available.isMissingNode() && !available.isNull() && !available.isArray()) return false;
        String rejectDecision = "decline";
        if (available.isArray()) {
            boolean accept = false, decline = false, cancel = false;
            for (JsonNode decision : available) { if (decision.asText().equals("accept")) accept = true; if (decision.asText().equals("decline")) decline = true; if (decision.asText().equals("cancel")) cancel = true; }
            if (!accept || (!decline && !cancel)) return false;
            if (!decline) rejectDecision = "cancel";
        }
        JsonNode started = run.approvalItems.get(itemId);
        String command = params.path("command").asText(""), cwd = params.path("cwd").asText("");
        String itemCommand = "", itemCwd = "";
        if (started != null) {
            String originalCommand = started.path("command").asText(), originalCwd = started.path("cwd").asText();
            if (!command.isBlank() && !originalCommand.isBlank() && !command.equals(originalCommand)) itemCommand = originalCommand;
            if (!cwd.isBlank() && !originalCwd.isBlank() && !cwd.equals(originalCwd)) itemCwd = originalCwd;
            if (command.isBlank()) command = originalCommand;
            if (cwd.isBlank()) cwd = originalCwd;
        }
        if (command.isBlank() || cwd.isBlank()) return false;
        try { if (!Path.of(cwd).isAbsolute()) return false; } catch (InvalidPathException e) { return false; }
        synchronized (run) {
            if (run.pendingApproval != null) return false;
            run.pendingApproval = new PendingApproval(new ApprovalView(UUID.randomUUID().toString(), command, cwd, params.path("reason").asText(""), itemCommand, itemCwd, rejectDecision, "command", null), event.get("id"));
            return true;
        }
    }
    boolean registerFileApproval(Run run, JsonNode event) {
        JsonNode params = event.path("params");
        String turnId = params.path("turnId").asText(), itemId = params.path("itemId").asText();
        if (!run.commandApprovals || !params.path("threadId").asText().equals(run.threadId) || turnId.isBlank() || (run.turnId != null && !turnId.equals(run.turnId)) || itemId.isBlank()) return false;
        if (!params.path("grantRoot").isMissingNode() && !params.path("grantRoot").isNull()) return false;
        JsonNode item = run.approvalItems.get(itemId), changes = item == null ? null : item.path("changes");
        if (item == null || !item.path("type").asText().equals("fileChange") || !changes.isArray() || changes.isEmpty() || changes.size() > 50) return false;
        long total = 0;
        for (JsonNode change : changes) {
            if (!change.path("path").isTextual() || change.path("path").asText().isBlank() || !change.path("diff").isTextual()) return false;
            if (!Set.of("add", "update", "delete").contains(change.path("kind").path("type").asText())) return false;
            JsonNode move = change.path("kind").path("move_path");
            if (!move.isMissingNode() && !move.isNull() && (!move.isTextual() || move.asText().isBlank())) return false;
            total += change.path("path").asText().length() + change.path("diff").asText().length() + move.asText("").length();
            if (total > 500_000) return false;
        }
        synchronized (run) {
            if (run.pendingApproval != null) return false;
            run.pendingApproval = new PendingApproval(new ApprovalView(UUID.randomUUID().toString(), "", run.cwd, params.path("reason").asText(""), "", "", "decline", "fileChange", changes.deepCopy()), event.get("id"));
            return true;
        }
    }
    boolean registerInput(Run run, JsonNode event) {
        JsonNode params = event.path("params"), questions = params.path("questions");
        String turnId = params.path("turnId").asText();
        if (!params.path("threadId").asText().equals(run.threadId) || turnId.isBlank() || (run.turnId != null && !turnId.equals(run.turnId)) || !questions.isArray() || questions.isEmpty() || questions.size() > 3) return false;
        Set<String> ids = new HashSet<>();
        for (JsonNode question : questions) {
            String id = question.path("id").asText();
            if (id.isBlank() || !ids.add(id) || question.path("question").asText().isBlank()) return false;
            JsonNode options = question.path("options");
            if (!options.isMissingNode() && !options.isNull() && (!options.isArray() || options.size() > 10)) return false;
            if (options.isArray()) { Set<String> labels = new HashSet<>(); for (JsonNode option : options) if (option.path("label").asText().isBlank() || !labels.add(option.path("label").asText())) return false; }
        }
        synchronized (run) {
            if (run.pendingInput != null) return false;
            run.pendingInput = new PendingInput(UUID.randomUUID().toString(), event.get("id"), questions.deepCopy());
            return true;
        }
    }
    static Map<String, Object> inputAnswers(JsonNode questions, Map<String, String> supplied) {
        if (supplied == null || supplied.size() != questions.size()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "모든 질문에 답변하세요.");
        Map<String, Object> result = new LinkedHashMap<>();
        for (JsonNode question : questions) {
            String id = question.path("id").asText(), answer = supplied.get(id);
            if (answer == null || answer.isBlank() || answer.length() > 10_000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "각 질문에 답변하세요.");
            JsonNode options = question.path("options");
            if (options.isArray() && !options.isEmpty() && !question.path("isOther").asBoolean()) {
                boolean found = false; for (JsonNode option : options) if (answer.equals(option.path("label").asText())) found = true;
                if (!found) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "제시된 선택지를 선택하세요.");
            }
            result.put(id, Map.of("answers", List.of(answer)));
        }
        return result;
    }
    static Activity activityFrom(JsonNode event) {
        String method = event.path("method").asText();
        if (!method.equals("item/started") && !method.equals("item/completed")) return null;
        JsonNode item = event.path("params").path("item");
        String id = item.path("id").asText(), type = item.path("type").asText();
        if (id.isBlank() || !Set.of("commandExecution", "fileChange", "mcpToolCall", "webSearch").contains(type)) return null;
        String status = method.equals("item/started") ? "running" : item.path("status").asText("completed");
        return new Activity(id, type, status);
    }
    private synchronized void persist() throws IOException {
        Map<String, List<RunView>> snapshot = new HashMap<>(); history.forEach((id, records) -> snapshot.put(id, records.stream().map(Run::view).toList()));
        JsonStorage.write(mapper, file, snapshot);
    }
    synchronized void checkpoint(Run run) throws IOException {
        long revision;
        synchronized (run) { revision = run.revision; if (revision == run.checkpointedRevision) return; }
        run.saveWarning = false;
        try { persist(); } catch (IOException e) { run.saveWarning = true; throw e; }
        synchronized (run) { run.checkpointedRevision = revision; }
    }
    private synchronized void finishSaving(Run run) {
        try { run.saveWarning = false; persist(); } catch (IOException e) { run.saveWarning = true; log.warn("Codex final response save failed", e); }
        finally { run.finalized = true; }
    }
    private void send(BufferedWriter writer, Object value) throws IOException { synchronized (writer) { writer.write(mapper.writeValueAsString(value)); writer.newLine(); writer.flush(); } }
    @PreDestroy void shutdown() {
        runs.values().forEach(run -> { if (run.process != null) run.process.destroyForcibly(); });
        workers.shutdownNow(); timer.shutdownNow();
        try { workers.awaitTermination(5, TimeUnit.SECONDS); timer.awaitTermination(5, TimeUnit.SECONDS); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
