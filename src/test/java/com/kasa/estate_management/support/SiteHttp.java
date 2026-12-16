package com.kasa.estate_management.support;

import com.kasa.estate_management.support.TestApi.Response;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** A request that can carry the website visitor's token (X-Site-Token) and, separately, a staff Bearer token. */
public final class SiteHttp {

    private static final HttpClient CLIENT = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(10))
        .build();

    private SiteHttp() {}

    public static Response send(int port, String method, String path, String siteToken, String bearer, String json) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json");
            if (siteToken != null) {
                builder.header("X-Site-Token", siteToken);
            }
            if (bearer != null) {
                builder.header("Authorization", "Bearer " + bearer);
            }
            builder.method(method, json == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json));
            HttpResponse<String> response = CLIENT.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            return new Response(response.statusCode(), response.body());
        } catch (Exception e) {
            throw new IllegalStateException("Request failed: " + method + " " + path, e);
        }
    }
}
