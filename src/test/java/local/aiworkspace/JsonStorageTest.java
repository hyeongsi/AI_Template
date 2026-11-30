package local.aiworkspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.Executors;
import static org.junit.jupiter.api.Assertions.*;

class JsonStorageTest {
    @TempDir Path directory;

    @Test void replacesCompleteJsonWhileReadersAccessTheFile() throws Exception {
        var mapper = new ObjectMapper();
        var file = directory.resolve("data.json");
        JsonStorage.write(mapper, file, Map.of("version", 0));
        var worker = Executors.newSingleThreadExecutor();
        try {
            var writer = worker.submit(() -> {
                for (int i = 1; i <= 100; i++) JsonStorage.write(mapper, file, Map.of("version", i));
                return null;
            });
            while (!writer.isDone()) assertTrue(mapper.readTree(Files.readString(file)).has("version"));
            writer.get();
            assertEquals(100, mapper.readTree(Files.readString(file)).path("version").asInt());
        } finally { worker.shutdownNow(); }
    }

    @Test void leavesPreviousDataIntactIfSerializationFails() throws Exception {
        var mapper = new ObjectMapper();
        var file = directory.resolve("data.json");
        JsonStorage.write(mapper, file, Map.of("version", 1));
        assertThrows(Exception.class, () -> JsonStorage.write(mapper, file, new Object()));
        assertEquals(1, mapper.readTree(Files.readString(file)).path("version").asInt());
    }
}
