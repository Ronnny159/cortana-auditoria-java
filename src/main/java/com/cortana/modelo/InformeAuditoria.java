package com.cortana.modelo;

import java.util.List;

public record InformeAuditoria(
    int puntuacion,          // 0 a 100
    String resumen,          // Breve descripción general del estado del código
    List<Hallazgo> hallazgos // Lista de problemas encontrados
) {}