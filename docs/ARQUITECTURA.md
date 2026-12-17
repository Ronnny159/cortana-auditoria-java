# Arquitectura de Cortana

> Documento actualizado con la implementación de las fases 1 a 4. Última actualización: 15 de diciembre de 2026.

## Visión general

Cortana es una aplicación de escritorio Java 17 organizada en capas. La interfaz Swing solicita el trabajo a un servicio independiente de Swing; el servicio descubre los archivos `.java`, coordina la llamada a Ollama, calcula el hash, valida el informe y lo persiste mediante DAO sobre SQLite.

```mermaid
flowchart LR
    U[Usuario] --> UI[MainFrame<br/>Swing]
    UI --> S[AuditoriaService]
    S --> O[OllamaClient]
    O --> OLL[(Ollama local<br/>:11434)]
    S --> H[HashUtil]
    S --> M[InformeAuditoria / Hallazgo]
    S --> DB[DatabaseConnection + DAOs]
    DB --> SQL[(SQLite<br/>data/cortana.db)]
```

## Capas y componentes

| Capa | Paquete | Componentes | Responsabilidad |
|------|---------|-------------|-----------------|
| Presentación | `com.cortana.presentation` | `App`, `MainFrame` | Punto de entrada, ventana principal, selección de ruta, ejecución en segundo plano y visualización. |
| Servicio | `com.cortana.service` | `AuditoriaService` | Orquestación del proyecto, validaciones de entrada, cálculo del hash, guardado y control de errores. |
| Negocio | `com.cortana.business` | `OllamaClient`, `OllamaResponse`, `OllamaConnectionException`, `OllamaValidationException` | Comunicación HTTP con Ollama, prompt de auditoría y validación del contrato JSON. |
| Persistencia | `com.cortana.data` | `DatabaseConnection`, `InformeAuditoriaDAO`, `HallazgoDAO` | Esquema SQLite, DAO, transacciones y consultas. |
| Modelo | `com.cortana.modelo` | `InformeAuditoria`, `Hallazgo` | Representación del informe y de cada hallazgo mediante records. |
| Utilidades | `com.cortana.util` | `HashUtil` | Cálculo del hash SHA-256 y validación de su formato hexadecimal. |

La capa de servicio no depende de Swing; la interfaz tampoco accede directamente a los DAO.

## Presentación (Swing)

- `App.main()` invoca `MainFrame.mostrar()`, que configura el look and feel del sistema y abre la ventana.
- `MainFrame` permite elegir un directorio con `JFileChooser` o escribir la ruta manualmente. La ruta escrita se valida mediante un `DocumentListener`.
- El botón **Iniciar auditoría** permanece deshabilitado hasta que la ruta sea un directorio existente.
- Al iniciar, la ventana deshabilita los controles y ejecuta `AuditoriaService.auditarProyecto()` dentro de un `SwingWorker` para no bloquear el hilo de eventos de Swing.
- Al finalizar, se rellenan:
  - una tabla con columnas **Archivo**, **Severidad**, **Línea** y **Descripción**;
  - un panel de detalles que muestra la descripción del hallazgo seleccionado;
  - una etiqueta de estado con el total de archivos procesados, hallazgos y errores;
  - un cuadro de diálogo con los errores agrupados por comunicación, validación u otros.
- La auditoría no actualiza los resultados archivo por archivo: la tabla se llena cuando termina toda la ejecución.
- No existe un botón de cancelación en la interfaz, aunque el servicio contempla interrupciones del hilo de trabajo.

## Servicio de auditoría

`AuditoriaService` recibe un `OllamaClient`, la ruta de la base de datos, el modelo y la versión del prompt. El constructor por defecto utiliza:

| Parámetro | Valor |
|-----------|-------|
| Base de datos | `data/cortana.db` |
| Modelo | `qwen2.5-coder:7b-instruct-q4_K_M` |
| Versión del prompt | `fase4-v1` |

### Métodos principales

- **`descubrirArchivosJava(Path)`**: valida que el directorio exista y sea un directorio; recorre su contenido de forma recursiva; excluye `target`, `build`, `out`, `.git`, `node_modules`, `.idea` y `.vscode`; ignora enlaces simbólicos; solo acepta nombres terminados en `.java` (en minúsculas); devuelve una lista ordenada e inmutable. Lanza excepción si no encuentra archivos o si no puede recorrer el árbol.
- **`auditarArchivo(Path)`**: valida que sea un archivo regular, con extensión `.java` y sin enlace simbólico; lee el contenido como UTF-8; rechaza archivos vacíos o con solo espacios; calcula el SHA-256 y pide el informe a `OllamaClient`.
- **`guardarInforme(ResultadoArchivo)`**: valida el resultado y el hash, abre la conexión, inicializa el esquema y guarda el informe con sus hallazgos. Devuelve el resultado con el ID asignado.
- **`auditarProyecto(Path)`**: descubre los archivos y repite auditar y guardar cada uno. Los fallos por archivo se acumulan en `errores`; si hay dos fallos de conexión consecutivos, detiene la auditoría y lanza una excepción. Si el hilo se interrumpe, restaura el estado de interrupción y aborta.

### Resultados y errores

- `ResultadoArchivo`: archivo, hash, ID del informe (cuando ya fue persistido) e `InformeAuditoria`.
- `ResultadoProyecto`: directorio, resultados, errores, modelo y versión del prompt. Expone totales de procesados/fallidos y si hubo errores.
- `ErrorArchivo`: archivo y mensaje.
- `AuditoriaException`: excepción de dominio del servicio.

Los errores de comunicación y validación de Ollama se traducen a mensajes con prefijos:

| Prefijo | Significado |
|---------|-------------|
| `[COMUNICACIÓN]` | No se pudo hablar con Ollama (conexión, HTTP, timeout). |
| `[VALIDACIÓN]` | Ollama respondió, pero el informe no cumple el contrato. |
| `[ERROR_IO]` | Falló la lectura o escritura de un archivo. |
| `[INTERRUPCIÓN]` | El hilo de auditoría fue interrumpido. |

La detección de errores de conexión para cortar el proyecto se hace a partir del texto del mensaje (`[COMUNICACIÓN]`, `connection refused`, `connectexception`, `timed out`, entre otros).

## Cliente de Ollama

`OllamaClient` se construye con una URL base y un nombre de modelo. Usa `java.net.http.HttpClient` con un timeout de conexión de 10 segundos y solicitudes con timeout de 5 minutos. El Gson se usa para construir y leer JSON.

### `generate(prompt)`

Envía un `POST /api/generate` con `model`, `prompt` y `stream: false`. La respuesta debe contener `response`, `eval_count` y `done`; se devuelve un `OllamaResponse` con texto, tokens generados y estado.

### `auditarCodigo(codigoJava)`

Envía un `POST /api/generate` con `model`, `prompt`, `format: "json"` y `stream: false`. El prompt define el rol de auditor y exige un JSON con la estructura del informe. Un código HTTP distinto de 200, un timeout o una conexión rechazada lanzan `OllamaConnectionException`.

La respuesta de Ollama se procesa así:

1. Se parsea el JSON exterior y se exige el campo `response` como texto.
2. Se eliminan los delimitadores markdown ```json ... ``` si están presentes.
3. Se parsea el JSON interno.
4. Se validan campos, tipos, rangos y valores semánticos.
5. Se construye el `InformeAuditoria`.

Los errores de contrato lanzan `OllamaValidationException`. Ambas excepciones extienden `IOException`.

## Contrato de datos del informe

| Campo | Tipo | Regla |
|-------|------|-------|
| `puntuacion` | entero | Obligatorio; número entre 0 y 100. |
| `resumen` | string | Obligatorio; no puede estar vacío. |
| `hallazgos` | arreglo | Obligatorio; puede estar vacío. |
| `severidad` | string | Obligatoria; se acepta `CRÍTICO`, `CRITICO`, `ALTO`, `MEDIO` o `BAJO` (se normaliza a mayúsculas). El prompt solicita las cuatro variantes con tilde correcta y la base acepta ambas formas de `CRÍTICO`. |
| `linea` | entero | No negativo; si se omite se usa 0. Se acepta el alias `line`. |
| `descripcion` | string | Obligatoria; no vacía. Se acepta el alias `description`. |
| `recomendacion` | string | Obligatoria; no vacía. Se acepta el alias `recommendation`. |

Los alias permitidos en español/inglés son propios del parser; el contrato canónico se mantiene en español. Un hallazgo que no sea un objeto JSON se rechaza.

## Persistencia

### Conexión y esquema

`DatabaseConnection` abre `jdbc:sqlite:<ruta>`, activa `PRAGMA foreign_keys = ON` y ofrece `inicializarEsquema()`.

Tablas creadas:

**`informes_auditoria`**

| Columna | Tipo | Restricción |
|---------|------|-------------|
| `id` | INTEGER | Clave primaria autoincremental. |
| `hash_codigo` | TEXT | 64 caracteres hexadecimales en minúsculas; no nulo. |
| `puntuacion` | INTEGER | Entre 0 y 100. |
| `resumen` | TEXT | No vacío. |
| `modelo` | TEXT | No nulo. |
| `version_prompt` | TEXT | Puede ser nulo. |
| `fecha_creacion` | TEXT | No nula; se guarda como texto generado con `Timestamp.from(Instant.now()).toString()`. |

**`hallazgos`**

| Columna | Tipo | Restricción |
|---------|------|-------------|
| `id` | INTEGER | Clave primaria autoincremental. |
| `informe_id` | INTEGER | Clave foránea a `informes_auditoria(id)` con `ON DELETE CASCADE`. |
| `severidad` | TEXT | `CRÍTICO`, `CRITICO`, `ALTO`, `MEDIO` o `BAJO`. |
| `linea` | INTEGER | Mayor o igual que 0. |
| `descripcion` | TEXT | No vacía. |
| `recomendacion` | TEXT | No vacía. |

Índices: `idx_informes_hash`, `idx_informes_fecha`, `idx_hallazgos_informe` e `idx_hallazgos_severidad`.

La ruta del archivo auditado no se almacena; la trazabilidad se apoya en el hash del contenido.

### DAO

- **`InformeAuditoriaDAO`**
  - `guardarInforme(...)`: inicia una transacción, valida el hash, inserta el informe, inserta los hallazgos en lote si existen y confirma. Ante `SQLException`, `RuntimeException` o `Error` ejecuta rollback y propaga la causa original; si el rollback falla, lo agrega como excepción suprimida.
  - `buscarDetallePorId(int)`: devuelve metadatos completos e incluye los hallazgos; retorna `null` si no existe.
  - `buscarPorId(int)`: devuelve solo el `InformeAuditoria`.
  - `listarInformes()`: devuelve resúmenes ordenados de forma descendente por ID.
  - `eliminarInforme(int)`: elimina un informe; lanza `SQLException` si no existe.
- **`HallazgoDAO`**
  - `guardarHallazgos(int, List<Hallazgo>)`: inserción por lote; debe ejecutarse dentro de la transacción del informe.
  - `buscarPorInformeId(int)`: devuelve los hallazgos ordenados por inserción.
  - `eliminarPorInformeId(int)`: elimina los hallazgos de un informe.

Cada auditoría de archivo se guarda en su propia transacción. El proyecto no se envuelve en una transacción global: si un archivo falla, los informes ya guardados permanecen.

## Flujo completo de una auditoría

1. El usuario elige un directorio y pulsa **Iniciar auditoría**.
2. `MainFrame` crea `OllamaClient` y `AuditoriaService` y lanza `auditarProyecto()` en un `SwingWorker`.
3. `AuditoriaService` descubre y ordena los archivos `.java`.
4. Por cada archivo:
   - Valida el archivo, lee el contenido en UTF-8 y calcula el SHA-256.
   - Envía el código a `OllamaClient.auditarCodigo()`.
   - Ollama responde con el JSON exterior; `OllamaClient` extrae y valida el JSON interno.
   - `AuditoriaService` persiste el informe y sus hallazgos en SQLite.
   - Si el archivo falla, registra el error y continúa con el siguiente.
5. Al terminar, la ventana muestra la tabla de hallazgos, el estado con totales y, si hubo errores, un diálogo agrupado por tipo.

## Configuración y pruebas

- Las constantes de la interfaz (`DB_PATH`, `MODELO_USADO`, `VERSION_PROMPT`) y la URL de Ollama están fijadas en `MainFrame`.
- La suite agrupa 75 pruebas unitarias. Las pruebas del servicio usan stubs de `OllamaClient`; no hay integración automatizada contra Ollama real ni pruebas de la interfaz Swing.
- La prueba de enlaces simbólicos se omite automáticamente si el entorno no permite crearlos.
