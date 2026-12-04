package com.learnspace.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PrivateObjectStorageTest {
    @Test
    void usesOnlyTheApiKeyHeaderForAnOpaqueSecret() {
        var storage = new PrivateObjectStorage("https://storage.example.test", "learnspace-private", "sb_secret_fixture");
        var request = storage.request("/storage/v1/object/learnspace-private/assignments/test").GET().build();
        assertEquals("sb_secret_fixture", request.headers().firstValue("apikey").orElseThrow());
        assertTrue(request.headers().firstValue("Authorization").isEmpty());
    }

    @Test
    void suppliesLegacyJwtAsAServiceBearer() {
        var storage = new PrivateObjectStorage("https://storage.example.test", "learnspace-private", "legacy-fixture");
        var request = storage.request("/storage/v1/object/learnspace-private/assignments/test").GET().build();
        assertEquals("legacy-fixture", request.headers().firstValue("apikey").orElseThrow());
        assertEquals("Bearer legacy-fixture", request.headers().firstValue("Authorization").orElseThrow());
    }
}
