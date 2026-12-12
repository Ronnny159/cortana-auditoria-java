package com.cortana;

import com.cortana.business.OllamaClient;
import com.cortana.business.OllamaResponse;

public class App {

    public static void main(String[] args) {
        String url = "http://localhost:11434";
        String model = "qwen2.5-coder:7b-instruct-q4_K_M";
        String modelDisplay = "Qwen2.5-Coder 7B";

        OllamaClient client = new OllamaClient(url, model);

        String prompt = """
        Eres Cortana, auditor de código Java.
        Analiza este fragmento:
        
        public class Test {
            private String mensaje = "Hola, \"mundo\"";
            private int valor = 42;
            
            public void metodo() {
                System.out.println("Línea 1\\nLínea 2\\tTabulación");
                if (valor > 0) {
                    System.out.println("OK");
                }
            }
        }
        
        Responde únicamente: CÓDIGO RECIBIDO
        """;

        try {
            System.out.println("================================");
            System.out.println("       CORTANA - ALFA 01");
            System.out.println("================================\n");

            System.out.println("[CONEXIÓN]");
            System.out.println("Servidor: localhost:11434");
            System.out.println("Modelo: " + modelDisplay);
            System.out.println("Estado: CONECTADO\n");

            System.out.println("[RESPUESTA DE IA]");
            OllamaResponse response = client.generate(prompt);
            System.out.println(response.text());
            System.out.println();

            System.out.println("[ESTADÍSTICAS]");
            System.out.println("Tokens generados: " + response.tokensGenerated());
            System.out.println("Estado de generación: " + (response.isDone() ? "COMPLETADA" : "EN PROGRESO"));
            
            System.out.println("\n================================");
            System.out.println("Auditoría de conexión finalizada.");
            System.out.println("================================");

        } catch (Exception e) {
            System.err.println("\n[ERROR] Fallo en la conexión con Ollama:");
            System.err.println(e.getMessage());
        }
    }
}