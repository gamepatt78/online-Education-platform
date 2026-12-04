package com.learnspace.backend.service;

import com.learnspace.backend.exception.ApiException;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class PrivateObjectStorage {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String origin;
    private final String bucket;
    private final String key;

    public PrivateObjectStorage(@Value("${learnspace.storage.url:}") String origin,
                                @Value("${learnspace.storage.bucket:learnspace-private}") String bucket,
                                @Value("${learnspace.storage.key:}") String key) {
        this.origin = origin;
        this.bucket = bucket;
        this.key = key;
        if (!origin.isBlank()) {
            URI uri = URI.create(origin);
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                    || !uri.getRawPath().isEmpty() || uri.getQuery() != null || uri.getFragment() != null
                    || !bucket.matches("[a-z0-9][a-z0-9-]{1,62}") || key.isBlank()) {
                throw new IllegalArgumentException("Invalid private storage configuration.");
            }
        }
    }

    public void put(UUID id, String media, byte[] bytes) {
        send(request(false, id).header("Content-Type", media).header("x-upsert", "false")
                .POST(HttpRequest.BodyPublishers.ofByteArray(bytes)).build(), HttpResponse.BodyHandlers.discarding());
    }

    public byte[] get(UUID id, int size) {
        var response = send(request(true, id).GET().build(), HttpResponse.BodyHandlers.ofInputStream());
        try (var input = response.body()) {
            byte[] bytes = input.readNBytes(size + 1);
            if (bytes.length != size) throw unavailable();
            return bytes;
        } catch (IOException exception) {
            throw unavailable();
        }
    }

    public void delete(UUID id) {
        send(request("/storage/v1/object/" + bucket)
                .header("Content-Type", "application/json")
                .method("DELETE", HttpRequest.BodyPublishers.ofString("{\"prefixes\":[\"assignments/" + id + "\"]}"))
                .build(), HttpResponse.BodyHandlers.discarding());
    }

    private HttpRequest.Builder request(boolean read, UUID id) {
        return request("/storage/v1/object/" + (read ? "authenticated/" : "") + bucket + "/assignments/" + id);
    }

    HttpRequest.Builder request(String endpoint) {
        if (origin.isBlank()) throw unavailable();
        var request = HttpRequest.newBuilder(URI.create(origin + endpoint))
                .header("apikey", key).timeout(Duration.ofSeconds(15));
        if (!key.startsWith("sb_secret_")) {
            request.header("Authorization", "Bearer " + key);
        }
        return request;
    }

    private <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
        try {
            HttpResponse<T> response = http.send(request, handler);
            if (response.statusCode() / 100 != 2) {
                if (response.body() instanceof java.io.InputStream stream) stream.close();
                throw unavailable();
            }
            return response;
        } catch (IOException exception) {
            throw unavailable();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw unavailable();
        }
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Private attachment storage is unavailable.");
    }
}
