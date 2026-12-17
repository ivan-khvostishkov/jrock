import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.edt.GuiTask;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The backup password: with one set, a backup is an AES-256 zip (WinZip AES) that only
 * that password opens, and the password itself is never in it.
 *
 * @see JRockGuiFixture for how the application is started and stopped
 */
class JRockBackupPasswordTest extends JRockGuiFixture {

    private static final long BACKUP_TIMEOUT_SECONDS = 30;

    @Test
    @DisplayName("an AES zip opens with its password, and says so plainly with the wrong one or none")
    void aesZipRoundTrip() throws Exception {
        Path zip = Files.createTempFile("jrock-aes", ".zip");
        byte[] big = new byte[200_000];
        new java.util.Random(7).nextBytes(big);
        try (JRock.AesZip.Writer w = new JRock.AesZip.Writer(Files.newOutputStream(zip),
                "pass word".toCharArray())) {
            w.directory("__JRock/");
            w.file("__JRock/bedrock-key.txt",
                    new ByteArrayInputStream("ABSK-1\n".getBytes(StandardCharsets.UTF_8)), 0);
            w.file("__JRock/big.bin", new ByteArrayInputStream(big), System.currentTimeMillis());
        }
        Map<String, byte[]> got = new TreeMap<>();
        JRock.AesZip.read(Files.newInputStream(zip), "pass word".toCharArray(),
                (name, dir, data, modified) -> { if (!dir) got.put(name, data.readAllBytes()); });
        assertThat(got).containsOnlyKeys("__JRock/bedrock-key.txt", "__JRock/big.bin");
        assertThat(got.get("__JRock/big.bin")).isEqualTo(big);
        assertThat(new String(got.get("__JRock/bedrock-key.txt"), StandardCharsets.UTF_8))
                .isEqualTo("ABSK-1\n");

        assertThatThrownBy(() -> JRock.AesZip.read(Files.newInputStream(zip),
                "other".toCharArray(), (n, d, data, m) -> data.readAllBytes()))
                .isInstanceOf(IOException.class).hasMessageContaining("does not open");
        assertThatThrownBy(() -> JRock.AesZip.read(Files.newInputStream(zip), null,
                (n, d, data, m) -> data.readAllBytes()))
                .isInstanceOf(IOException.class).hasMessageContaining("no backup password");

        // The contents are not in the file as they were: the key is not there to grep.
        String raw = new String(Files.readAllBytes(zip), StandardCharsets.ISO_8859_1);
        assertThat(raw).doesNotContain("ABSK-1");
        Files.delete(zip);
    }

    @Test
    @DisplayName("with a backup password, the backup is encrypted and does not hold the password")
    void backupIsEncryptedWithoutItsPassword() throws Exception {
        awaitReadyCount(1);
        Path jrock = workingDirectory().resolve("__JRock");
        Files.write(jrock.resolve("backup-password.txt"),
                "correct horse\n".getBytes(StandardCharsets.UTF_8));
        Files.write(jrock.resolve("bedrock-key.txt"), "ABSK-secret\n".getBytes(StandardCharsets.UTF_8));

        Method backup = JRock.class.getDeclaredMethod("backupLog", javax.swing.JFrame.class,
                Class.forName("JRock$LogView"), java.util.function.Consumer.class, boolean.class);
        backup.setAccessible(true);
        Object ui = field("ui").get(null);
        java.lang.reflect.Field logField = ui.getClass().getDeclaredField("log");
        logField.setAccessible(true);
        final Object log = logField.get(ui);
        GuiActionRunner.execute(new GuiTask() {
            @Override protected void executeInEDT() throws Exception {
                backup.invoke(null, window.target(), log, (java.util.function.Consumer<Boolean>) open -> { },
                        false);
            }
        });
        awaitLogLine("Backed up ", BACKUP_TIMEOUT_SECONDS);

        Path zip;
        try (java.util.stream.Stream<Path> in = Files.list(workingDirectory().resolve("__JRock.bak"))) {
            zip = in.filter(p -> p.getFileName().toString().endsWith(".zip")).findFirst().get();
        }
        Map<String, byte[]> got = new TreeMap<>();
        JRock.AesZip.read(Files.newInputStream(zip), "correct horse".toCharArray(),
                (name, dir, data, modified) -> { if (!dir) got.put(name, data.readAllBytes()); });
        assertThat(got).containsKey("__JRock/bedrock-key.txt")
                .doesNotContainKey("__JRock/backup-password.txt");
        assertThat(new String(got.get("__JRock/bedrock-key.txt"), StandardCharsets.UTF_8))
                .isEqualTo("ABSK-secret\n");
        assertThatThrownBy(() -> JRock.AesZip.read(Files.newInputStream(zip),
                "wrong".toCharArray(), (n, d, data, m) -> data.readAllBytes()))
                .isInstanceOf(IOException.class);
    }

    @Test
    @DisplayName("an encrypted backup restores with its password, and a wrong one is refused before anything is deleted")
    void encryptedBackupRestores() throws Exception {
        awaitReadyCount(1);
        Path jrock = workingDirectory().resolve("__JRock");
        Files.write(jrock.resolve("backup-password.txt"), "pw-1\n".getBytes(StandardCharsets.UTF_8));
        Files.write(jrock.resolve("note.txt"), "kept\n".getBytes(StandardCharsets.UTF_8));
        Method write = JRock.class.getDeclaredMethod("writeBackup", Path.class);
        write.setAccessible(true);
        Path zip = workingDirectory().resolve("__JRock.bak").resolve("t.zip");
        write.invoke(null, zip);

        Method unpack = JRock.class.getDeclaredMethod("unpackBackup", Path.class, Path.class);
        unpack.setAccessible(true);
        Path target = Files.createTempDirectory("jrock-restore");
        long files = (Long) unpack.invoke(null, zip, target);
        assertThat(files).isPositive();
        assertThat(new String(Files.readAllBytes(target.resolve("__JRock/note.txt")),
                StandardCharsets.UTF_8)).isEqualTo("kept\n");
        assertThat(target.resolve("__JRock/backup-password.txt")).doesNotExist();

        Method check = JRock.class.getDeclaredMethod("checkBackupOpens", Path.class);
        check.setAccessible(true);
        check.invoke(null, zip);   // the right password: no complaint
        Files.write(jrock.resolve("backup-password.txt"), "pw-2\n".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> {
            try {
                check.invoke(null, zip);
            } catch (java.lang.reflect.InvocationTargetException e) {
                throw e.getCause();
            }
        }).isInstanceOf(IOException.class).hasMessageContaining("does not open");
    }
}
