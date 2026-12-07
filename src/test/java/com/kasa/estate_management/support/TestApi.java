package com.kasa.estate_management.support;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A tiny HTTP client for tests: real requests against the running application. */
public final class TestApi {

    public record Response(int status, String body) {

        /** The first string value of a JSON field, or null. Enough for the flat responses we check. */
        public String field(String name) {
            Matcher matcher = Pattern
                .compile("\"" + Pattern.quote(name) + "\"\\s*:\\s*\"([^\"]*)\"")
                .matcher(body == null ? "" : body);
            return matcher.find() ? matcher.group(1) : null;
        }
    }

    public record BinaryResponse(int status, byte[] body, String contentType, String cacheControl) {}

    private final HttpClient client = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(10))
        .build();

    private final String baseUrl;

    public TestApi(int port) {
        this.baseUrl = "http://localhost:" + port;
    }

    public Response send(String method, String path, String token, String json) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json");
            if (token != null) {
                builder.header("Authorization", "Bearer " + token);
            }
            builder.method(method, json == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json));

            HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            return new Response(response.statusCode(), response.body());
        } catch (Exception e) {
            throw new IllegalStateException("Request failed: " + method + " " + path, e);
        }
    }

    /** Downloads a file (a picture) without turning it into text. */
    public BinaryResponse getBytes(String path, String token) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(30))
                .GET();
            if (token != null) {
                builder.header("Authorization", "Bearer " + token);
            }
            HttpResponse<byte[]> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
            return new BinaryResponse(response.statusCode(), response.body(),
                response.headers().firstValue("Content-Type").orElse(null),
                response.headers().firstValue("Cache-Control").orElse(null));
        } catch (Exception e) {
            throw new IllegalStateException("Request failed: GET " + path, e);
        }
    }

    /** Uploads one file as a form field named "file", the way a browser does. */
    public Response upload(String path, String token, String filename, String contentType, byte[] data) {
        try {
            String boundary = "----kasa" + UUID.randomUUID();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.writeBytes(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.writeBytes(("Content-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"\r\n")
                .getBytes(StandardCharsets.UTF_8));
            out.writeBytes(("Content-Type: " + contentType + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            out.writeBytes(data);
            out.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray()));
            if (token != null) {
                builder.header("Authorization", "Bearer " + token);
            }
            HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            return new Response(response.statusCode(), response.body());
        } catch (Exception e) {
            throw new IllegalStateException("Upload failed: " + path, e);
        }
    }

    public record Paged(int status, String body, int total) {}

    /** A list request that also reads the total the server reports in the X-Total-Count header (-1 if missing). */
    public Paged getPaged(String path, String token) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(30))
                .GET();
            if (token != null) {
                builder.header("Authorization", "Bearer " + token);
            }
            HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            int total = response.headers().firstValue("X-Total-Count").map(Integer::parseInt).orElse(-1);
            return new Paged(response.statusCode(), response.body(), total);
        } catch (Exception e) {
            throw new IllegalStateException("Request failed: GET " + path, e);
        }
    }

    /** Logs in and returns the token, or fails the test with the status that came back. */
    public String login(String email, String password) {
        Response response = send("POST", "/api/v1/auth/login", null,
            "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
        if (response.status() != 200 || response.field("token") == null) {
            throw new AssertionError("Login failed for " + email + " (HTTP " + response.status() + ")");
        }
        return response.field("token");
    }
}
