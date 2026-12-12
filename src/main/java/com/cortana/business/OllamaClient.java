package com.cortana.business;

import com.cortana.modelo.Hallazgo;
import com.cortana.modelo.InformeAuditoria;
import com.google.gson.Gson;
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

    public OllamaResponse generate(String prompt) throws IOException, InterruptedException {
        JsonObject requestBody = new JsonObject();
        requestBody.addProperty("model", model);
        requestBody.addProperty("prompt", prompt);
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
                throw new IOException("Error HTTP: " + response.statusCode() + "\nRespuesta: " + response.body());
            }

            return parseOllamaResponse(response.body());

        } catch (ConnectException e) {
            throw new IOException("No se pudo conectar con Ollama en " + baseURI + ". ¿Está ejecutándose?", e);
        }
    }

    public InformeAuditoria auditarCodigo(String codigoJava) throws IOException, InterruptedException {
        String prompt = """
                Eres Cortana, un sistema experto de auditoría de código Java.
                Analiza el siguiente código y responde ÚNICAMENTE con un objeto JSON válido.
                No incluyas markdown (```json), ni texto explicativo fuera del JSON.
                
                Estructura JSON requerida:
                {
                  "puntuacion": 0,
                  "resumen": "Breve resumen del estado del código",
                  "hallazgos": [
                    {
                      "severidad": "CRÍTICO",
                      "linea": 0,
                      "descripcion": "Descripción clara del problema",
                      "recomendacion": "Cómo solucionarlo"
                    }
                  ]
                }
                
                Código a auditar:
                %s
                """.formatted(codigoJava);

        // ¡MEJORA: Usamos JsonObject para que Gson escape todo automáticamente!
        JsonObject requestBody = new JsonObject();
        requestBody.addProperty("model", model);
        requestBody.addProperty("prompt", prompt); // Gson escapa \n, ", etc. de forma nativa y segura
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

    private OllamaResponse parseOllamaResponse(String json) throws IOException {
        try {
            JsonObject jsonObject = gson.fromJson(json, JsonObject.class);

            if (jsonObject == null || !jsonObject.has("response") || !jsonObject.has("eval_count") || !jsonObject.has("done")
                    || jsonObject.get("response").isJsonNull() || jsonObject.get("eval_count").isJsonNull() 
                || jsonObject.get("done").isJsonNull()) {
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

    private InformeAuditoria validarYParsearInforme(String jsonRaw) {
        try {
            // Paso 1: Parsear el JSON de la API de Ollama para extraer el campo "response"
            JsonObject apiResponse = gson.fromJson(jsonRaw, JsonObject.class);
            
            if (apiResponse == null || !apiResponse.has("response") || apiResponse.get("response").isJsonNull()) {
                throw new JsonSyntaxException("La respuesta de Ollama no contiene el campo 'response'");
            }
            
            String jsonInterno = apiResponse.get("response").getAsString();
            
            // Paso 2: Limpiar markdown si la IA lo añadió
            String cleanJson = jsonInterno.trim()
                    .replaceAll("^```json\\s*", "")
                    .replaceAll("\\s*```$", "")
                    .trim();
            
            // Paso 3: Parsear el JSON interno como InformeAuditoria
            JsonObject root = gson.fromJson(cleanJson, JsonObject.class);
            
            if (root == null || !root.has("puntuacion") || !root.has("hallazgos")) {
                throw new JsonSyntaxException("JSON incompleto: faltan campos obligatorios");
            }

            int puntuacion = root.get("puntuacion").isJsonNull() ? 0 : root.get("puntuacion").getAsInt();

            String resumen = "Sin resumen disponible";
            if (root.has("resumen") && !root.get("resumen").isJsonNull()) {
                resumen = root.get("resumen").getAsString();
            } else if (root.has("summary") && !root.get("summary").isJsonNull()) {
                resumen = root.get("summary").getAsString();
            }

            List<Hallazgo> hallazgos = new ArrayList<>();
            if (root.has("hallazgos") && root.get("hallazgos").isJsonArray()) {
                for (var item : root.getAsJsonArray("hallazgos")) {
                    JsonObject h = item.getAsJsonObject();
                    
                    String severidad = getStr(h, "N/A", "severidad", "severity");
                    int linea = getInt(h, 0, "linea", "line", "línea");
                    String descripcion = getStr(h, "Sin descripción", "descripcion", "descripción", "description");
                    String recomendacion = getStr(h, "Sin recomendación", "recomendacion", "recomendación", "recommendation");
                    
                    hallazgos.add(new Hallazgo(severidad, linea, descripcion, recomendacion));
                }
            }

            return new InformeAuditoria(puntuacion, resumen, hallazgos);
            
        } catch (JsonSyntaxException e) {
            System.err.println("[VALIDACIÓN IA FALLIDA] La respuesta no es un JSON válido.");
            System.err.println("Respuesta cruda recibida: " + jsonRaw);
            
            return new InformeAuditoria(
                0, 
                "Error de validación: La IA no generó un formato JSON correcto.", 
                List.of(new Hallazgo("CRÍTICO", 0, "Error de formato en la respuesta de la IA", "Reintentar la auditoría"))
            );
        }
    }

    // Helpers para extraer strings con múltiples nombres posibles
    private String getStr(JsonObject obj, String fallbackKey, String... keys) {
        for (String key : keys) {
            if (obj.has(key) && !obj.get(key).isJsonNull()) {
                return obj.get(key).getAsString();
            }
        }
        return obj.has(fallbackKey) && !obj.get(fallbackKey).isJsonNull() 
            ? obj.get(fallbackKey).getAsString() 
            : fallbackKey;
    }

    private int getInt(JsonObject obj, int defaultValue, String... keys) {
        for (String key : keys) {
            if (obj.has(key) && !obj.get(key).isJsonNull()) {
                try { 
                    return obj.get(key).getAsInt(); 
                } catch (Exception ignored) {}
            }
        }
        return defaultValue;
    }
}