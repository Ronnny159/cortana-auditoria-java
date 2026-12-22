# Arquitectura de Cortana

> Documento actualizado con la implementación de las fases 1 a 5. Última actualización: 21 de diciembre de 2026.

## Visión general

Cortana es una aplicación de escritorio Java 17 organizada en capas. La interfaz Swing solicita el trabajo a un servicio independiente de Swing; el servicio descubre los archivos `.java`, consulta la caché, coordina la llamada a Ollama, calcula el hash, valida el informe y lo persiste mediante DAO sobre SQLite. La ventana de historial consulta directamente los DAO para mostrar los informes persistidos.

```mermaid
flowchart LR
    U[Usuario] --> UI[MainFrame<br/>HistorialFrame<br/>Swing]
    UI --> S[AuditoriaService]
    UI --> HDAOS[InformeAuditoriaDAO]
    S --> O[OllamaClient]
    S --> H[HashUtil]
    S --> DAOS[InformeAuditoriaDAO / HallazgoDAO]
    O --> OLL[(Ollama local<br/>:11434)]
    DAOS --> DB[(SQLite<br/>data/cortana.db)]
    HDAOS --> DB
```

## Capas y componentes

| Capa | Paquete | Componentes | Responsabilidad |
|------|---------|-------------|-----------------|
| Presentación | `com.cortana.presentation` | `App`, `MainFrame`, `HistorialFrame` | Punto de entrada, ventana principal, historial, ejecución en segundo plano y visualización. |
| Servicio | `com.cortana.service` | `AuditoriaService` | Orquestación del proyecto, caché, validaciones, hash, guardado, progreso y control de errores. |
| Negocio | `com.cortana.business` | `OllamaClient`, `OllamaResponse`, `OllamaConnectionException`, `OllamaValidationException` | Comunicación HTTP con Ollama, prompt de auditoría y validación del contrato JSON. |
| Persistencia | `com.cortana.data` | `DatabaseConnection`, `InformeAuditoriaDAO`, `HallazgoDAO` | Esquema SQLite, DAO, transacciones, consultas con JOIN y borrado. |
| Modelo | `com.cortana.modelo` | `InformeAuditoria`, `Hallazgo` | Representación del informe y de cada hallazgo mediante records. |
| Utilidades | `com.cortana.util` | `HashUtil` | Cálculo del hash SHA-256 y validación de su formato hexadecimal. |

El servicio no depende de Swing. La interfaz usa el servicio para las auditorías y los DAO para la ventana de historial y la comprobación inicial de informes existentes.

## Presentación (Swing)

### Ventana principal

- `App.main()` invoca `MainFrame.mostrar()`, que configura el look and feel del sistema y abre la ventana.
- `MainFrame` permite elegir un directorio con `JFileChooser` o escribir la ruta manualmente. La ruta escrita se valida mediante un `DocumentListener` y se recorta con `trim()`.
- El botón **Iniciar auditoría** permanece deshabilitado hasta que la ruta sea un directorio existente.
- Al iniciar, la ventana deshabilita los controles, muestra **Cancelar** y ejecuta `AuditoriaService.auditarProyecto()` dentro de un `SwingWorker` para no bloquear el hilo de eventos de Swing.
- El `SwingWorker` publica dos tipos de elementos:
  - `String`: mensajes de progreso (`Auditando archivo N/M: Archivo.java`);
  - `HallazgoConArchivo`: hallazgos individuales para añadir a la tabla.
- `process()` se ejecuta en el EDT y actualiza la tabla, el contador de hallazgos y el estado. La tabla **Hallazgos** tiene columnas **Archivo**, **Severidad**, **Línea** y **Descripción**.
- El panel de detalles muestra archivo, severidad, línea, problema y solución recomendada.
- El botón **Cancelar** llama a `SwingWorker.cancel(true)`; el servicio recibe la interrupción y los informes ya guardados se conservan.
- Al finalizar, la etiqueta de estado resume archivos, hallazgos y errores. Si hubo errores, un diálogo los agrupa en comunicación, validación, persistencia y otros.
- El botón **Ver historial** se habilita si la base ya contiene informes y abre `HistorialFrame.mostrar(DB_PATH)`.

### Ventana de historial

- `HistorialFrame` consulta los informes mediante `InformeAuditoriaDAO.listarInformes(int puntuacionMinima)`.
- Un `JSlider` filtra por puntuación mínima (0–100).
- La tabla muestra ID, fecha, modelo, versión del prompt, puntuación y cantidad de hallazgos.
- Al seleccionar una fila se muestran fecha, modelo, prompt, puntuación, hash, resumen y todos los hallazgos con su recomendación.
- La eliminación pide confirmación, borra el informe y sus hallazgos y recarga la tabla. La eliminación invalida también la caché porque los informes y la caché comparten la tabla `informes_auditoria`.

## Servicio de auditoría

`AuditoriaService` recibe un `OllamaClient`, la ruta de la base de datos, el modelo y la versión del prompt. El constructor por defecto utiliza:

| Parámetro | Valor |
|-----------|-------|
| Base de datos | `data/cortana.db` |
| Modelo | `qwen2.5-coder:7b-instruct-q4_K_M` |
| Versión del prompt | `fase4-v1` |

### Modelos de resultado y progreso

- `ResultadoArchivo`: archivo, hash, ID del informe (cuando ya está persistido) e `InformeAuditoria`.
- `ResultadoProyecto`: directorio, resultados, errores, modelo y versión del prompt. Expone totales de procesados/fallidos y si hubo errores.
- `ErrorArchivo`: archivo, mensaje y tipo de error.
- `AuditoriaException`: excepción de dominio con un enum `Tipo` (`COMUNICACION`, `VALIDACION`, `IO`, `INTERRUPCION`, `PERSISTENCIA`, `OTRO`).
- `ProgresoAuditoria`: interfaz funcional con `onArchivo(actual, total, nombreArchivo)` y `onHallazgo(nombreArchivo, hallazgo)` (este último tiene implementación por defecto vacía).

### Métodos principales

- **`descubrirArchivosJava(Path)`**: valida el directorio; recorre su contenido de forma recursiva; excluye `target`, `build`, `out`, `.git`, `node_modules`, `.idea` y `.vscode`; ignora enlaces simbólicos; solo acepta nombres terminados en `.java` (en minúsculas); devuelve una lista ordenada e inmutable. Lanza excepción si no encuentra archivos o si no puede recorrer el árbol.
- **`auditarArchivo(Path)`**: valida que sea un archivo regular, con extensión `.java` y sin enlace simbólico; lee el contenido como UTF-8; rechaza archivos vacíos o con solo espacios; calcula el SHA-256. Después consulta la caché por hash, modelo y versión de prompt. Si hay cache hit, reconstruye el `InformeAuditoria` y devuelve el resultado con el ID existente; si no, llama a `OllamaClient.auditarCodigo()`.
- **`guardarInforme(ResultadoArchivo)`**: valida el resultado y el hash. Si el resultado ya tiene `informeId` (cache hit), lo devuelve sin insertar; si no, abre la conexión, inicializa el esquema y guarda el informe con sus hallazgos.
- **`auditarProyecto(Path)`**: descubre los archivos y repite auditar y guardar cada uno. Informa el progreso por archivo y publica los hallazgos de cada archivo cuando termina su auditoría. Los fallos por archivo se acumulan en `errores`; si hay dos fallos de comunicación consecutivos, detiene la auditoría y lanza una excepción. Si el hilo se interrumpe, restaura el estado de interrupción y aborta.
- **`auditarProyecto(Path, ProgresoAuditoria)`**: variante que recibe el callback de progreso. `auditarProyecto(Path)` delega en esta con `null`.

### Política de errores

- Los errores de comunicación, validación, E/S y persistencia se traducen a `AuditoriaException` con su `Tipo`.
- Un fallo de un archivo se guarda en `ErrorArchivo` y la auditoría continúa con el siguiente archivo.
- Dos errores de tipo `COMUNICACION` consecutivos detienen la auditoría del proyecto.
- Una interrupción del hilo se propaga como `Tipo.INTERRUPCION`; en la ventana principal se refleja como auditoría cancelada.
- La caché se consulta dentro de `auditarArchivo`; un fallo de SQLite al consultarla produce un error de tipo `PERSISTENCIA`.

## Cliente de Ollama

`OllamaClient` se construye con una URL base y un nombre de modelo. Usa `java.net.http.HttpClient` con timeout de conexión de 10 segundos y solicitudes con timeout de 5 minutos. Gson se usa para construir y leer JSON.

### `generate(prompt)`

Envía un `POST /api/generate` con `model`, `prompt` y `stream: false`. La respuesta debe contener `response`, `eval_count` y `done`; se devuelve un `OllamaResponse` con texto, tokens generados y estado.

### `auditarCodigo(codigoJava)`

Envía un `POST /api/generate` con `model`, `prompt`, `format: "json"` y `stream: false`. El prompt define el rol de auditor y exige un JSON con la estructura del informe. Un código HTTP distinto de 200, un timeout o una conexión rechazada lanzan `OllamaConnectionException`.

La respuesta se procesa así:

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
| `severidad` | string | Obligatoria; se acepta `CRÍTICO`, `CRITICO`, `ALTO`, `MEDIO` o `BAJO`. Se normaliza a mayúsculas y `CRITICO` se convierte en `CRÍTICO`. |
| `linea` | entero | No negativo; si se omite se usa 0. Se acepta el alias `line`. |
| `descripcion` | string | Obligatoria; no vacía. Se acepta el alias `description`. |
| `recomendacion` | string | Obligatoria; no vacía. Se acepta el alias `recommendation`. |

Los alias español/inglés son propios del parser; el contrato canónico se mantiene en español. Un hallazgo que no sea un objeto JSON se rechaza.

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
| `fecha_creacion` | TEXT | No nula; texto generado con `Timestamp.from(Instant.now()).toString()`. |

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

La ruta del archivo auditado no se almacena; la trazabilidad se apoya en el hash del contenido. La base se crea en `data/cortana.db`; la carpeta `data/` no está versionada por Git.

### DAO

- **`InformeAuditoriaDAO`**
  - `guardarInforme(...)`: inicia una transacción, valida el hash, inserta el informe, inserta los hallazgos en lote si existen y confirma. Ante `SQLException`, `RuntimeException` o `Error` ejecuta rollback y propaga la causa original; si el rollback falla, conserva la información como excepción suprimida o causa.
  - `buscarDetallePorId(int)`: recupera un informe con todos sus hallazgos mediante una consulta `LEFT JOIN`; retorna `null` si no existe.
  - `buscarPorId(int)`: devuelve solo el `InformeAuditoria`.
  - `buscarPorHashYModelo(hash, modelo, versionPrompt)`: recupera el informe y todos sus hallazgos mediante una consulta `LEFT JOIN`. Es la consulta que usa la caché; si existieran informes duplicados para la misma clave, devuelve el de ID más reciente.
  - `listarInformes(int puntuacionMinima)`: devuelve informes completos con sus hallazgos en una sola consulta `LEFT JOIN`, filtrados por puntuación y ordenados por fecha descendente. Es la consulta que usa la ventana de historial.
  - `listarInformes()`: devuelve resúmenes de informes sin hallazgos, ordenados por ID descendente.
  - `eliminarInforme(int)`: elimina los hallazgos asociados y luego el informe; devuelve `true` si se eliminó el informe.
- **`HallazgoDAO`**
  - `guardarHallazgos(int, List<Hallazgo>)`: inserción por lote; debe ejecutarse dentro de la transacción del informe.
  - `buscarPorInformeId(int)`: devuelve los hallazgos ordenados por inserción.
  - `eliminarPorInformeId(int)`: elimina los hallazgos de un informe.

Los métodos con JOIN agrupan las filas en un `LinkedHashMap` por ID de informe y construyen listas inmutables de hallazgos, evitando las consultas N+1.

Cada auditoría de archivo se guarda en su propia transacción. El proyecto no se envuelve en una transacción global: si un archivo falla, los informes ya guardados permanecen. La base no define una restricción `UNIQUE` para la clave de caché; la deduplicación la garantiza el servicio.

## Flujo completo de una auditoría

1. El usuario elige un directorio y pulsa **Iniciar auditoría**.
2. `MainFrame` crea `OllamaClient` y `AuditoriaService` y lanza `auditarProyecto()` con un callback de progreso en un `SwingWorker`.
3. `AuditoriaService` descubre y ordena los archivos `.java`.
4. Por cada archivo:
   - Valida el archivo, lee el contenido en UTF-8 y calcula el SHA-256.
   - Consulta la caché por hash, modelo y versión de prompt.
   - Si hay cache hit, reutiliza el informe y su ID sin llamar a Ollama.
   - Si hay cache miss, envía el código a `OllamaClient.auditarCodigo()`.
   - Si hubo cache miss, persiste el informe y sus hallazgos en SQLite.
   - Notifica el progreso del archivo y cada hallazgo encontrado.
5. En el hilo de Swing, la tabla y el contador se actualizan a medida que llegan los hallazgos.
6. Al terminar, la ventana muestra el estado con totales y, si hubo errores, un diálogo agrupado por tipo.

## Concurrencia y ciclo de vida

- La auditoría se ejecuta en un hilo de trabajo de `SwingWorker`; las actualizaciones de componentes Swing se hacen en `process()` y `done()`.
- La cancelación se propaga con `cancel(true)` y el servicio restaura el flag de interrupción del hilo al detectarla.
- Si el usuario cancela, los hallazgos ya mostrados y los informes ya guardados permanecen.
- La auditoría es secuencial por archivo; todavía no hay paralelismo.

## Configuración y pruebas

- Las constantes de la interfaz (`DB_PATH`, `MODELO_USADO`, `VERSION_PROMPT`) y la URL de Ollama están fijadas en `MainFrame`.
- La suite agrupa 89 pruebas: 18 de parser, 6 de hallazgos, 15 de informes, 38 de servicio y 12 de hash.
- Las pruebas del servicio usan stubs de `OllamaClient`; no hay integración automatizada contra Ollama real ni pruebas de la interfaz Swing.
- La prueba de enlaces simbólicos se omite automáticamente si el entorno no permite crearlos.
- Las métricas de rendimiento con 25 y 50 archivos se obtuvieron con auditorías reales y están documentadas en el README.
