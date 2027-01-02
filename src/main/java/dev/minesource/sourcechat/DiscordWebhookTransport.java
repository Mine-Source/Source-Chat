package dev.minesource.sourcechat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Small HTTP boundary for Discord webhooks. Keeping the transport injectable makes the
 * production request path testable against a loopback mock without Discord credentials.
 */
final class DiscordWebhookTransport {
    record Result(int statusCode, String retryAfter) { }

    private DiscordWebhookTransport() { }

    static Result post(HttpClient client, URI endpoint, String json)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)).build();
        HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
        return new Result(response.statusCode(), response.headers().firstValue("Retry-After").orElse(null));
    }
}
