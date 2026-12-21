import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The folders JRock writes in __JRock/ are its own, and never offered for removal as
 * leftovers - camera/ among them, where the photos are kept.
 */
class JRockOwnFoldersTest {

    @Test
    @DisplayName("camera/, wav/, includes/, urls/ and messages/ are JRock's own folders")
    void ownFolders() throws Exception {
        Method own = JRock.class.getDeclaredMethod("jrockDirOwnNames");
        own.setAccessible(true);
        @SuppressWarnings("unchecked")
        Set<String> names = (Set<String>) own.invoke(null);
        assertThat(names).contains("camera", "wav", "includes", "urls", "messages");
    }
}
