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

        // And Help (F1) beside it, which opens the Help window - Configure not needed.
        JButton help = robot.finder().find(dialog.target(),
                new GenericTypeMatcher<JButton>(JButton.class) {
                    @Override protected boolean isMatching(JButton button) {
                        return "folderHelp".equals(button.getName());
                    }
                });
        assertThat(help.getText()).isEqualTo("Help (F1)");
        assertThat(help.getLocationOnScreen().x)
                .describedAs("Help, to the right of Open")
                .isGreaterThanOrEqualTo(open.getLocationOnScreen().x + open.getWidth());

        String shot = System.getProperty("jrock.folderDialogShot");
        if (shot != null) {
            java.awt.Window w = javax.swing.SwingUtilities.getWindowAncestor(dialog.target());
            java.awt.image.BufferedImage img = new java.awt.Robot().createScreenCapture(
                    new java.awt.Rectangle(w.getLocationOnScreen(), w.getSize()));
            ImageIO.write(img, "png", new File(shot));
        }
        dialog.okButton().click();
    }

    @Test
    @DisplayName("Help (F1) in the folder window opens the Help window, with the logo and the links last")
    void helpOpensFromTheFolderWindow() throws Exception {
        awaitReadyCount(1);

        chooseInTheWindowMenu("What is in the JRock folder...");
        JOptionPaneFixture dialog = JOptionPaneFinder.findOptionPane()
                .withTimeout(DIALOG_TIMEOUT_MS).using(robot);
        JButton help = robot.finder().find(dialog.target(),
                new GenericTypeMatcher<JButton>(JButton.class) {
                    @Override protected boolean isMatching(JButton button) {
                        return "folderHelp".equals(button.getName());
                    }
                });
        press(help);

        javax.swing.JLabel logo = robot.finder().find(
                new GenericTypeMatcher<javax.swing.JLabel>(javax.swing.JLabel.class) {
                    @Override protected boolean isMatching(javax.swing.JLabel label) {
                        return "jrockLogo".equals(label.getName()) && label.isShowing();
                    }
                });
        assertThat(logo.getIcon()).describedAs("the logo").isNotNull();
        java.awt.Window helpWindow = javax.swing.SwingUtilities.getWindowAncestor(logo);
        assertThat(helpWindow).describedAs("the Help window").isNotNull();

        // The two links come after the notes: the GitHub link is the lowest label.
        java.util.List<javax.swing.JLabel> labels = new java.util.ArrayList<>(robot.finder()
                .findAll((java.awt.Container) helpWindow,
                        new GenericTypeMatcher<javax.swing.JLabel>(javax.swing.JLabel.class) {
                            @Override protected boolean isMatching(javax.swing.JLabel l) {
                                return l.getText() != null && (l.getText().contains("github.com")
                                        || l.getText().contains("NoSocial.Net"));
                            }
                        }));
        javax.swing.JLabel title = labels.stream()
                .filter(l -> l.getText().contains("NoSocial.Net")).findFirst().orElse(null);
        javax.swing.JLabel github = labels.stream()
                .filter(l -> l.getText().contains("github.com")).findFirst().orElse(null);
        assertThat(title).describedAs("the title line").isNotNull();
        assertThat(title.getText()).contains("\u00a9 2026 NoSocial.Net");
        assertThat(github).describedAs("the GitHub link").isNotNull();
        javax.swing.JTextArea notes = robot.finder().find((java.awt.Container) helpWindow,
                new GenericTypeMatcher<javax.swing.JTextArea>(javax.swing.JTextArea.class) {
                    @Override protected boolean isMatching(javax.swing.JTextArea a) {
                        return a.getBorder() instanceof javax.swing.border.CompoundBorder
                                && a.getText().contains("Clock and the date");
                    }
                });
        assertThat(javax.swing.SwingUtilities.convertPoint(github, 0, 0, notes).y)
                .describedAs("the GitHub link, below the notes")
                .isGreaterThan(notes.getHeight());

        org.assertj.swing.edt.GuiActionRunner.execute(() -> { helpWindow.dispose(); return null; });
        dialog.okButton().click();
    }
}
