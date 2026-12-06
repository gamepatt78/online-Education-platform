package com.learnspace.backend.bootstrap;

import java.io.Console;
import java.nio.CharBuffer;
import java.util.Arrays;
import java.util.OptionalInt;

final class StagingAdminBootstrapRunner {

    private final StagingAdminBootstrapService service;

    StagingAdminBootstrapRunner(StagingAdminBootstrapService service) {
        this.service = service;
    }

    void run() {
        if (service.hasAdministrator()) {
            System.out.println("A staging administrator already exists; no changes were made.");
            return;
        }

        Console console = System.console();
        if (console == null) {
            throw new IllegalStateException(
                    "A real interactive terminal is required; no account was created.");
        }

        String email = StagingAdminBootstrapService.normalizeAndValidateEmail(console.readLine(
                "Synthetic administrator email (ls-staging-rehearsal-<UUID>.admin@example.invalid): "));
        char[] password = console.readPassword("Password (16+ characters, at most 72 UTF-8 bytes): ");
        char[] confirmation = null;
        try {
            StagingAdminBootstrapService.validatePassword(
                    password == null ? null : CharBuffer.wrap(password));
            confirmation = console.readPassword("Confirm password: ");
            if (confirmation == null || !Arrays.equals(password, confirmation)) {
                throw new IllegalArgumentException("Password confirmation did not match; no account was created.");
            }
            OptionalInt createdId = service.createAdministrator(email, CharBuffer.wrap(password));
            if (createdId.isPresent()) {
                System.out.println("The staging administrator was created with synthetic ID "
                        + createdId.getAsInt() + ".");
            } else {
                System.out.println("A staging administrator already exists; no changes were made.");
            }
        } finally {
            if (password != null) {
                Arrays.fill(password, '\0');
            }
            if (confirmation != null) {
                Arrays.fill(confirmation, '\0');
            }
        }
    }

}
