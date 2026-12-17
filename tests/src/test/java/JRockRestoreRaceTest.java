import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A restore replaces __JRock/ while the window may still be writing into it - the log
 * and the prompt autosave through jrock<digits>.tmp files that live a few milliseconds.
 * Deleting must take files vanishing under it in its stride, and JRock's own writes into
 * the folder being replaced are held off until it is done. No GUI.
 */
class JRockRestoreRaceTest {

    @Test
    @DisplayName("deleting a folder survives temporary files coming and going in it")
    void deletesThroughVanishingFiles() throws Exception {
        Path dir = Files.createTempDirectory("jrock-race");
        for (int i = 0; i < 300; i++) Files.write(dir.resolve("m" + i + ".txt"), new byte[64]);
        AtomicBoolean stop = new AtomicBoolean();
        Thread churn = new Thread(() -> {
            while (!stop.get()) {
                try {
                    Path tmp = Files.createTempFile(dir, "jrock", ".tmp");
                    Files.deleteIfExists(tmp);
                } catch (Exception gone) {
                    // the folder went: that is the test working
                }
            }
        });
        churn.start();
        Method delete = JRock.class.getDeclaredMethod("deleteRecursively", Path.class);
        delete.setAccessible(true);
        try {
            delete.invoke(null, dir);
        } finally {
            stop.set(true);
            churn.join();
        }
        assertThat(dir).describedAs("the folder, deleted while files came and went in it")
                .doesNotExist();
    }

    @Test
    @DisplayName("while a folder is held for a restore, JRock's own writes into it are dropped")
    void holdsWritesIntoTheFolderBeingReplaced() throws Exception {
        Path dir = Files.createTempDirectory("jrock-held");
        Field held = JRock.class.getDeclaredField("writesHeldUnder");
        held.setAccessible(true);
        Method write = JRock.class.getDeclaredMethod("atomicWriteQuietly", Path.class, String.class);
        write.setAccessible(true);
        held.set(null, dir.toAbsolutePath().normalize());
        try {
            write.invoke(null, dir.resolve("jrock-log.txt"), "old session");
            assertThat(dir.resolve("jrock-log.txt")).doesNotExist();
        } finally {
            held.set(null, null);
        }
        write.invoke(null, dir.resolve("jrock-log.txt"), "new session");
        assertThat(dir.resolve("jrock-log.txt")).hasContent("new session");
    }

    @Test
    @DisplayName("a restored folder is moved into place, by rename or by copy")
    void movesTheRestoredFolderIntoPlace() throws Exception {
        Path base = Files.createTempDirectory("jrock-move");
        Path from = Files.createDirectories(base.resolve("staging/__JRock/messages"));
        Files.write(from.resolve("a.txt"), "a".getBytes());
        Files.write(base.resolve("staging/__JRock/bedrock-key.txt"), "key".getBytes());
        Path to = base.resolve("__JRock");
        // File by file, every one checked, and counted - never one rename of the folder,
        // which the browser's storage answered as done while leaving the files behind.
        long moved = JRock.moveTree(base.resolve("staging/__JRock"), to);
        assertThat(moved).isEqualTo(2);
        assertThat(to.resolve("messages/a.txt")).hasContent("a");
        assertThat(to.resolve("bedrock-key.txt")).hasContent("key");
        assertThat(base.resolve("staging/__JRock")).doesNotExist();
    }
}
