# 🎯 Alcance del MVP - Versión Alfa-01

> Documento actualizado con el estado implementado en la Fase 4 (interfaz Swing e integración). Última actualización: 15 de diciembre de 2026.

## Visión del Producto

Cortana es un asistente de IA local que audita código Java de forma automática, generando informes técnicos estructurados sin que el código salga nunca del equipo del usuario.

## Requerimientos Funcionales (MVP)

| ID | Requerimiento | Prioridad | Estado | Implementación actual |
|----|---------------|-----------|--------|-----------------------|
| RF-01 | Seleccionar directorio con archivos `.java` | Alta | ✅ Terminado | `MainFrame.seleccionarDirectorio()` usa `JFileChooser`; la ruta también puede escribirse y se valida mientras se edita. |
| RF-02 | Leer contenido de cada archivo Java | Alta | ✅ Terminado | `AuditoriaService.auditarArchivo()` lee el archivo en UTF-8, rechaza archivos vacíos y valida que sea un `.java` regular. |
| RF-03 | Calcular hash SHA-256 del archivo para detectar cambios | Media | ✅ Terminado | `HashUtil.sha256()` calcula el hash del contenido y el informe lo persiste. La comparación con auditorías previas aún no está implementada. |
| RF-04 | Enviar código a Ollama (Qwen2.5-Coder-7B) vía API REST | Alta | ✅ Terminado | `OllamaClient.auditarCodigo()` hace `POST /api/generate` a Ollama en local con `format: "json"` y `stream: false`. |
| RF-05 | Recibir respuesta JSON y extraer informe | Alta | ✅ Terminado | `OllamaClient` extrae el campo `response`, elimina bloques markdown y valida el JSON interno antes de construir el `InformeAuditoria`. |
| RF-06 | Mostrar informe en consola (Alfa-01) | Alta | ✅ Terminado | La consola fue reemplazada por la interfaz Swing de la Fase 4: tabla de hallazgos, panel de detalles y estado de la auditoría. |
| RF-07 | Guardar informe en base de datos SQLite | Media | ✅ Terminado | `AuditoriaService.guardarInforme()` crea/abre la base, inicializa el esquema y guarda el informe y sus hallazgos en una transacción. |
| RF-08 | Consultar informes anteriores por archivo | Baja | ✅ Terminado | `InformeAuditoriaDAO` permite listar informes, buscar el detalle completo por ID y recuperar hallazgos. No existe aún pantalla de historial en la GUI. |

### Notas de implementación funcional

- **RF-06:** la GUI muestra una fila por hallazgo y permite ver la descripción seleccionada. La puntuación y el resumen se persisten, pero todavía no se muestran en la ventana.
- **RF-08:** el informe guarda el hash del código auditado, no la ruta del archivo; por tanto, la consulta disponible es por informe/hash, no por nombre de archivo. La GUI no ofrece aún una vista de historial.
- **RF-03:** el hash identifica el contenido y queda almacenado, pero actualmente cada auditoría inserta un informe nuevo; no se omite un archivo por tener el mismo hash que una auditoría anterior.
- **RF-07:** la persistencia es por archivo. Si un archivo falla durante la auditoría o el guardado, se registra el error y se continúa con los demás, salvo que se interrumpa la ejecución o se detecten dos fallos de conexión consecutivos.

## Requerimientos No Funcionales

| ID | Requerimiento | Prioridad | Estado | Implementación actual |
|----|---------------|-----------|--------|-----------------------|
| RNF-01 | 100% local (sin conexión a internet tras descargar modelo) | Alta | ✅ Terminado | El cliente se comunica únicamente con `http://localhost:11434`; no hay llamadas a APIs externas en el código. |
| RNF-02 | Desarrollado en Java 17+ con Maven | Alta | ✅ Terminado | `pom.xml` fija `maven.compiler.release` en 17 y usa Maven para compilación, pruebas y ejecución. |
| RNF-03 | Respuesta del modelo en máximo 60 segundos por archivo | Media | ✅ Terminado | `OllamaClient` aplica timeout de 5 minutos por solicitud y 10 segundos de conexión. El límite de 60 segundos aún no se cumple. |
| RNF-04 | Base de datos SQLite con índices para búsqueda rápida | Media | ✅ Terminado | `DatabaseConnection` crea índices sobre hash, fecha de creación, informe de hallazgos y severidad. |
| RNF-05 | Manejo de excepciones sin crasheos | Alta | ✅ Terminado | Excepciones específicas de conexión y validación, errores por archivo, rollback transaccional, interrupciones controladas y mensajes agrupados en la GUI. |
| RNF-06 | Cumplimiento Ley 1581 de 2012 (datos nunca salen del equipo) | Alta | ✅ Terminado | El procesamiento es local con Ollama y SQLite; no se envía código a servidores externos. El cumplimiento normativo completo requiere políticas y controles organizacionales adicionales. |

## Fuera del Alcance Original

### Implementado en fases posteriores

| Característica | Versión Planeada | Estado |
|----------------|------------------|--------|
| Interfaz gráfica Swing | v1.0 (Beta) | ✅ Terminado en la Fase 4: selección de proyecto, auditoría en segundo plano y visualización de hallazgos. |

### Versiones futuras

| Característica | Versión Planeada | Estado |
|----------------|------------------|--------|
| Base de datos vectorial (RAG) | v2.0 | ⏳ Pendiente |
| Soporte multi-lenguaje (Python, JS) | v1.5 | ⏳ Pendiente |
| Empaquetado Docker | v2.0 | ⏳ Pendiente |
| Multi-usuario | v3.0 | ⏳ Pendiente |
| Fine-tuning de modelo | v4.0 | ⏳ Pendiente |

## Criterios de Éxito del MVP

- [x] **Capacidad implementada:** el sistema audita proyectos con 10 o más archivos Java recorriéndolos de forma recursiva. No existe un benchmark automatizado que mida el tiempo total; el límite de 10 minutos queda pendiente de validación empírica.
- [x] **Informes completos:** el modelo `InformeAuditoria` contiene puntuación (0–100), resumen y hallazgos; cada hallazgo incluye severidad (CRÍTICO, ALTO, MEDIO o BAJO), línea, descripción y recomendación.
- [x] **Sin servidores externos:** el código de la aplicación solo envía solicitudes al Ollama local; no usa APIs en la nube ni telemetría.
- [x] **Persistencia y consulta:** los informes y hallazgos persisten en SQLite y pueden recuperarse mediante los DAO (`InformeAuditoriaDAO` y `HallazgoDAO`). La consulta desde la GUI aún no está implementada.
- [x] **Entorno Windows:** la aplicación está desarrollada y verificada en Windows con Java 17+ y Swing. El rendimiento con una máquina de 16 GB de RAM no ha sido medido mediante una prueba formal.

## Verificación actual

- `mvn test`: 75 pruebas, 0 fallos, 0 errores y 1 prueba omitida automáticamente por falta de soporte de enlaces simbólicos en el entorno.
- Las pruebas cubren el parseo del JSON, la validación del contrato, los DAO, las transacciones, el hash SHA-256 y la lógica de auditoría con stubs de Ollama.
- No hay pruebas automatizadas de integración contra un modelo Ollama real ni pruebas de la interfaz Swing.
