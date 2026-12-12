# Arquitectura de Cortana

## Componentes principales

### App
Punto de entrada de la aplicación. Coordina la interacción entre el usuario y el sistema de auditoría.

### OllamaClient
Cliente HTTP que se comunica con la API local de Ollama.

- **Endpoint utilizado**: `/api/generate`
- **Métodos**:
  - `generate(prompt)`: Envía un prompt simple y devuelve una `OllamaResponse` (texto, tokens, estado).
  - `auditarCodigo(codigoJava)`: Envía código Java y devuelve un `InformeAuditoria` estructurado.

### Modelos
- `OllamaResponse`: Respuesta simple de Ollama (texto, tokens, estado).
- `InformeAuditoria`: Informe estructurado con puntuación (0-100), resumen y lista de hallazgos.
- `Hallazgo`: Un problema encontrado en el código auditado (severidad, línea, descripción, recomendación).

## Contrato de datos del informe

| Campo         | Tipo    | Regla                                    |
| ------------- | ------- | ---------------------------------------- |
| puntuacion    | int     | Entero entre 0 y 100                     |
| resumen       | String  | No vacío                                 |
| hallazgos     | Array   | Puede estar vacío                        |
| severidad     | String  | CRÍTICO, ALTO, MEDIO o BAJO              |
| linea         | int     | Entero no negativo (0 si es desconocida) |
| descripcion   | String  | No vacío                                 |
| recomendacion | String  | No vacío                                 |

Si la respuesta de la IA no cumple este contrato, `auditarCodigo()` lanza `IOException`.

## Flujo de auditoría
1. El usuario proporciona código Java.
2. `OllamaClient` envía el código con un prompt estructurado y `format: "json"`.
3. Ollama responde con un JSON envuelto en su formato estándar (`{"response": "...", ...}`).
4. `OllamaClient` extrae el campo `response`, limpia markdown y parsea el JSON interno.
5. Se validan estrictamente todos los campos, tipos, rangos y valores semánticos.
6. Si todo es válido, se devuelve un `InformeAuditoria`.
7. Si algo falla, se lanza `IOException` (fallo del sistema, no del código auditado).