package local.aiworkspace;

import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class RunOverviewController {
    private final CodexRunController runs;
    RunOverviewController(CodexRunController runs) { this.runs = runs; }

    @GetMapping("/api/run-summary") ResponseEntity<Map<String, CodexRunController.RunSummary>> summary() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(runs.summaries());
    }
}
