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
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class OllamaClient {

    private static final Set<String> SEVERIDADES_PERMITIDAS = Set.of(
            "CRÍTICO", "CRITICO", "ALTO", "MEDIO", "BAJO"
    );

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
                .timeout(Duration.ofMinutes(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(gson.toJson(requestBody)))
                .build();

        try {
            HttpResponse<String> response = httpClient.send(
                    request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                throw new OllamaConnectionException(
                        "Ollama respondió con código HTTP " + response.statusCode());
            }

            return parseOllamaResponse(response.body());

        } catch (HttpTimeoutException e) {
            throw new OllamaConnectionException(
                    "Ollama no respondió dentro del tiempo límite (5 min). " +
                    "El archivo puede ser demasiado grande para el modelo actual.", e);
        } catch (ConnectException e) {
            throw new OllamaConnectionException(
                    "No se pudo conectar con Ollama en " + baseURI + ". ¿Está ejecutándose?", e);
        }
    }

    public InformeAuditoria auditarCodigo(String codigoJava) throws IOException, InterruptedException {
        String prompt = """
                Eres Cortana, un sistema experto de auditoría de código Java.
                Analiza el siguiente código y responde ÚNICAMENTE con un objeto JSON válido.
                No incluyas markdown (```json), ni texto explicativo fuera del JSON.
                
                REGLAS ESTRICTAS DE FORMATO:
                - Usa EXACTAMENTE estos nombres de campos (sin tildes, en minúsculas).
                - El campo "severidad" DEBE ser exactamente una de estas cuatro palabras en mayúsculas:
                  CRÍTICO, ALTO, MEDIO, BAJO.
                - NO uses sinónimos ni otras palabras como: MENOR, MODERADO, SEVERO, CRÍTICA, INFO, URGENTE.
                - Si no estás seguro de la severidad, usa MEDIO.
                - "puntuacion" debe ser un entero entre 0 y 100.
                - "linea" debe ser un entero >= 0.
                - "resumen", "descripcion" y "recomendacion" no pueden estar vacíos.
                
                ESTRUCTURA OBLIGATORIA:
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
                .timeout(Duration.ofMinutes(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(gson.toJson(requestBody)))
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            
            if (response.statusCode() != 200) {
                throw new OllamaConnectionException(
                        "Ollama respondió con código HTTP " + response.statusCode());
            }
            
            return validarYParsearInforme(response.body());
            
        } catch (HttpTimeoutException e) {
            throw new OllamaConnectionException(
                    "Ollama no respondió dentro del tiempo límite (5 min).", e);
        } catch (ConnectException e) {
            throw new OllamaConnectionException(
                    "No se pudo conectar con Ollama. ¿Está el servidor ejecutándose?", e);
        }
    }

    public InformeAuditoria validarYParsearInforme(String jsonRaw) throws IOException {
        JsonObject apiResponse;
        try {
            apiResponse = gson.fromJson(jsonRaw, JsonObject.class);
        } catch (JsonSyntaxException e) {
            throw new OllamaValidationException(
                    "La respuesta de Ollama no es un JSON válido: " + e.getMessage(), e);
        }
        
        if (apiResponse == null || !apiResponse.has("response") || apiResponse.get("response").isJsonNull()) {
            throw new OllamaValidationException(
                    "La respuesta de Ollama no contiene el campo 'response'.");
        }
        
        String jsonInterno = apiResponse.get("response").getAsString();
        
        String cleanJson = jsonInterno.trim()
                .replaceAll("^```json\\s*", "")
                .replaceAll("\\s*```$", "")
                .trim();
        
        return parsearInformeEstricto(cleanJson);
    }

    public InformeAuditoria parsearInformeEstricto(String cleanJson) throws IOException {
        JsonObject root;
        try {
            root = gson.fromJson(cleanJson, JsonObject.class);
        } catch (JsonSyntaxException e) {
            throw new OllamaValidationException(
                    "El JSON interno de la IA está malformado: " + e.getMessage(), e);
        }
        
        if (root == null) {
            throw new OllamaValidationException("El JSON interno es nulo tras el parseo.");
        }

        if (!root.has("puntuacion")) {
            throw new OllamaValidationException("Falta el campo obligatorio 'puntuacion'.");
        }
        if (!root.has("resumen")) {
            throw new OllamaValidationException("Falta el campo obligatorio 'resumen'.");
        }
        if (!root.has("hallazgos")) {
            throw new OllamaValidationException("Falta el campo obligatorio 'hallazgos'.");
        }

        if (!root.get("puntuacion").isJsonPrimitive() || !root.get("puntuacion").getAsJsonPrimitive().isNumber()) {
            throw new OllamaValidationException("El campo 'puntuacion' debe ser un número.");
        }
        if (!root.get("resumen").isJsonPrimitive() || !root.get("resumen").getAsJsonPrimitive().isString()) {
            throw new OllamaValidationException("El campo 'resumen' debe ser un string.");
        }
        if (!root.get("hallazgos").isJsonArray()) {
            throw new OllamaValidationException("El campo 'hallazgos' debe ser un arreglo.");
        }

        int puntuacion = root.get("puntuacion").getAsInt();
        if (puntuacion < 0 || puntuacion > 100) {
            throw new OllamaValidationException(
                    "La puntuación está fuera del rango permitido (0-100). Valor recibido: " + puntuacion);
        }

        String resumen = root.get("resumen").getAsString();
        if (resumen.trim().isEmpty()) {
            throw new OllamaValidationException("El campo 'resumen' no puede estar vacío.");
        }

        List<Hallazgo> hallazgos = new ArrayList<>();
        JsonArray arrayHallazgos = root.getAsJsonArray("hallazgos");
        
        for (int i = 0; i < arrayHallazgos.size(); i++) {
            JsonElement item = arrayHallazgos.get(i);
            if (!item.isJsonObject()) {
                throw new OllamaValidationException(
                        "El hallazgo en índice " + i + " no es un objeto JSON válido.");
            }
            JsonObject h = item.getAsJsonObject();
            
            String severidad = getStr(h, null, "severidad", "severity");
            if (severidad == null || !SEVERIDADES_PERMITIDAS.contains(severidad.toUpperCase())) {
                throw new OllamaValidationException(
                        "El hallazgo en índice " + i + " tiene una severidad inválida: '" + severidad 
                        + "'. Debe ser CRÍTICO, ALTO, MEDIO o BAJO.");
            }
            
            int linea = getIntEstricto(h, i, "linea", "line");
            
            String descripcion = getStr(h, null, "descripcion", "description");
            if (descripcion == null || descripcion.trim().isEmpty()) {
                throw new OllamaValidationException(
                        "El hallazgo en índice " + i + " tiene una descripción vacía.");
            }
            
            String recomendacion = getStr(h, null, "recomendacion", "recommendation");
            if (recomendacion == null || recomendacion.trim().isEmpty()) {
                throw new OllamaValidationException(
                        "El hallazgo en índice " + i + " tiene una recomendación vacía.");
            }
            
            // NORMALIZACIÓN: CRITICO → CRÍTICO (contrato uniforme)
            hallazgos.add(new Hallazgo(
                    normalizarSeveridad(severidad), linea, descripcion, recomendacion));
        }

        return new InformeAuditoria(puntuacion, resumen, hallazgos);
    }

    /**
     * Normaliza la severidad a su forma canónica con tilde.
     * Esto garantiza que en toda la aplicación solo exista "CRÍTICO" (no "CRITICO").
     */
    private static String normalizarSeveridad(String severidad) {
        if (severidad == null) return null;
        String upper = severidad.toUpperCase();
        if (upper.equals("CRITICO")) {
            return "CRÍTICO";
        }
        return upper;
    }

    private OllamaResponse parseOllamaResponse(String json) throws IOException {
        try {
            JsonObject jsonObject = gson.fromJson(json, JsonObject.class);

            if (jsonObject == null || !jsonObject.has("response") || !jsonObject.has("eval_count") || !jsonObject.has("done")
                    || jsonObject.get("response").isJsonNull() || jsonObject.get("eval_count").isJsonNull() || jsonObject.get("done").isJsonNull()) {
                throw new OllamaValidationException("La respuesta de Ollama está incompleta.");
            }

            String text = jsonObject.get("response").getAsString();
            int tokens = jsonObject.get("eval_count").getAsInt();
            boolean isDone = jsonObject.get("done").getAsBoolean();

            return new OllamaResponse(text, tokens, isDone);

        } catch (JsonParseException | IllegalStateException e) {
            throw new OllamaValidationException("No se pudo interpretar el JSON de Ollama.", e);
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

    private int getIntEstricto(JsonObject obj, int indiceHallazgo, String... keys) throws IOException {
        for (String key : keys) {
            if (obj.has(key)) {
                JsonElement element = obj.get(key);
                if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
                    throw new OllamaValidationException(
                            "El hallazgo en índice " + indiceHallazgo + " tiene el campo '" + key 
                            + "' con un valor no numérico.");
                }
                int valor = element.getAsInt();
                if (valor < 0) {
                    throw new OllamaValidationException(
                            "El hallazgo en índice " + indiceHallazgo + " tiene el campo '" + key 
                            + "' con valor negativo: " + valor);
                }
                return valor;
            }
        }
        return 0;
    }
}