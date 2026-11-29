package local.aiworkspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class TemplateControllerTest {
    @TempDir Path directory;

    @Test void savesAndReloadsCreatedAndUpdatedTemplates() throws Exception {
        var mapper = new ObjectMapper();
        var controller = new TemplateController(mapper, directory.toString());
        assertEquals(13, controller.list().size());
        var created = controller.create(new TemplateController.Template(null, "기획", "테스트", "설명", "", "", "", "요청 [내용]", "완료"));
        controller.update(created.id(), new TemplateController.Template(null, "개발", "수정", "설명", "", "", "", "수정된 [내용]", "완료"));
        var reloaded = new TemplateController(mapper, directory.toString());
        assertEquals(14, reloaded.list().size());
        assertEquals("수정된 [내용]", reloaded.list().get(13).prompt());
        assertEquals(created.id(), reloaded.list().get(13).id());
    }

    @Test void rejectsMissingTitleOrPrompt() throws Exception {
        var controller = new TemplateController(new ObjectMapper(), directory.toString());
        var invalid = new TemplateController.Template(null, "", "", "", "", "", "", "", "");
        assertThrows(ResponseStatusException.class, () -> controller.create(invalid));
        assertEquals(13, controller.list().size());
    }
}
