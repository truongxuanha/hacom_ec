package vn.oks;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.modulith.Modulithic;

/**
 * Entry point of the OKS backend.
 * <p>
 * One codebase, two runtime roles selected by Spring profile: {@code api} serves REST requests,
 * {@code worker} runs background work. Locally both roles run in one process (see application.yml).
 */
@Modulithic(systemName = "OKS Platform", sharedModules = "shared")
@SpringBootApplication
public class OksApplication {

    public static void main(String[] args) {
        SpringApplication.run(OksApplication.class, args);
    }
}
