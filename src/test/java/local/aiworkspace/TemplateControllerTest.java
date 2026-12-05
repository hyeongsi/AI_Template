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
        assertEquals(14, controller.list().size());
        var created = controller.create(new TemplateController.Template(null, "기획", "테스트", "설명", "", "", "", "요청 [내용]", "완료"));
        controller.update(created.id(), new TemplateController.Template(null, "개발", "수정", "설명", "", "", "", "수정된 [내용]", "완료"));
        var reloaded = new TemplateController(mapper, directory.toString());
        assertEquals(15, reloaded.list().size());
        assertEquals("수정된 [내용]", reloaded.list().get(14).prompt());
        assertEquals(created.id(), reloaded.list().get(14).id());
    }

    @Test void rejectsMissingTitleOrPrompt() throws Exception {
        var controller = new TemplateController(new ObjectMapper(), directory.toString());
        var invalid = new TemplateController.Template(null, "", "", "", "", "", "", "", "");
        assertThrows(ResponseStatusException.class, () -> controller.create(invalid));
        assertEquals(14, controller.list().size());
    }

    @Test void offersCommonRulesToExistingUsersAndPreservesEdits() throws Exception {
        var mapper = new ObjectMapper();
        var saved = java.util.List.of(new TemplateController.Template("user", "기획", "사용자", "", "", "", "", "사용자 내용", ""));
        JsonStorage.write(mapper, directory.resolve("templates.json"), saved);
        String before = java.nio.file.Files.readString(directory.resolve("templates.json"));
        var controller = new TemplateController(mapper, directory.toString());
        assertEquals(2, controller.list().size());
        assertEquals(before, java.nio.file.Files.readString(directory.resolve("templates.json")));
        var common = controller.list().stream().filter(t -> t.id().equals("playbook-common-rules")).findFirst().orElseThrow();
        assertTrue(common.prompt().contains("요청 범위 및 인수 조건"));
        controller.update(common.id(), new TemplateController.Template(null, common.cat(), common.title(), "", "", "", "", "내 공통 규칙", ""));
        var reloaded = new TemplateController(mapper, directory.toString());
        assertEquals(2, reloaded.list().size());
        assertEquals("내 공통 규칙", reloaded.list().get(1).prompt());
    }
}
