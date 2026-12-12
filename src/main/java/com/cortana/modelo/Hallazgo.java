package com.cortana.modelo;

public record Hallazgo(
    String severidad,    // Ej: "CRÍTICO", "ALTO", "MEDIO", "BAJO"
    int linea,           // Número de línea aproximado del error
    String descripcion,  // Qué está mal
    String recomendacion // Cómo arreglarlo
) {}