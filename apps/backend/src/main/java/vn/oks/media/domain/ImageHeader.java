package vn.oks.media.domain;

import java.util.Optional;
import org.jmolecules.ddd.annotation.ValueObject;

/**
 * What a picture file says about itself at its beginning. Whether the rest can be read is not known.
 *
 * @param width in pixels, before any rotation the file asks for; so is the height
 */
@ValueObject
public record ImageHeader(Type type, int width, int height) {

    private static final int START_OF_SCAN = 0xda;
    private static final int END = 0xd9;

    /** The types that are accepted. SVG is not one: it is a document that can hold scripts. */
    public enum Type {
        JPEG("image/jpeg"),
        PNG("image/png"),
        GIF("image/gif"),
        WEBP("image/webp");

        private final String mediaType;

        Type(String mediaType) {
            this.mediaType = mediaType;
        }

        public String mediaType() {
            return mediaType;
        }
    }

    /** By the content alone. Empty when it is none of the types, or ends before it has told its size. */
    public static Optional<ImageHeader> read(byte[] file) {
        if (startsWith(file, 0, "\u00ff\u00d8\u00ff")) {
            return jpeg(file);
        }
        if (startsWith(file, 0, "\u0089PNG\r\n\u001a\n") && startsWith(file, 12, "IHDR") && file.length >= 24) {
            return header(Type.PNG, bigEndian(file, 16, 4), bigEndian(file, 20, 4));
        }
        if ((startsWith(file, 0, "GIF87a") || startsWith(file, 0, "GIF89a")) && file.length >= 10) {
            return header(Type.GIF, littleEndian(file, 6, 2), littleEndian(file, 8, 2));
        }
        if (startsWith(file, 0, "RIFF") && startsWith(file, 8, "WEBP")) {
            return webp(file);
        }
        return Optional.empty();
    }

    /**
     * The size is in the first segment that starts a frame, behind any number of others, such as one with a preview. Bytes
     * between two segments are skipped, as libjpeg does it.
     */
    private static Optional<ImageHeader> jpeg(byte[] file) {
        int at = 2;
        while (at + 9 <= file.length) {
            int marker = unsigned(file, at + 1);
            if (unsigned(file, at) != 0xff || marker == 0xff) {
                // A stray byte or a fill byte; the marker is still to come.
                at++;
            } else if (standsAlone(marker)) {
                at += 2;
            } else if (startsFrame(marker)) {
                return header(Type.JPEG, bigEndian(file, at + 7, 2), bigEndian(file, at + 5, 2));
            } else {
                int length = bigEndian(file, at + 2, 2);
                if (length < 2 || marker == START_OF_SCAN || marker == END) {
                    break;
                }
                at += 2 + length;
            }
        }
        return Optional.empty();
    }

    /** Has no length behind it: no marker at all, but a byte 0xff of data, or one that belongs into the data. */
    private static boolean standsAlone(int marker) {
        return marker <= 1 || (marker >= 0xd0 && marker <= 0xd7);
    }

    private static boolean startsFrame(int marker) {
        // The three in between are tables and an extension.
        return marker >= 0xc0 && marker <= 0xcf && marker != 0xc4 && marker != 0xc8 && marker != 0xcc;
    }

    private static Optional<ImageHeader> webp(byte[] file) {
        if (startsWith(file, 12, "VP8 ") && startsWith(file, 23, "\u009d\u0001*") && file.length >= 30) {
            return header(Type.WEBP, littleEndian(file, 26, 2) & 0x3fff, littleEndian(file, 28, 2) & 0x3fff);
        }
        if (startsWith(file, 12, "VP8L") && startsWith(file, 20, "/") && file.length >= 25) {
            int sizes = littleEndian(file, 21, 4);
            return header(Type.WEBP, (sizes & 0x3fff) + 1, (sizes >> 14 & 0x3fff) + 1);
        }
        if (startsWith(file, 12, "VP8X") && file.length >= 30) {
            return header(Type.WEBP, littleEndian(file, 24, 3) + 1, littleEndian(file, 27, 3) + 1);
        }
        return Optional.empty();
    }

    private static Optional<ImageHeader> header(Type type, int width, int height) {
        return width > 0 && height > 0 ? Optional.of(new ImageHeader(type, width, height)) : Optional.empty();
    }

    /** @param expected one character for each byte */
    private static boolean startsWith(byte[] file, int from, String expected) {
        if (file.length < from + expected.length()) {
            return false;
        }
        for (int i = 0; i < expected.length(); i++) {
            if (unsigned(file, from + i) != expected.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static int bigEndian(byte[] file, int from, int bytes) {
        int value = 0;
        for (int i = 0; i < bytes; i++) {
            value = value << 8 | unsigned(file, from + i);
        }
        return value;
    }

    private static int littleEndian(byte[] file, int from, int bytes) {
        int value = 0;
        for (int i = bytes - 1; i >= 0; i--) {
            value = value << 8 | unsigned(file, from + i);
        }
        return value;
    }

    private static int unsigned(byte[] file, int at) {
        return Byte.toUnsignedInt(file[at]);
    }
}
