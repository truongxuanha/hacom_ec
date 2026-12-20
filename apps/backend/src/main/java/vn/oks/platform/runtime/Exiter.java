package vn.oks.platform.runtime;

/** Ends the process. A test registers its own to read the exit code instead. */
@FunctionalInterface
interface Exiter {

    void exit(int code);
}
