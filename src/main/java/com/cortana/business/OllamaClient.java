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

    InformeAuditoria parsearInformeEstricto(String cleanJson) throws IOException {
        JsonObject root;
        
        try {
            root = gson.fromJson(cleanJson, JsonObject.class);
        } catch (JsonSyntaxException e) {
            throw new IOException("El JSON está malformado y no se puede parsear. Causa: " + e.getMessage(), e);
        }
        
        if (root == null) {
            throw new IOException("El JSON interno es nulo tras el parseo.");
        }

        // Validación de campos obligatorios
        if (!root.has("puntuacion")) {
            throw new IOException("Falta el campo obligatorio 'puntuacion'.");
        }
        if (!root.has("resumen")) {
            throw new IOException("Falta el campo obligatorio 'resumen'.");
        }
        if (!root.has("hallazgos")) {
            throw new IOException("Falta el campo obligatorio 'hallazgos'.");
        }

        // Validación de tipos
        if (!root.get("puntuacion").isJsonPrimitive() || !root.get("puntuacion").getAsJsonPrimitive().isNumber()) {
            throw new IOException("El campo 'puntuacion' debe ser un número.");
        }
        if (!root.get("resumen").isJsonPrimitive() || !root.get("resumen").getAsJsonPrimitive().isString()) {
            throw new IOException("El campo 'resumen' debe ser un string.");
        }
        if (!root.get("hallazgos").isJsonArray()) {
            throw new IOException("El campo 'hallazgos' debe ser un arreglo.");
        }

        // Validación de rango de puntuación
        int puntuacion = root.get("puntuacion").getAsInt();
        if (puntuacion < 0 || puntuacion > 100) {
            throw new IOException("La puntuación está fuera del rango permitido (0-100). Valor recibido: " + puntuacion);
        }

        // Validación de resumen no vacío
        String resumen = root.get("resumen").getAsString();
        if (resumen.trim().isEmpty()) {
            throw new IOException("El campo 'resumen' no puede estar vacío.");
        }

        // Parsear hallazgos con validación estricta
        List<Hallazgo> hallazgos = new ArrayList<>();
        JsonArray arrayHallazgos = root.getAsJsonArray("hallazgos");
        
        for (int i = 0; i < arrayHallazgos.size(); i++) {
            JsonElement item = arrayHallazgos.get(i);
            if (!item.isJsonObject()) {
                throw new IOException("El hallazgo en índice " + i + " no es un objeto JSON válido.");
            }
            JsonObject h = item.getAsJsonObject();
            
            // Validar severidad (debe ser uno de los valores permitidos)
            String severidad = getStr(h, null, "severidad", "severity");
            if (severidad == null || !SEVERIDADES_PERMITIDAS.contains(severidad.toUpperCase())) {
                throw new IOException("El hallazgo en índice " + i + " tiene una severidad inválida: '" + severidad + "'. Debe ser CRÍTICO, ALTO, MEDIO o BAJO.");
            }
            
            // Validar línea (entero no negativo)
            int linea = getIntEstricto(h, i, "linea", "line");
            
            // Validar descripción (no vacía)
            String descripcion = getStr(h, null, "descripcion", "description");
            if (descripcion == null || descripcion.trim().isEmpty()) {
                throw new IOException("El hallazgo en índice " + i + " tiene una descripción vacía.");
            }
            
            // Validar recomendación (no vacía)
            String recomendacion = getStr(h, null, "recomendacion", "recommendation");
            if (recomendacion == null || recomendacion.trim().isEmpty()) {
                throw new IOException("El hallazgo en índice " + i + " tiene una recomendación vacía.");
            }
            
            hallazgos.add(new Hallazgo(severidad.toUpperCase(), linea, descripcion, recomendacion));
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

    /**
     * Extrae un string del JSON. Devuelve null si no se encuentra o no es válido.
     */
    private String getStr(JsonObject obj, String defaultValue, String... keys) {
        for (String key : keys) {
            if (obj.has(key) && obj.get(key).isJsonPrimitive() && obj.get(key).getAsJsonPrimitive().isString()) {
                return obj.get(key).getAsString();
            }
        }
        return defaultValue;
    }

    /**
     * Extrae un entero del JSON.
     * Si el campo NO existe: devuelve 0 (la IA puede no conocer la línea exacta).
     * Si el campo EXISTE pero no es número válido o es negativo: lanza IOException.
     */
    private int getIntEstricto(JsonObject obj, int indiceHallazgo, String... keys) throws IOException {
        for (String key : keys) {
            if (obj.has(key)) {
                JsonElement element = obj.get(key);
                if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
                    throw new IOException("El hallazgo en índice " + indiceHallazgo + " tiene el campo '" + key + "' con un valor no numérico.");
                }
                int valor = element.getAsInt();
                if (valor < 0) {
                    throw new IOException("El hallazgo en índice " + indiceHallazgo + " tiene el campo '" + key + "' con valor negativo: " + valor);
                }
                return valor;
            }
        }
        // Si ningún campo existe, devolvemos 0 como valor por defecto aceptable
        return 0;
    }
}