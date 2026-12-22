package vn.oks.identity.application.command;

/**
 * What was typed in the address field of a sign-in that has no address in it, in the form that may be kept in the audit
 * trail. The field is the client's to fill with anything, and with a person's password when the fields were mixed up; so
 * what is kept is short, has no characters that break a log line or a JSON column, and is never what was typed as the
 * password.
 *
 * @param text what is kept
 * @param truncated whether there was more
 */
record EnteredAddress(String text, boolean truncated) {

    /** In code points, not chars: nothing is cut in the middle of a character. An address is 254 at most. */
    static final int MAX_KEPT = 64;

    /** Stands for what was typed when it is what was typed as the password. */
    static final String SAME_AS_PASSWORD = "[the password]";

    private static final int REPLACEMENT = '\uFFFD';

    static EnteredAddress of(String typed, String password) {
        // Both ends may be spaces that a form added; the password is compared the way a person would see it.
        if (typed.strip().equals(password.strip())) {
            return new EnteredAddress(SAME_AS_PASSWORD, false);
        }
        StringBuilder kept = new StringBuilder(MAX_KEPT);
        int index = 0;
        int count = 0;
        // Only as much as is kept is looked at, whatever the size of what was typed.
        while (index < typed.length() && count < MAX_KEPT) {
            int codePoint = typed.codePointAt(index);
            index += Character.charCount(codePoint);
            kept.appendCodePoint(isSafe(codePoint) ? codePoint : REPLACEMENT);
            count++;
        }
        return new EnteredAddress(kept.toString(), index < typed.length());
    }

    /**
     * Control characters (a line break among them, and U+0000 which a database column cannot hold), formatting ones such
     * as the one that turns text around, separators of lines, and the halves of a surrogate pair that has no other half.
     */
    private static boolean isSafe(int codePoint) {
        if (Character.isISOControl(codePoint)) {
            return false;
        }
        return switch (Character.getType(codePoint)) {
            case Character.FORMAT,
                    Character.SURROGATE,
                    Character.LINE_SEPARATOR,
                    Character.PARAGRAPH_SEPARATOR,
                    Character.UNASSIGNED -> false;
            default -> true;
        };
    }
}
