package com.cortana.business;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

public class OllamaClient {
    
    private final HttpClient httpClient;
    private final String baseURI;
    private final String model;
    private final Gson gson;

    public OllamaClient(String baseURI, String model) {
        this.baseURI = baseURI;
        this.model = model;
        this.gson = new Gson();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public OllamaResponse generate(String prompt) throws IOException, InterruptedException {
        String jsonBody = String.format("""
        {
            "model": "%s",
            "prompt": "%s",
            "stream": false
        }
        """, model, escapeJson(prompt));
    
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseURI + "/api/generate"))
                .timeout(Duration.ofMinutes(3))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            
            if (response.statusCode() != 200) {
                throw new IOException("Error al generar respuesta. Código HTTP: " + response.statusCode());
            }
            
            return parseOllamaResponse(response.body());
            
        } catch (ConnectException e) {
            throw new IOException("No se pudo conectar con Ollama en " + baseURI + 
                                  ". ¿Está el servidor ejecutándose?", e);
        }
    }

    private OllamaResponse parseOllamaResponse(String json) {
        try {
            JsonObject jsonObject = gson.fromJson(json, JsonObject.class);
            
            String text = jsonObject.has("response") ? jsonObject.get("response").getAsString() : "";
            int tokens = jsonObject.has("eval_count") ? jsonObject.get("eval_count").getAsInt() : 0;
            boolean isDone = jsonObject.has("done") && jsonObject.get("done").getAsBoolean();
            
            return new OllamaResponse(text, tokens, isDone);
            
        } catch (Exception e) {
            throw new RuntimeException("Error al parsear la respuesta de Ollama: " + e.getMessage(), e);
        }
    }

    private String escapeJson(String text) {
        return text.replace("\\", "\\\\")
                   .replace("\"", "\\\"")
                   .replace("\n", "\\n")
                   .replace("\r", "\\r")
                   .replace("\t", "\\t");
    }
}