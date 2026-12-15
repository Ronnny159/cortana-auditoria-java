package com.cortana.business;

import java.io.IOException;

/**
 * Error de validación: Ollama respondió, pero su respuesta no cumple el contrato de Cortana.
 * Significa: "hablamos con Ollama, pero lo que dijo no es válido".
 */
public class OllamaValidationException extends IOException {
    public OllamaValidationException(String mensaje) {
        super(mensaje);
    }

    public OllamaValidationException(String mensaje, Throwable causa) {
        super(mensaje, causa);
    }
}