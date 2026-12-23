package vn.oks.platform.security;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.util.List;
import org.junit.jupiter.api.Test;

class TolerantSessionSerializerTests {

    private final TolerantSessionSerializer serializer =
            new TolerantSessionSerializer(getClass().getClassLoader());

    @Test
    void whatIsStoredIsReadBack() {
        List<String> value = List.of("a", "b");

        assertThat(serializer.deserialize(serializer.serialize(value))).isEqualTo(value);
    }

    @Test
    void nothingIsNothing() {
        assertThat(serializer.serialize(null)).isEmpty();
        assertThat(serializer.deserialize(null)).isNull();
        assertThat(serializer.deserialize(new byte[0])).isNull();
    }

    @Test
    void bytesThatAreNoObjectAreNothing() {
        assertThat(serializer.deserialize("not a serialized object".getBytes(UTF_8)))
                .isNull();
    }

    /** What is left after a class was renamed or moved: a well-formed stream that names a class that is not there. */
    @Test
    void anObjectOfAClassThatIsGoneIsNothing() throws Exception {
        byte[] stream = serialize(new Gone());
        byte[] renamed = new String(stream, java.nio.charset.StandardCharsets.ISO_8859_1)
                .replace("Gone", "Away")
                .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);

        assertThat(serializer.deserialize(renamed)).isNull();
    }

    private static byte[] serialize(Object value) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(value);
        }
        return bytes.toByteArray();
    }

    private record Gone() implements Serializable {}
}
