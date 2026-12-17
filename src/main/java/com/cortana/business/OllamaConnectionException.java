package com.cortana.business;

import java.io.IOException;

/**
 * Error de comunicación con Ollama: timeout, conexión rechazada, servidor caído.
 * Significa: "no pudimos hablar con Ollama".
 */
public class OllamaConnectionException extends IOException {
    public OllamaConnectionException(String mensaje) {
        super(mensaje);
    }

    public OllamaConnectionException(String mensaje, Throwable causa) {
        super(mensaje, causa);
    }
}