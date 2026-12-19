package vn.oks;

import org.springframework.boot.SpringApplication;

/**
 * Runs the application against a throwaway PostgreSQL container, without docker-compose.
 */
public class TestOksApplication {

    public static void main(String[] args) {
        SpringApplication.from(OksApplication::main)
                .with(TestcontainersConfiguration.class)
                .run(args);
    }
}
