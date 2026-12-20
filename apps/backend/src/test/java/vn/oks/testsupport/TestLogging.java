package vn.oks.testsupport;

import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.logging.LoggingSystemProperty;

/**
 * Logging is configured for the whole JVM, so a test whose context asks for a structured format has to hand it back.
 */
public final class TestLogging {

    private TestLogging() {}

    /**
     * Marks logging as not configured, so that the next context to start applies its own format. Spring Boot copies the
     * structured format into a system property that it never overwrites, so clearing it is part of that.
     */
    public static void reset() {
        LoggingSystem.get(TestLogging.class.getClassLoader()).cleanUp();
        System.clearProperty(LoggingSystemProperty.CONSOLE_STRUCTURED_FORMAT.getEnvironmentVariableName());
    }
}
