
package com.cortana.business;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;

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

    public OllamaResponse generate(String prompt)
            throws IOException, InterruptedException {

        JsonObject requestBody = new JsonObject();
        requestBody.addProperty("model", model);
        requestBody.addProperty("prompt", prompt);
        requestBody.addProperty("stream", false);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseURI + "/api/generate"))
                .timeout(Duration.ofMinutes(3))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        gson.toJson(requestBody)))
                .build();

        try {
            HttpResponse<String> response = httpClient.send(
                    request,
                    HttpResponse.BodyHandlers.ofString()
            );

            if (response.statusCode() != 200) {
                throw new IOException(
                        "Error HTTP: " + response.statusCode()
                        + "\nRespuesta: " + response.body()
                );
            }

            return parseOllamaResponse(response.body());

        } catch (ConnectException e) {
            throw new IOException(
                    "No se pudo conectar con Ollama en "
                    + baseURI + ". ¿Está ejecutándose?",
                    e
            );
        }
    }

    private OllamaResponse parseOllamaResponse(String json)
            throws IOException {

        try {
            JsonObject jsonObject = gson.fromJson(
                    json, JsonObject.class
            );

            if (jsonObject == null
                    || !jsonObject.has("response")
                    || !jsonObject.has("eval_count")
                    || !jsonObject.has("done")
                    || jsonObject.get("response").isJsonNull()
                    || jsonObject.get("eval_count").isJsonNull()
                    || jsonObject.get("done").isJsonNull()) {

                throw new IOException(
                        "La respuesta de Ollama está incompleta."
                );
            }

            String text = jsonObject.get("response").getAsString();
            int tokens = jsonObject.get("eval_count").getAsInt();
            boolean isDone = jsonObject.get("done").getAsBoolean();

            return new OllamaResponse(text, tokens, isDone);

        } catch (JsonParseException | IllegalStateException e) {
            throw new IOException(
                    "No se pudo interpretar el JSON de Ollama.", e
            );
        }
    }
}
