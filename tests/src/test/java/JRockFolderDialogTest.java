import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;

import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JTextField;

import org.assertj.swing.core.GenericTypeMatcher;
import org.assertj.swing.finder.JOptionPaneFinder;
import org.assertj.swing.fixture.JOptionPaneFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The JRock folder window, from the folder label's menu: its full path in a field that
 * can be selected and copied, and beside it the button that opens the folder in the
 * platform's file manager.
 *
 * @see JRockGuiFixture for how the application is started and stopped
 */
class JRockFolderDialogTest extends JRockGuiFixture {

    @Test
    @DisplayName("the folder's path can be selected, with an Open button to the right of it")
    void showsASelectablePathAndAnOpenButton() throws Exception {
        awaitReadyCount(1);

        chooseInTheWindowMenu("What is in the JRock folder...");
        JOptionPaneFixture dialog = JOptionPaneFinder.findOptionPane()
                .withTimeout(DIALOG_TIMEOUT_MS).using(robot);

        JTextField path = robot.finder().find(dialog.target(),
                new GenericTypeMatcher<JTextField>(JTextField.class) {
                    @Override protected boolean isMatching(JTextField field) {
                        return "jrockFolderPath".equals(field.getName());
                    }
                });
        assertThat(path.getText()).describedAs("the path shown")
                .isEqualTo(workingDirectory().resolve("__JRock").toAbsolutePath().toString());
        assertThat(path.isEditable()).describedAs("the path, editable").isFalse();
        assertThat(path.isFocusable()).describedAs("the path, selectable").isTrue();

        JButton open = robot.finder().find(dialog.target(),
                new GenericTypeMatcher<JButton>(JButton.class) {
                    @Override protected boolean isMatching(JButton button) {
                        return "openJRockFolder".equals(button.getName());
                    }
                });
        assertThat(open.getText()).isEqualTo("Open");
        assertThat(open.getLocationOnScreen().x)
                .describedAs("the button, to the right of the path")
                .isGreaterThanOrEqualTo(path.getLocationOnScreen().x + path.getWidth());

        String shot = System.getProperty("jrock.folderDialogShot");
        if (shot != null) {
            java.awt.Window w = javax.swing.SwingUtilities.getWindowAncestor(dialog.target());
            java.awt.image.BufferedImage img = new java.awt.Robot().createScreenCapture(
                    new java.awt.Rectangle(w.getLocationOnScreen(), w.getSize()));
            ImageIO.write(img, "png", new File(shot));
        }
        dialog.okButton().click();
    }
}
