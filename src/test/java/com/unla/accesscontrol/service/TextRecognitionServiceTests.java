package com.unla.accesscontrol.service;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.unla.accesscontrol.service.PlateValidationService.CaptureException;

class TextRecognitionServiceTests {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void sendsImageForDocumentTextDetectionAndReturnsText() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        AtomicReference<String> requestKey = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/images:annotate", exchange -> {
            requestKey.set(exchange.getRequestHeaders().getFirst("X-Goog-Api-Key"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = "{\"responses\":[{\"fullTextAnnotation\":{\"text\":\"AA123BB\\n\"}}]}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        server.start();
        try {
            URI endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/images:annotate");
            TextRecognitionService ocr = new TextRecognitionService(
                    new MockEnvironment().withProperty("google.vision.api-key", "test-key"),
                    mapper, HttpClient.newHttpClient(), endpoint);
            byte[] image = new byte[] { 1, 2, 3 };
            assertEquals("AA123BB\n", ocr.recognize(image));
            assertEquals("test-key", requestKey.get());
            JsonNode request = mapper.readTree(requestBody.get()).path("requests").path(0);
            assertEquals("DOCUMENT_TEXT_DETECTION", request.path("features").path(0).path("type").asText());
            assertArrayEquals(image, Base64.getDecoder().decode(request.path("image").path("content").asText()));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsMissingApiKeyBeforeSendingImage() {
        TextRecognitionService ocr = new TextRecognitionService(
                new MockEnvironment(), mapper, HttpClient.newHttpClient(), URI.create("http://127.0.0.1:1"));
        assertThrows(CaptureException.class, () -> ocr.recognize(new byte[] { 1 }));
    }
}
