package vn.oks.platform.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class CacheKeysTests {

    private record Pair(String first, String second) {}

    private record Other(String first, String second) {}

    private enum Labelled {
        ONE,
        TWO;

        @Override
        public String toString() {
            return "the same label";
        }
    }

    @Test
    void aStringAndASingleValueKeepTheirPlainText() {
        UUID id = UUID.randomUUID();

        assertThat(CacheKeys.text("products:42")).isEqualTo("products:42");
        assertThat(CacheKeys.text(id)).isEqualTo(id.toString());
        assertThat(CacheKeys.text(Labelled.ONE)).isEqualTo("ONE");
    }

    @Test
    void differentKeysNeverShareAText() {
        assertThat(Stream.<Object>of(
                                Arrays.asList("a,b", "c"),
                                Arrays.asList("a", "b,c"),
                                Arrays.asList("a", null),
                                Arrays.asList("a", "null"),
                                Arrays.asList("a", "~"),
                                List.of("a", "b"),
                                List.of("a\",\"b"),
                                List.of("a\\", "b"),
                                List.of("a\\\",\"b"),
                                List.of(List.of("a"), "b"),
                                List.of(List.of("a", "b")),
                                Set.of("a"),
                                List.of("a"),
                                Map.of("a", "b"),
                                new Pair("a", "b"),
                                new Other("a", "b"),
                                "a",
                                "[\"a\"]",
                                "\u0001[\"a\"]",
                                Labelled.ONE,
                                Labelled.TWO)
                        .map(CacheKeys::text))
                .doesNotHaveDuplicates();
    }

    /** Two processes may walk equal sets in different orders; enum constants, for one, hash by identity. */
    @Test
    void theOrderOfASetOrAMapDoesNotMatter() {
        Map<String, Integer> forwards = new LinkedHashMap<>();
        forwards.put("a", 1);
        forwards.put("b", 2);
        Map<String, Integer> backwards = new LinkedHashMap<>();
        backwards.put("b", 2);
        backwards.put("a", 1);

        assertThat(CacheKeys.text(forwards)).isEqualTo(CacheKeys.text(backwards));
        assertThat(CacheKeys.text(new LinkedHashSet<>(List.of("a", "b"))))
                .isEqualTo(CacheKeys.text(new LinkedHashSet<>(List.of("b", "a"))));
    }

    @Test
    void anArrayIsWrittenByItsElements() {
        assertThat(CacheKeys.text(new int[] {1, 2}))
                .isEqualTo(CacheKeys.text(new int[] {1, 2}))
                .isNotEqualTo(CacheKeys.text(new int[] {12}));
    }

    @Test
    void aPartWithoutATextOfItsOwnIsRejected() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CacheKeys.text(List.of(new Object())))
                .withMessageContaining("toString");
    }
}
