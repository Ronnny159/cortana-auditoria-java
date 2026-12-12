# Cortana - Auditor de Código Java

Sistema de auditoría de código Java impulsado por IA local (Ollama).

## Estado del proyecto

### ✅ Fase 1 - Conexión básica
- Conexión HTTP con Ollama local
- Manejo de errores de conexión
- Respuesta básica de la IA

### ✅ Fase 2 - Parseador de informes
- Modelo de informe de auditoría (`InformeAuditoria`, `Hallazgo`)
- Parseo robusto de JSON con Gson
- Validación estricta de respuestas (campos, tipos, rangos, semántica)
- Separación clara entre fallos del sistema y hallazgos de auditoría
- 18 pruebas unitarias del parser

### 🔜 Fase 3 - Pendiente
- Persistencia con SQLite
- Avatar Live2D
- Auditoría de código real con informes detallados

## Requisitos
- Java 17+
- Maven 3.8+
- Ollama corriendo en localhost:11434
- Modelo: qwen2.5-coder:7b-instruct-q4_K_M

## Compilar y ejecutar

```bash
mvn clean compile exec:java