# Cortana - Auditor de Código Java

Sistema de auditoría de código Java impulsado por IA local (**Ollama**) con interfaz gráfica **Swing** y persistencia **SQLite**. El código fuente se envía únicamente al servidor local de Ollama; la aplicación no consume APIs externas.

## Estado del proyecto

Las fases 1 a 4 están implementadas. La última verificación local de la suite con `mvn test` finalizó sin fallos.

| Fase | Estado | Contenido |
|------|--------|-----------|
| 1. Conexión con Ollama | ✅ Terminada | Cliente HTTP, endpoint `/api/generate`, timeout y manejo de errores de conexión. |
| 2. Parseador de informes | ✅ Terminada | Modelos de informe, parseo de JSON con Gson y validación estricta del contrato. |
| 3. Persistencia SQLite | ✅ Terminada | Esquema normalizado, patrón DAO, transacciones, hash SHA-256 e historial. |
| 4. Interfaz Swing e integración | ✅ Terminada | Selección de directorio, auditoría en segundo plano, tabla de hallazgos y manejo de errores. |

## Características

- **Auditoría local:** el código Java se analiza con el modelo `qwen2.5-coder:7b-instruct-q4_K_M` mediante Ollama en `http://localhost:11434`.
- **Descubrimiento recursivo:** recorre un directorio y procesa los archivos `.java` (extensión en minúsculas), excluyendo `target`, `build`, `out`, `.git`, `node_modules`, `.idea` y `.vscode`.
- **Informes estructurados:** cada informe incluye puntuación (0–100), resumen y hallazgos con severidad, línea, descripción y recomendación.
- **Persistencia:** guarda cada informe y sus hallazgos en SQLite mediante una transacción atómica.
- **Trazabilidad:** calcula un hash SHA-256 del contenido de cada archivo auditado y registra el modelo y la versión del prompt.
- **Interfaz gráfica:** permite seleccionar o escribir la ruta del proyecto, ejecuta la auditoría con `SwingWorker`, muestra los hallazgos en una tabla y presenta los errores agrupados por tipo.
- **Manejo de errores:** distingue fallos de comunicación con Ollama, respuestas que no cumplen el contrato, errores de lectura/escritura e interrupciones; dos fallos de conexión consecutivos detienen la auditoría del proyecto.

## Arquitectura

La aplicación está separada en capas:

| Capa | Paquete | Responsabilidad |
|------|---------|-----------------|
| Presentación | `com.cortana.presentation` | Ventana Swing, selección de proyecto y visualización de resultados. |
| Servicio | `com.cortana.service` | Orquestación de la auditoría, descubrimiento de archivos, validaciones y guardado. |
| Negocio | `com.cortana.business` | Cliente HTTP de Ollama, prompt y validación del JSON de respuesta. |
| Persistencia | `com.cortana.data` | Conexión SQLite, esquema, DAOs y transacciones. |
| Modelo | `com.cortana.modelo` | Records `InformeAuditoria` y `Hallazgo`. |
| Utilidades | `com.cortana.util` | Cálculo y validación de hashes SHA-256. |

La vista previa de la arquitectura y el flujo completo están en [docs/ARQUITECTURA.md](docs/ARQUITECTURA.md).

## Requisitos

- Java 17 o superior
- Maven 3.8 o superior
- Ollama instalado y ejecutándose en el puerto `11434`
- Modelo `qwen2.5-coder:7b-instruct-q4_K_M` descargado localmente
- SQLite se incluye como dependencia Maven (`sqlite-jdbc`); no requiere instalación aparte
- Entorno de escritorio con capacidad para ejecutar Swing
- Se recomienda Windows 10/11 con al menos 16 GB de RAM

## Instalación y ejecución

1. Inicia Ollama y descarga el modelo:

   ```bash
   ollama serve
   ollama pull qwen2.5-coder:7b-instruct-q4_K_M
   ```

2. Compila el proyecto:

   ```bash
   mvn clean compile
   ```

3. Ejecuta la aplicación:

   ```bash
   mvn exec:java
   ```

4. En la ventana de Cortana, selecciona o escribe la ruta de un proyecto Java y pulsa **Iniciar auditoría**.

> La base de datos se crea en `data/cortana.db` al guardar el primer informe. La carpeta `data/` no está versionada por Git; si no existe, créala antes de ejecutar la aplicación.

## Uso

1. Abre la aplicación con `mvn exec:java`.
2. Selecciona el directorio del proyecto con **Examinar...** o escribe su ruta. El botón **Iniciar auditoría** se habilita solo cuando la ruta es un directorio existente.
3. La auditoría se ejecuta en segundo plano. Al finalizar, la tabla muestra una fila por hallazgo con archivo, severidad, línea y descripción.
4. Selecciona un hallazgo para ver su descripción en el panel de detalles.
5. Los errores por archivo se muestran en un cuadro de diálogo agrupados en comunicación, validación y otros.
6. Los informes válidos se guardan automáticamente en SQLite; cada archivo se persiste en su propia transacción.

## Configuración actual

| Parámetro | Valor actual | Ubicación |
|-----------|--------------|-----------|
| URL de Ollama | `http://localhost:11434` | `MainFrame.iniciarAuditoria()` |
| Modelo | `qwen2.5-coder:7b-instruct-q4_K_M` | `MainFrame.MODELO_USADO` y constructor por defecto de `AuditoriaService` |
| Base de datos | `data/cortana.db` | `MainFrame.DB_PATH` y constructor por defecto de `AuditoriaService` |
| Versión del prompt | `fase4-v1` | `MainFrame.VERSION_PROMPT` y constructor por defecto de `AuditoriaService` |
| Timeout de conexión HTTP | 10 segundos | `OllamaClient` |
| Timeout de solicitud a Ollama | 5 minutos | `OllamaClient` |

Las rutas, el modelo y la URL están fijados en el código; todavía no existe un panel de configuración en la interfaz.

## Pruebas

```bash
mvn test
```

La suite contiene **75 pruebas** distribuidas así:

| Clase de prueba | Pruebas |
|-----------------|---------|
| `OllamaClientParserTest` | 18 |
| `HallazgoDAOTest` | 6 |
| `InformeAuditoriaDAOTest` | 9 |
| `AuditoriaServiceTest` | 30 |
| `HashUtilTest` | 12 |

**Última verificación local:** 75 pruebas, 0 fallos, 0 errores y 1 prueba omitida automáticamente (`testAuditarArchivoEnlaceSimbolicoRechazado`, porque el entorno de ejecución no permitió crear enlaces simbólicos). Las pruebas del servicio usan stubs de `OllamaClient`; no realizan una auditoría real contra el modelo.

## Estructura del proyecto

```text
cortana-auditoria-java/
├── pom.xml
├── README.md
├── docs/
│   ├── ALCANCE_MVP.md
│   ├── ARQUITECTURA.md
│   └── PROPUESTA_INVESTIGACION.md
├── data/
│   └── cortana.db                  # generado localmente, ignorado por Git
└── src/
    ├── main/java/com/cortana/
    │   ├── business/               # OllamaClient y excepciones
    │   ├── data/                   # DatabaseConnection y DAOs
    │   ├── modelo/                 # InformeAuditoria y Hallazgo
    │   ├── presentation/           # App y MainFrame
    │   ├── service/                # AuditoriaService
    │   └── util/                   # HashUtil
    └── test/java/com/cortana/      # Pruebas unitarias
```

## Limitaciones conocidas y trabajo futuro

- La auditoría solo soporta archivos `.java`; el soporte multi-lenguaje está planificado para v1.5.
- La interfaz no incluye una vista de historial. El DAO ya permite listar informes y recuperar su detalle, pero no hay consulta por ruta de archivo en la GUI.
- El panel de detalles muestra únicamente la descripción del hallazgo; la recomendación se guarda en la base de datos, pero aún no se despliega en la interfaz. La puntuación y el resumen tampoco se muestran en la tabla.
- El hash SHA-256 se calcula y persiste, pero todavía no se compara con auditorías anteriores para omitir archivos sin cambios.
- El timeout configurado para cada solicitud es de 5 minutos; el requisito original de 60 segundos no está implementado.
- La base de datos vectorial (RAG), el empaquetado Docker, el soporte multi-usuario y el fine-tuning del modelo están planificados para versiones futuras.
- No existe un benchmark automatizado que valide el rendimiento con 10 archivos Java en menos de 10 minutos.

## Caché de auditorías (Fase 5.1)

Cortana reutiliza auditorías anteriores cuando el código no ha cambiado.

**Clave de caché**: hash SHA-256 del contenido + modelo de Ollama + versión del prompt.

**Comportamiento**:
- Primera auditoría: ~7 min para 25 archivos
- Segunda auditoría (sin cambios): < 10 segundos
- Archivo modificado: solo re-audita ese archivo
- Cambio de modelo o prompt: invalida caché, re-audita todo

**Limitación conocida**: al eliminar un informe desde el historial, también se
invalida su entrada de caché. Si vuelves a auditar ese archivo, Cortana
consultará Ollama nuevamente. Esto es intencional: el usuario pidió borrar
el informe, y Cortana respeta esa decisión.

## Historial de auditorías (Fase 5.2)

Desde el botón **"Ver historial"** puedes:
- Consultar todas las auditorías realizadas
- Filtrar por puntuación mínima
- Ver el detalle completo de cada informe (resumen + hallazgos)
- Eliminar informes antiguos

El botón se habilita automáticamente si existen informes previos en la base de datos,
incluso si no has ejecutado ninguna auditoría en la sesión actual.

## Documentación

- [Alcance del MVP](docs/ALCANCE_MVP.md): requisitos funcionales y no funcionales, criterios de éxito y evolución fuera del alcance original.
- [Arquitectura](docs/ARQUITECTURA.md): componentes, capas, contrato de datos, esquema SQLite y flujo de auditoría.
- [Propuesta de investigación](docs/PROPUESTA_INVESTIGACION.md): contexto académico, privacidad y avance del prototipo.

## Licencia

MIT. Consulta [LICENSE](LICENSE).
