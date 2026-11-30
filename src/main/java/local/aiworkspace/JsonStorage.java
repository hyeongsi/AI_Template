package local.aiworkspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AccessDeniedException;

final class JsonStorage {
    private JsonStorage() {}

    static void write(ObjectMapper mapper, Path file, Object value) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "workspace-", ".tmp");
        try {
            mapper.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), value);
            for (int attempt = 0; ; attempt++) {
                try { Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); break; }
                catch (AccessDeniedException e) {
                    if (attempt == 19) throw e;
                    try { Thread.sleep(10); }
                    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new IOException("파일 저장이 중단됐습니다.", interrupted); }
                }
            }
        } finally { Files.deleteIfExists(temp); }
    }
}
