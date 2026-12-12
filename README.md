# Cortana - Auditor de Código Java

Sistema de auditoría de código Java impulsado por IA local (Ollama) con persistencia SQLite.

## Estado del proyecto

### ✅ Fase 1 - Conexión básica
- Conexión HTTP con Ollama local
- Manejo de errores de conexión

### ✅ Fase 2 - Parseador de informes
- Modelo de informe de auditoría
- Parseo robusto de JSON con Gson
- Validación estricta (campos, tipos, rangos, semántica)
- 18 pruebas unitarias del parser

### ✅ Fase 3 - Persistencia SQLite
- Base de datos SQLite con esquema normalizado
- Patrón DAO (separación de responsabilidades)
- Transacciones atómicas (commit/rollback)
- Hash SHA-256 del código auditado
- Historial de auditorías persistente
- Pruebas con base de datos temporal


## Requisitos
- Java 17+
- Maven 3.8+
- Ollama corriendo en localhost:11434
- Modelo: qwen2.5-coder:7b-instruct-q4_K_M

## Compilar y ejecutar

```bash
mvn clean compile exec:java