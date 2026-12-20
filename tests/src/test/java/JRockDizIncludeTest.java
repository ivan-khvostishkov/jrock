import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.nio.file.Paths;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A .diz - the doc inventory's <name>-file_id.diz - is included as the text file it is. */
class JRockDizIncludeTest {

    @Test
    @DisplayName("a file_id.diz is included as text")
    void dizIsText() throws Exception {
        Method kind = JRock.class.getDeclaredMethod("includeKindOf", java.nio.file.Path.class);
        kind.setAccessible(true);
        assertThat(kind.invoke(null, Paths.get("2026-06-14-DHL-Parcel-file_id.diz"))).isEqualTo("txt");
        assertThat(kind.invoke(null, Paths.get("FILE_ID.DIZ"))).isEqualTo("txt");
    }
}
