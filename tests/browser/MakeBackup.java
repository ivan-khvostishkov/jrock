import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * A backup as JRock writes one, of a folder given: for restore-in-browser.js, which needs
 * a real backup to restore.
 *
 * <pre>
 *     javac -encoding UTF-8 --release 11 -d out JRock.java
 *     java -cp out tests/browser/MakeBackup.java  folder  backup.zip
 * </pre>
 */
public final class MakeBackup {
    public static void main(String[] args) throws Exception {
        Class<?> jrock = Class.forName("JRock");
        Field dir = jrock.getDeclaredField("workingDir");
        dir.setAccessible(true);
        dir.set(null, Paths.get(args[0]).toAbsolutePath());
        Method write = jrock.getDeclaredMethod("writeBackup", Path.class);
        write.setAccessible(true);
        write.invoke(null, Paths.get(args[1]).toAbsolutePath());
    }
}
