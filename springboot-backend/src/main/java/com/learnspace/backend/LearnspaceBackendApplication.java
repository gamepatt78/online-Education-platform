package com.learnspace.backend;

import com.learnspace.backend.bootstrap.StagingAdminBootstrapApplication;
import java.util.Arrays;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;

@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class LearnspaceBackendApplication {

    private static final String STAGING_ADMIN_BOOTSTRAP_FLAG = "--run-staging-admin-bootstrap";

    public static void main(String[] args) {
        boolean bootstrapRequested = Arrays.stream(args)
                .anyMatch(argument -> argument.startsWith(STAGING_ADMIN_BOOTSTRAP_FLAG));
        if (bootstrapRequested) {
            if (args.length != 1 || !STAGING_ADMIN_BOOTSTRAP_FLAG.equals(args[0])) {
                throw new IllegalArgumentException(
                        "The staging administrator bootstrap accepts no other command-line arguments.");
            }
            StagingAdminBootstrapApplication.run();
            return;
        }
        SpringApplication.run(LearnspaceBackendApplication.class, args);
    }
}
