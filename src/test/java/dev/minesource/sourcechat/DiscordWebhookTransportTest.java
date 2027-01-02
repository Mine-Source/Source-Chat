package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiscordWebhookTransportTest {

    private record Captured(String requestLine, String headers, String body) { }

    @Test
    void postsWebhookJsonToLoopbackMockWithoutExternalDiscordCredentials() throws Exception {
        String payload = "{\"username\":\"Source Chat\",\"content\":\"\\\\*Guest\\\\* › hello\",\"allowed_mentions\":{\"parse\":[]}}";

        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            CompletableFuture<Captured> captured = acceptOne(server, 204, "");
            HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

            DiscordWebhookTransport.Result result = DiscordWebhookTransport.post(client,
                    URI.create("http://127.0.0.1:" + server.getLocalPort() + "/mock-webhook"), payload);
            Captured request = captured.get(5, TimeUnit.SECONDS);

            assertEquals(204, result.statusCode());
            assertEquals(null, result.retryAfter());
            assertTrue(request.requestLine().startsWith("POST /mock-webhook HTTP/1.1"));
            assertTrue(request.headers().toLowerCase(Locale.ROOT).contains("content-type: application/json"));
            assertTrue(request.body().contains("\"allowed_mentions\":{\"parse\":[]}"));
            assertTrue(request.body().contains("Source Chat"));
            assertTrue(request.body().contains("hello"));
        }
    }

    @Test
    void exposesDiscordRateLimitResponseHeaderToRetryPolicy() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            CompletableFuture<Captured> captured = acceptOne(server, 429, "Retry-After: 3\r\n");
            HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

            DiscordWebhookTransport.Result result = DiscordWebhookTransport.post(client,
                    URI.create("http://127.0.0.1:" + server.getLocalPort() + "/mock-webhook"),
                    "{\"content\":\"rate limit probe\"}");
            captured.get(5, TimeUnit.SECONDS);

            assertEquals(429, result.statusCode());
            assertEquals("3", result.retryAfter());
            assertTrue(Discord.retryDelayNanos(result.retryAfter()) >= TimeUnit.SECONDS.toNanos(3));
        }
    }

    private static CompletableFuture<Captured> acceptOne(ServerSocket server, int status, String extraHeaders) {
        return CompletableFuture.supplyAsync(() -> {
            try (Socket socket = server.accept()) {
                socket.setSoTimeout(5000);
                InputStream input = socket.getInputStream();
                ByteArrayOutputStream headerBytes = new ByteArrayOutputStream();
                int matched = 0;
                byte[] terminator = {13, 10, 13, 10};
                while (matched < terminator.length) {
                    int value = input.read();
                    if (value < 0) throw new IOException("client closed before HTTP headers completed");
                    headerBytes.write(value);
                    matched = value == terminator[matched] ? matched + 1 : (value == terminator[0] ? 1 : 0);
                }

                String headers = headerBytes.toString(StandardCharsets.ISO_8859_1);
                int contentLength = 0;
                for (String line : headers.split("\\r\\n")) {
                    if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
                        contentLength = Integer.parseInt(line.substring(line.indexOf(':') + 1).trim());
                    }
                }
                byte[] body = input.readNBytes(contentLength);
                if (body.length != contentLength) throw new IOException("incomplete HTTP request body");

                String response = "HTTP/1.1 " + status + (status == 204 ? " No Content" : " Too Many Requests")
                        + "\r\n" + extraHeaders + "Content-Length: 0\r\nConnection: close\r\n\r\n";
                OutputStream output = socket.getOutputStream();
                output.write(response.getBytes(StandardCharsets.US_ASCII));
                output.flush();

                String requestLine = headers.substring(0, headers.indexOf("\r\n"));
                return new Captured(requestLine, headers, new String(body, StandardCharsets.UTF_8));
            } catch (IOException ex) {
                throw new java.util.concurrent.CompletionException(ex);
            }
        });
    }
}
