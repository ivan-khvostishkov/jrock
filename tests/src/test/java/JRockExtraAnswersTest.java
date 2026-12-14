import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Extra answers: with an Append limit, more of the assistant's own answers from before
 * it go too, without the operator messages they answered.
 */
class JRockExtraAnswersTest {

    /** The two roles as the log writes them. */
    private static final String HUMAN = "HUMAN OPERATOR";
    private static final String ASSISTANT = "OPERATOR'S ASSISTANT";

    /** 40 exchanges: q1, a1, q2, a2, ... q40, a40. */
    private static List<String[]> dialog() {
        List<String[]> d = new ArrayList<>();
        for (int i = 1; i <= 40; i++) {
            d.add(new String[] { HUMAN, "q" + i });
            d.add(new String[] { ASSISTANT, "a" + i });
        }
        return d;
    }

    private static String texts(List<String[]> turns) {
        StringBuilder b = new StringBuilder();
        for (String[] t : turns) b.append(b.length() == 0 ? "" : " ").append(t[1]);
        return b.toString();
    }

    @Test
    @DisplayName("limit 5 and 20 extra: answers 16-35 alone, then the last five exchanges")
    void twentyAnswersThenFiveExchanges() {
        List<String[]> sent = JRock.limitHistory(dialog(), 5, 20);
        StringBuilder want = new StringBuilder();
        for (int i = 16; i <= 35; i++) want.append(want.length() == 0 ? "" : " ").append("a").append(i);
        for (int i = 36; i <= 40; i++) want.append(" q").append(i).append(" a").append(i);
        assertThat(texts(sent)).isEqualTo(want.toString());
        long answers = sent.stream().filter(t -> ASSISTANT.equals(t[0])).count();
        long questions = sent.stream().filter(t -> HUMAN.equals(t[0])).count();
        assertThat(answers).isEqualTo(25);
        assertThat(questions).isEqualTo(5);
    }

    @Test
    @DisplayName("none extra, no limit, or more extra than there are: what there is")
    void edges() {
        assertThat(texts(JRock.limitHistory(dialog(), 5, 0)))
                .isEqualTo(texts(JRock.limitHistory(dialog(), 5)));
        assertThat(JRock.limitHistory(dialog(), 0, 20)).hasSize(80);   // everything already
        List<String[]> all = JRock.limitHistory(dialog(), 5, 1000);
        assertThat(all).hasSize(35 + 10);                               // every earlier answer
        assertThat(all.get(0)[1]).isEqualTo("a1");
    }
}
