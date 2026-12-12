package com.cortana.business;

import com.cortana.modelo.Hallazgo;
import com.cortana.modelo.InformeAuditoria;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonSyntaxException;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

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

    public InformeAuditoria auditarCodigo(String codigoJava) throws IOException, InterruptedException {
        String prompt = """
                Eres Cortana, un sistema experto de auditoría de código Java.
                Analiza el siguiente código y responde ÚNICAMENTE con un objeto JSON válido.
                No incluyas markdown (```json), ni texto explicativo fuera del JSON.
                Usa EXACTAMENTE estos nombres de campos (sin tildes, en minúsculas):
                
                {
                  "puntuacion": 0,
                  "resumen": "texto",
                  "hallazgos": [
                    {
                      "severidad": "CRÍTICO",
                      "linea": 0,
                      "descripcion": "texto",
                      "recomendacion": "texto"
                    }
                  ]
                }
                
                Código a auditar:
                %s
                """.formatted(codigoJava);

        JsonObject requestBody = new JsonObject();
        requestBody.addProperty("model", model);
        requestBody.addProperty("prompt", prompt);
        requestBody.addProperty("format", "json");
        requestBody.addProperty("stream", false);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseURI + "/api/generate"))
                .timeout(Duration.ofMinutes(3))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(gson.toJson(requestBody)))
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            
            if (response.statusCode() != 200) {
                throw new IOException("Error al auditar. Código HTTP: " + response.statusCode());
            }
            
            return validarYParsearInforme(response.body());
            
        } catch (ConnectException e) {
            throw new IOException("No se pudo conectar con Ollama. ¿Está el servidor ejecutándose?", e);
        }
    }

    // Package-private para poder probarlo desde los tests
    InformeAuditoria validarYParsearInforme(String jsonRaw) throws IOException {
        try {
            JsonObject apiResponse = gson.fromJson(jsonRaw, JsonObject.class);
            
            if (apiResponse == null || !apiResponse.has("response") || apiResponse.get("response").isJsonNull()) {
                throw new IOException("La respuesta de Ollama no contiene el campo 'response'. Respuesta cruda: " + jsonRaw);
            }
            
            String jsonInterno = apiResponse.get("response").getAsString();
            
            String cleanJson = jsonInterno.trim()
                    .replaceAll("^```json\\s*", "")
                    .replaceAll("\\s*```$", "")
                    .trim();
            
            return parsearInformeEstricto(cleanJson);
            
        } catch (JsonSyntaxException e) {
            throw new IOException("La IA devolvió un JSON malformado. Causa: " + e.getMessage(), e);
        }
    }

    // Package-private para poder probarlo desde los tests
    InformeAuditoria parsearInformeEstricto(String cleanJson) throws IOException {
        JsonObject root;
        try {
            root = gson.fromJson(cleanJson, JsonObject.class);
        } catch (JsonSyntaxException e) {
            throw new IOException("El JSON interno es malformado. Causa: " + e.getMessage(), e);
        }
        
        if (root == null) {
            throw new IOException("El JSON interno es nulo tras el parseo.");
        }

        if (!root.has("puntuacion")) {
            throw new IOException("Falta el campo obligatorio 'puntuacion'.");
        }
        if (!root.has("resumen")) {
            throw new IOException("Falta el campo obligatorio 'resumen'.");
        }
        if (!root.has("hallazgos")) {
            throw new IOException("Falta el campo obligatorio 'hallazgos'.");
        }

        if (!root.get("puntuacion").isJsonPrimitive() || !root.get("puntuacion").getAsJsonPrimitive().isNumber()) {
            throw new IOException("El campo 'puntuacion' debe ser un número.");
        }
        if (!root.get("resumen").isJsonPrimitive() || !root.get("resumen").getAsJsonPrimitive().isString()) {
            throw new IOException("El campo 'resumen' debe ser un string.");
        }
        if (!root.get("hallazgos").isJsonArray()) {
            throw new IOException("El campo 'hallazgos' debe ser un arreglo. Tipo recibido: " + root.get("hallazgos").getClass().getSimpleName());
        }

        int puntuacion = root.get("puntuacion").getAsInt();
        if (puntuacion < 0 || puntuacion > 100) {
            throw new IOException("La puntuación está fuera del rango permitido (0-100). Valor recibido: " + puntuacion);
        }

        String resumen = root.get("resumen").getAsString();

        List<Hallazgo> hallazgos = new ArrayList<>();
        JsonArray arrayHallazgos = root.getAsJsonArray("hallazgos");
        
        for (int i = 0; i < arrayHallazgos.size(); i++) {
            JsonElement item = arrayHallazgos.get(i);
            if (!item.isJsonObject()) {
                throw new IOException("El hallazgo en índice " + i + " no es un objeto JSON válido.");
            }
            JsonObject h = item.getAsJsonObject();
            
            String severidad = getStr(h, "DESCONOCIDA", "severidad", "severity");
            int linea = getInt(h, 0, "linea", "line");
            String descripcion = getStr(h, "Sin descripción", "descripcion", "description");
            String recomendacion = getStr(h, "Sin recomendación", "recomendacion", "recommendation");
            
            hallazgos.add(new Hallazgo(severidad, linea, descripcion, recomendacion));
        }

        return new InformeAuditoria(puntuacion, resumen, hallazgos);
    }

    private OllamaResponse parseOllamaResponse(String json) throws IOException {
        try {
            JsonObject jsonObject = gson.fromJson(json, JsonObject.class);

            if (jsonObject == null || !jsonObject.has("response") || !jsonObject.has("eval_count") || !jsonObject.has("done")
                    || jsonObject.get("response").isJsonNull() || jsonObject.get("eval_count").isJsonNull() || jsonObject.get("done").isJsonNull()) {
                throw new IOException("La respuesta de Ollama está incompleta.");
            }

            String text = jsonObject.get("response").getAsString();
            int tokens = jsonObject.get("eval_count").getAsInt();
            boolean isDone = jsonObject.get("done").getAsBoolean();

            return new OllamaResponse(text, tokens, isDone);

        } catch (JsonParseException | IllegalStateException e) {
            throw new IOException("No se pudo interpretar el JSON de Ollama.", e);
        }
    }

    private String getStr(JsonObject obj, String defaultValue, String... keys) {
        for (String key : keys) {
            if (obj.has(key) && obj.get(key).isJsonPrimitive() && obj.get(key).getAsJsonPrimitive().isString()) {
                return obj.get(key).getAsString();
            }
        }
        return defaultValue;
    }

    private int getInt(JsonObject obj, int defaultValue, String... keys) {
        for (String key : keys) {
            if (obj.has(key) && obj.get(key).isJsonPrimitive() && obj.get(key).getAsJsonPrimitive().isNumber()) {
                try {
                    return obj.get(key).getAsInt();
                } catch (Exception ignored) {
                }
            }
        }
        return defaultValue;
    }
}