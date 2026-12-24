package vn.oks.media.application.command;

import java.util.regex.Pattern;

/** Text from outside, such as an address, as it can be logged. */
final class LogText {

    private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}+");

    private LogText() {}

    /** A line break would start a line that looks like one of ours. */
    static String oneLine(String text) {
        return CONTROL.matcher(text).replaceAll(" ");
    }
}
