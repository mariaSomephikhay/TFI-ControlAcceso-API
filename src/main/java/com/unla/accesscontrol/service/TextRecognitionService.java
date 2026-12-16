package com.unla.accesscontrol.service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.unla.accesscontrol.service.PlateValidationService.CaptureException;

@Service
public class TextRecognitionService {
    private static final Logger logger = LoggerFactory.getLogger(TextRecognitionService.class);
    private static final URI VISION_URL = URI.create("https://vision.googleapis.com/v1/images:annotate");

    private final Environment environment;
    private final ObjectMapper mapper;
    private final HttpClient client;
    private final URI endpoint;

    @Autowired
    public TextRecognitionService(Environment environment, ObjectMapper mapper) {
        this(environment, mapper, HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5)).build(), VISION_URL);
    }

    TextRecognitionService(Environment environment, ObjectMapper mapper, HttpClient client, URI endpoint) {
        this.environment = environment;
        this.mapper = mapper;
        this.client = client;
        this.endpoint = endpoint;
    }

    public String recognize(byte[] image) {
        String apiKey = environment.getProperty("google.vision.api-key");
        if (apiKey == null || apiKey.isBlank()) {
            logger.warn("Falta GOOGLE_VISION_API_KEY para el OCR de Google Vision");
            throw new CaptureException();
        }
        try {
            String body = mapper.writeValueAsString(Map.of("requests", List.of(Map.of(
                    "image", Map.of("content", Base64.getEncoder().encodeToString(image)),
                    "features", List.of(Map.of("type", "DOCUMENT_TEXT_DETECTION"))))));
            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(Duration.ofSeconds(20))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("X-Goog-Api-Key", apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                logger.warn("Google Vision respondió HTTP {}", response.statusCode());
                throw new CaptureException();
            }
            JsonNode result = mapper.readTree(response.body()).path("responses").path(0);
            if (result.isMissingNode() || result.has("error")) {
                logger.warn("Google Vision no pudo procesar la imagen");
                throw new CaptureException();
            }
            return result.path("fullTextAnnotation").path("text").asText("");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CaptureException(e);
        } catch (IOException e) {
            throw new CaptureException(e);
        }
    }
}
