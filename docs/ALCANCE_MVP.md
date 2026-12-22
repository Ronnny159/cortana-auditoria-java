# 🎯 Alcance del MVP - Versión Alfa-01

> Documento actualizado con el estado implementado de las fases 4 y 5. Última actualización: 21 de diciembre de 2026.

## Visión del Producto

Cortana es un asistente de IA local que audita código Java de forma automática, genera informes técnicos estructurados sin que el código salga del equipo del usuario y permite consultar el historial de auditorías desde una interfaz de escritorio.

## Requerimientos Funcionales (MVP)

| ID | Requerimiento | Prioridad | Estado | Implementación actual |
|----|---------------|-----------|--------|-----------------------|
| RF-01 | Seleccionar directorio con archivos `.java` | Alta | ✅ Terminado | `MainFrame.seleccionarDirectorio()` usa `JFileChooser`; la ruta también puede escribirse y se valida mientras se edita, recortando espacios accidentales. |
| RF-02 | Leer contenido de cada archivo Java | Alta | ✅ Terminado | `AuditoriaService.auditarArchivo()` lee el archivo en UTF-8, rechaza archivos vacíos y valida que sea un `.java` regular. |
| RF-03 | Calcular hash SHA-256 del archivo para detectar cambios | Media | ✅ Terminado | `HashUtil.sha256()` calcula el hash y este se usa como parte de la clave de caché junto con el modelo y la versión del prompt. |
| RF-04 | Enviar código a Ollama (Qwen2.5-Coder-7B) vía API REST | Alta | ✅ Terminado | `OllamaClient.auditarCodigo()` hace `POST /api/generate` a Ollama local con `format: "json"` y `stream: false`. |
| RF-05 | Recibir respuesta JSON y extraer informe | Alta | ✅ Terminado | `OllamaClient` extrae el campo `response`, limpia markdown y valida el JSON interno antes de construir el `InformeAuditoria`. |
| RF-06 | Mostrar informe en consola (Alfa-01) | Alta | ✅ Terminado | La consola fue reemplazada por la interfaz Swing: tabla de hallazgos, panel de problema y recomendación, contador y estado en vivo. |
| RF-07 | Guardar informe en base de datos SQLite | Media | ✅ Terminado | `AuditoriaService.guardarInforme()` guarda informe y hallazgos en una transacción; las consultas del historial usan `LEFT JOIN`. |
| RF-08 | Consultar informes anteriores por archivo | Baja | ✅ Terminado | `HistorialFrame` permite filtrar por puntuación mínima, revisar el detalle completo y eliminar informes. La consulta se apoya en el hash del contenido, no en la ruta. |

### Fase 5 - Consolidación

| ID | Requerimiento | Prioridad | Estado | Implementación actual |
|----|---------------|-----------|--------|-----------------------|
| RF-09 | Reutilizar auditorías mediante caché | Media | ✅ Terminado | `AuditoriaService` busca por `hash_codigo`, `modelo` y `version_prompt`. Un cache hit devuelve el informe con su ID y evita llamar a Ollama. |
| RF-10 | Historial visual de auditorías | Media | ✅ Terminado | `HistorialFrame` muestra informes, filtro por puntuación mínima, detalle completo, hallazgos y eliminación con confirmación. |
| RF-11 | Mostrar resultados mientras se ejecuta la auditoría | Media | ✅ Terminado | `ProgresoAuditoria` notifica archivos y hallazgos; `MainFrame` publica los cambios con `SwingWorker.publish/process`. |
| RF-12 | Evitar la duplicación de informes en caché | Alta | ✅ Terminado | Si el resultado de caché ya tiene `informeId`, `guardarInforme()` no inserta nuevamente. Existe una guarda defensiva adicional en el servicio. |
| RF-13 | Optimizar consultas del historial | Media | ✅ Terminado | `InformeAuditoriaDAO` recupera informes y hallazgos con `LEFT JOIN` y agrupa el resultado en una sola consulta, evitando N+1. |
| RF-14 | Cancelar una auditoría en curso | Media | ✅ Terminado | El botón **Cancelar** invoca `SwingWorker.cancel(true)`; el servicio propaga la interrupción y conserva los informes ya guardados. |

### Notas de implementación funcional

- **RF-06:** la ventana principal muestra los hallazgos y el detalle (problema y recomendación). La puntuación y el resumen se consultan en la ventana de historial.
- **RF-08:** el informe guarda el hash del código auditado, no la ruta del archivo; la consulta disponible es por informe o por hash, no por nombre de archivo.
- **RF-11:** el streaming es por archivo y hallazgo, no token a token. Ollama responde con `stream: false` y el servicio publica los hallazgos cuando termina cada archivo.
- **RF-10:** al eliminar un informe desde el historial se eliminan sus hallazgos por cascada y se invalida su entrada de caché, porque la caché vive en la misma tabla `informes_auditoria`.
- **RF-13:** la persistencia de cada archivo es independiente. Si un archivo falla, se registra el error y se continúa con los demás, salvo interrupción o dos fallos de conexión consecutivos.

## Requerimientos No Funcionales

| ID | Requerimiento | Prioridad | Estado | Implementación actual |
|----|---------------|-----------|--------|-----------------------|
| RNF-01 | 100% local (sin conexión a internet tras descargar el modelo) | Alta | ✅ Terminado | El cliente se comunica únicamente con `http://localhost:11434`; no hay llamadas a APIs externas en el código. |
| RNF-02 | Desarrollado en Java 17+ con Maven | Alta | ✅ Terminado | `pom.xml` fija `maven.compiler.release` en 17 y usa Maven para compilación, pruebas y ejecución. |
| RNF-03 | Respuesta del modelo con tiempo máximo controlado por archivo | Media | ✅ Terminado | `OllamaClient` aplica timeout de 5 minutos por solicitud y 10 segundos de conexión. El objetivo inicial de 60 segundos se amplió para soportar archivos grandes. |
| RNF-04 | Base de datos SQLite con índices para búsqueda rápida | Media | ✅ Terminado | `DatabaseConnection` crea índices sobre hash, fecha, informe de hallazgos y severidad; las consultas de historial usan JOIN. |
| RNF-05 | Manejo de excepciones sin crasheos | Alta | ✅ Terminado | Excepciones tipadas de comunicación, validación, E/S, interrupción y persistencia; errores por archivo, rollback transaccional, cancelación controlada y mensajes agrupados en la GUI. |
| RNF-06 | Cumplimiento Ley 1581 de 2012 (datos nunca salen del equipo) | Alta | ✅ Terminado | El procesamiento es local con Ollama y SQLite; no se envía código a servidores externos. El cumplimiento normativo completo requiere políticas y controles organizacionales adicionales. |
| RNF-07 | Interfaz responsiva durante auditorías largas | Alta | ✅ Terminado | La auditoría se ejecuta en segundo plano con `SwingWorker`; el hilo de eventos solo actualiza componentes Swing. |

## Fuera del Alcance Original

### Implementado en fases posteriores

| Característica | Versión Planeada | Estado |
|----------------|------------------|--------|
| Interfaz gráfica Swing | v1.0 (Beta) | ✅ Terminado en la Fase 4: selección de proyecto, auditoría en segundo plano, cancelación, streaming y hallazgos. |
| Historial visual, caché y optimización de consultas | Fase 5 | ✅ Terminado: `HistorialFrame`, caché por hash/modelo/prompt y consultas con JOIN. |

### Versiones futuras

| Característica | Versión Planeada | Estado |
|----------------|------------------|--------|
| Base de datos vectorial (RAG) | v2.0 | ⏳ Pendiente |
| Soporte multi-lenguaje (Python, JS) | v1.5 | ⏳ Pendiente |
| Empaquetado Docker | v2.0 | ⏳ Pendiente |
| Multi-usuario | v3.0 | ⏳ Pendiente |
| Fine-tuning de modelo | v4.0 | ⏳ Pendiente |
| Paralelismo con `ExecutorService` | Sin definir | ⏳ Pendiente |
| Exportación a PDF/Markdown | Sin definir | ⏳ Pendiente |
| Avatar Live2D | Sin definir | ⏳ Pendiente |
| Comparación temporal de auditorías | Sin definir | ⏳ Pendiente |

## Criterios de Éxito del MVP

- [x] **Auditoría de proyectos reales:** se auditaron 25 archivos en 7:30 y 50 archivos en 10:40; el umbral original de 10 archivos se supera con capacidad de recorrido recursivo.
- [x] **Informes completos:** el modelo `InformeAuditoria` contiene puntuación (0–100), resumen y hallazgos; cada hallazgo incluye severidad (CRÍTICO, ALTO, MEDIO o BAJO), línea, descripción y recomendación. El historial los muestra completos.
- [x] **Sin servidores externos:** el código de la aplicación solo envía solicitudes al Ollama local; no usa APIs en la nube ni telemetría.
- [x] **Persistencia y consulta:** los informes y hallazgos persisten en SQLite y se consultan desde la ventana de historial.
- [x] **Entorno Windows:** la aplicación está desarrollada y verificada en Windows con Java 17+ y Swing. Los tiempos se midieron en un portátil con RTX 3050 Laptop de 6 GB.
- [x] **Caché y escalabilidad:** la segunda auditoría reutiliza informes en menos de 10 segundos; se probaron 50 archivos sin caídas de Ollama.
- [x] **Cancelación:** una auditoría en curso puede interrumpirse sin perder los informes ya guardados.

## Verificación actual

- `mvn test`: 89 pruebas, 0 fallos, 0 errores y 1 prueba omitida automáticamente por falta de soporte de enlaces simbólicos en el entorno.
- Las pruebas cubren parseo JSON, validación, DAO, transacciones, JOIN, caché, streaming, interrupciones, hash SHA-256 y lógica de auditoría con stubs de Ollama.
- Las métricas de rendimiento (25 y 50 archivos) se obtuvieron con auditorías reales, no con stubs.
- No hay CI automatizado ni pruebas de integración contra Ollama real ni pruebas de la interfaz Swing.
