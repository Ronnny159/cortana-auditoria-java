# Cortana Auditor

**Auditoría de código Java con IA local, sin enviar el código a la nube.**

Cortana Auditor es una aplicación de escritorio en Java 17 que analiza proyectos Java con un modelo de lenguaje ejecutado localmente mediante Ollama. Detecta vulnerabilidades, malas prácticas y problemas de calidad, guarda los informes en SQLite y los presenta en una interfaz Swing con resultados incrementales, historial, caché y cancelación de auditorías.

![Java](https://img.shields.io/badge/Java-17-orange?logo=openjdk&logoColor=white)
![Maven](https://img.shields.io/badge/Maven-3.8%2B-C71A36?logo=apache-maven&logoColor=white)
![SQLite](https://img.shields.io/badge/SQLite-3-003B57?logo=sqlite&logoColor=white)
![Ollama](https://img.shields.io/badge/Ollama-local-black)
![Tests](https://img.shields.io/badge/tests-89%20passing%20%7C%201%20skipped-brightgreen)
![License](https://img.shields.io/badge/license-MIT-green)

## Tabla de contenidos

- [Descripción general](#descripción-general)
- [Características](#características)
- [Arquitectura](#arquitectura)
- [Tecnologías](#tecnologías)
- [Rendimiento y escalabilidad](#rendimiento-y-escalabilidad)
- [Pruebas](#pruebas)
- [Instalación y ejecución](#instalación-y-ejecución)
- [Uso](#uso)
- [Configuración](#configuración)
- [Estructura del proyecto](#estructura-del-proyecto)
- [Roadmap](#roadmap)
- [Limitaciones actuales](#limitaciones-actuales)
- [Documentación](#documentación)
- [Licencia](#licencia)

## Descripción general

Las herramientas comerciales de revisión de código suelen enviar el código fuente a servidores externos. Cortana Auditor propone un flujo **local-first**: el código Java se queda en el equipo del desarrollador, el análisis lo realiza Ollama con el modelo `qwen2.5-coder:7b-instruct-q4_K_M`, y la trazabilidad queda en una base SQLite local.

El proyecto está pensado como una herramienta de escritorio completa, no solo como un wrapper de API:

- **100 % local:** no se consumen APIs externas ni servicios en la nube.
- **Interfaz nativa:** Java Swing, con tablas, paneles de detalle, ventana de historial y ejecución en segundo plano.
- **Resultados mientras se ejecuta:** el progreso por archivo y los hallazgos aparecen en la tabla antes de que termine la auditoría.
- **Cache inteligente:** una segunda auditoría del mismo contenido, modelo y prompt se resuelve con SQLite sin volver a consultar al LLM.
- **Trazabilidad:** cada informe guarda el hash SHA-256 del código auditado, el modelo y la versión del prompt.

### Estado del proyecto

Las fases 1 a 5 están implementadas en el código actual.

| Fase | Estado | Foco |
|------|--------|------|
| 1. Conexión con Ollama | ✅ Terminada | Cliente HTTP, modelo local, timeout y errores tipados. |
| 2. Parseo y validación | ✅ Terminada | Contrato JSON estricto con Gson y normalización de severidades. |
| 3. Persistencia | ✅ Terminada | SQLite, DAOs, transacciones, índices y borrado en cascada. |
| 4. Interfaz gráfica | ✅ Terminada | Swing, `SwingWorker`, tabla de hallazgos, cancelación y clasificación de errores. |
| 5. Consolidación | ✅ Terminada | Caché por hash/modelo/prompt, historial visual, resultados incrementales y optimización de consultas con JOIN. |

## Características

### Auditoría y modelo local

- **Descubrimiento recursivo:** recorre el directorio seleccionado y procesa archivos `.java`, excluyendo `target`, `build`, `out`, `.git`, `node_modules`, `.idea` y `.vscode`. Los nombres deben terminar en `.java` exactamente.
- **IA local con Ollama:** consulta `POST /api/generate` en `http://localhost:11434` con el modelo `qwen2.5-coder:7b-instruct-q4_K_M` y `stream: false`.
- **Prompt reforzado:** exige un JSON con `puntuacion`, `resumen` y `hallazgos`; cada hallazgo debe incluir `severidad`, `linea`, `descripcion` y `recomendacion`. Las severidades permitidas son `CRÍTICO`, `ALTO`, `MEDIO` y `BAJO`.
- **Validación estricta:** se validan campos, tipos, rangos y texto no vacío. Se aceptan alias en inglés y se normaliza `CRITICO` a `CRÍTICO` para mantener un contrato uniforme.
- **Informe estructurado:** puntuación de 0 a 100, resumen general y lista de hallazgos con severidad, línea, descripción y recomendación.
- **Hash SHA-256:** se calcula por archivo para trazabilidad y para la caché.
- **Errores tipados:** comunicación, validación, E/S, interrupción y persistencia. Un fallo puntual se registra y permite continuar; dos fallos de conexión consecutivos detienen la auditoría.

### Experiencia de escritorio

- **Selección de proyecto:** `JFileChooser` o ruta escrita manualmente. El botón **Iniciar auditoría** solo se habilita para un directorio válido.
- **Rutas tolerantes:** las rutas manuscritas se recortan con `trim()` para ignorar espacios accidentales.
- **Ejecución asíncrona:** la auditoría se ejecuta con `SwingWorker` y no bloquea el hilo de eventos de Swing.
- **Cancelación controlada:** el botón **Cancelar** interrumpe el trabajo en curso mediante `SwingWorker.cancel(true)` y restaura el estado de la interfaz.
- **Streaming de resultados:** el estado muestra `Auditando archivo N de M` y la tabla de hallazgos se va llenando con cada hallazgo publicado, junto con un contador en vivo.
- **Panel de detalle:** al seleccionar una fila se muestran archivo, severidad, línea, problema y solución recomendada.
- **Errores clasificados:** el diálogo final agrupa los fallos en comunicación, validación, persistencia y otros.
- **Historial visual:** ventana independiente con filtro por puntuación mínima, detalle completo de cada informe, visualización de hallazgos y eliminación con confirmación.
- **Vacío controlado:** si la base no tiene informes, **Ver historial** queda deshabilitado al abrir la aplicación.

### Persistencia y rendimiento

- **SQLite local:** tablas `informes_auditoria` y `hallazgos`, claves foráneas, restricciones `CHECK` e índices para hash, fecha, informe y severidad.
- **Transacciones atómicas:** cada informe se guarda junto con sus hallazgos en una única transacción con rollback.
- **Caché por huella:** reutiliza un informe existente si coinciden `hash_codigo`, `modelo` y `version_prompt`.
- **Sin duplicados:** si la caché devuelve un informe ya persistido, el servicio no vuelve a insertarlo; además existe una guarda defensiva en `guardarInforme`.
- **Borrado e invalidación:** eliminar un informe desde el historial borra también sus hallazgos por cascada e invalida la caché asociada; la próxima auditoría volverá a consultar a Ollama.
- **Optimización N+1:** las consultas de historial y detalle usan `LEFT JOIN` y agrupan los hallazgos en una sola consulta, en lugar de una consulta por informe.
- **Timeouts:** 10 segundos para la conexión HTTP y 5 minutos por solicitud de análisis.

## Arquitectura

Cortana Auditor separa la interfaz, la orquestación, el acceso al modelo, la persistencia y el modelo de dominio. La interfaz nunca ejecuta el análisis en el hilo de eventos; el servicio puede probarse sin Swing y las pruebas reemplazan a Ollama por stubs.

```mermaid
flowchart LR
    U[Usuario] --> UI[MainFrame / HistorialFrame<br/>Swing]
    UI --> S[AuditoriaService]
    UI --> HDAO[InformeAuditoriaDAO]
    S --> O[OllamaClient]
    S --> H[HashUtil]
    S --> DAO[InformeAuditoriaDAO / HallazgoDAO]
    O --> OLL[(Ollama local<br/>:11434)]
    DAO --> DB[(SQLite<br/>data/cortana.db)]
    HDAO --> DB
```

| Capa | Paquete | Componentes | Responsabilidad |
|------|---------|-------------|-----------------|
| Presentación | `com.cortana.presentation` | `App`, `MainFrame`, `HistorialFrame` | Ventanas, selección de proyecto, ejecución asíncrona, resultados e historial. |
| Servicio | `com.cortana.service` | `AuditoriaService` | Descubrimiento de archivos, caché, orquestación, guardado, progreso y errores. |
| Negocio | `com.cortana.business` | `OllamaClient`, `OllamaResponse`, `OllamaConnectionException`, `OllamaValidationException` | Cliente HTTP de Ollama, prompt y validación del contrato JSON. |
| Persistencia | `com.cortana.data` | `DatabaseConnection`, `InformeAuditoriaDAO`, `HallazgoDAO` | Esquema SQLite, transacciones, consultas con JOIN y borrado. |
| Modelo | `com.cortana.modelo` | `InformeAuditoria`, `Hallazgo` | Records inmutables del dominio. |
| Utilidades | `com.cortana.util` | `HashUtil` | SHA-256 y validación de hashes hexadecimales. |

### Flujo de una auditoría

1. `MainFrame` valida la ruta y lanza `AuditoriaService.auditarProyecto()` dentro de un `SwingWorker`.
2. El servicio descubre y ordena los archivos `.java`.
3. Por cada archivo, lee el contenido en UTF-8, calcula el SHA-256 y consulta la caché por hash, modelo y versión de prompt.
4. Si hay **cache hit**, reutiliza el informe y su ID. Si hay **cache miss**, envía el código a `OllamaClient`.
5. En un **cache miss**, el informe se persiste en SQLite en su propia transacción.
6. El servicio notifica el progreso y cada hallazgo encontrado; `MainFrame` los publica en el hilo de Swing y actualiza la tabla.
7. Al finalizar, la ventana informa el total de archivos, hallazgos y errores. Los errores se clasifican y se muestran en un diálogo.

### Contrato de respuesta del modelo

```json
{
  "puntuacion": 0,
  "resumen": "texto",
  "hallazgos": [
    {
      "severidad": "CRÍTICO",
      "linea": 0,
      "descripcion": "texto",
      "recomendacion": "texto"
    }
  ]
}
```

La respuesta exterior de Ollama se desempaqueta del campo `response`, se limpian los delimitadores markdown si existen y luego se valida el JSON interno. Un incumplimiento del contrato produce un error de validación.

## Tecnologías

| Área | Tecnología | Uso |
|------|------------|-----|
| Lenguaje | Java 17 | Aplicación de escritorio y lógica de dominio. |
| Interfaz | Swing | Ventana principal, historial, tablas, paneles y diálogos. |
| IA local | Ollama + `qwen2.5-coder:7b-instruct-q4_K_M` | Análisis de código y generación del informe JSON. |
| Persistencia | SQLite + `sqlite-jdbc` 3.45.1.0 | Informes, hallazgos, caché e historial. |
| JSON | Gson 2.10.1 | Serialización de peticiones y parseo de respuestas. |
| Build | Maven 3.8+ | Compilación, pruebas y ejecución con `exec-maven-plugin` 3.1.0. |
| Pruebas | JUnit 4.13.2 | 89 pruebas unitarias y de persistencia. |

## Rendimiento y escalabilidad

Las siguientes métricas fueron medidas manualmente en un portátil con **RTX 3050 Laptop de 6 GB** ejecutando Ollama y Cortana Auditor en local.

### Auditorías completas

| Proyecto | Archivos | Tiempo | Hallazgos | Hallazgos/archivo | Caídas de Ollama |
|----------|----------|--------|-----------|-------------------|------------------|
| SabanaLe (personal) | 25 | 7:30 | 70 | 2.8 | 1 (HTTP 500) |
| Spring PetClinic | 50 | 10:40 | 86 | 1.72 | 0 |

### Optimizaciones implementadas

| Mejora | Impacto observado |
|--------|-------------------|
| Caché por hash + modelo + versión de prompt | Segunda auditoría en menos de 10 segundos (98 % más rápida). |
| Resultados incrementales en la interfaz | Primeros hallazgos visibles alrededor de los 2 minutos, frente a los 7 minutos anteriores. |
| JOIN en historial y detalle | 1 consulta en lugar de N+1; alrededor de 99 % menos consultas con 100 informes. |
| Timeout de 5 minutos por archivo | Permite procesar archivos grandes sin abortar prematuramente. |

### Escalabilidad probada

- ✅ 50 archivos auditados sin caídas de Ollama.
- ✅ El historial abre de forma prácticamente inmediata con 50 o más informes.
- ✅ La caché se invalida correctamente al cambiar el código, el modelo o la versión del prompt.
- ⚠️ 200 o más archivos requerirían paralelismo; la estimación actual sin esa optimización es de aproximadamente 43 minutos.

## Pruebas

```bash
mvn clean test
```

**Última ejecución local verificada:** 89 pruebas, 0 fallos, 0 errores y 1 prueba omitida por la limitación de creación de enlaces simbólicos en Windows. El badge de pruebas refleja esa ejecución local; todavía no hay un workflow de CI en el repositorio.

| Clase de prueba | Pruebas | Cobertura principal |
|-----------------|---------|---------------------|
| `OllamaClientParserTest` | 18 | Parseo JSON y validación del contrato. |
| `HallazgoDAOTest` | 6 | Persistencia y recuperación de hallazgos. |
| `InformeAuditoriaDAOTest` | 15 | Informes, transacciones, cascada, caché y JOIN. |
| `AuditoriaServiceTest` | 38 | Descubrimiento, auditoría, caché, streaming e interrupciones. |
| `HashUtilTest` | 12 | SHA-256, consistencia y validación de formato. |

Escenarios críticos cubiertos:

- Cache hit, cache miss e invalidación por cambios de modelo, código o prompt.
- Interrupción durante la ejecución con `CountDownLatch` y restauración del flag del hilo.
- Fallo de persistencia de un archivo sin perder los resultados ya auditados.
- Regresión de duplicación de informes en una segunda auditoría.
- Publicación de hallazgos en orden durante la ejecución.
- Agrupación correcta de hallazgos en consultas con `LEFT JOIN`.
- Eliminación de informes y hallazgos en cascada.

Las pruebas del servicio usan `OllamaClient` con stubs para no depender de un servidor Ollama durante `mvn test`. Las métricas de la sección de rendimiento se obtuvieron con auditorías reales.

## Instalación y ejecución

### Requisitos

- Java 17 o superior.
- Maven 3.8 o superior.
- Ollama instalado y ejecutándose en `localhost:11434`.
- Modelo `qwen2.5-coder:7b-instruct-q4_K_M` descargado.
- SQLite se incluye como dependencia Maven; no hay que instalarlo aparte.
- Entorno con escritorio gráfico para ejecutar Swing. Se recomienda GPU para acelerar el modelo local.

### Clonar e instalar

```bash
git clone https://github.com/Ronnny159/cortana-auditoria-java.git
cd cortana-auditoria-java
```

> Crea la carpeta `data/` en la raíz del proyecto si no existe. Git no versiona directorios vacíos y la base de datos se crea en `data/cortana.db`.

### Preparar Ollama

Inicia Ollama en una terminal:

```bash
ollama serve
```

En otra terminal, y con Ollama ya en ejecución, descarga el modelo:

```bash
ollama pull qwen2.5-coder:7b-instruct-q4_K_M
```

`ollama serve` debe quedar activo mientras se usa Cortana Auditor.

### Compilar, probar y ejecutar

```bash
mvn clean test
mvn clean compile exec:java
```

La aplicación abre la ventana principal. No hay un instalador empaquetado; se ejecuta desde el proyecto Maven.

## Uso

1. Pulsa **Examinar...** y elige un proyecto Java, o escribe su ruta en el campo de texto.
2. Pulsa **Iniciar auditoría**. La barra inferior muestra el archivo en curso (`Auditando archivo N/M`) y el contador de hallazgos se actualiza en vivo.
3. La tabla **Hallazgos** muestra columnas de archivo, severidad, línea y descripción. Selecciona una fila para ver el problema y la solución recomendada en el panel inferior.
4. Si la auditoría tarda, pulsa **Cancelar**; el trabajo en curso se interrumpe y los informes ya guardados se conservan.
5. Al terminar, revisa el resumen de archivos, hallazgos y errores. Si hubo fallos, el diálogo los agrupa por tipo.
6. Pulsa **Ver historial** para abrir la ventana de informes persistidos. Puedes filtrar por puntuación mínima, revisar el detalle completo y eliminar un informe con confirmación.
7. Si reauditas el mismo código con el mismo modelo y prompt, la caché reutiliza el informe y evita una nueva llamada a Ollama.

## Configuración

La configuración actual está fijada en el código; no existe todavía un panel de preferencias en la interfaz.

| Parámetro | Valor actual | Ubicación |
|-----------|--------------|-----------|
| URL de Ollama | `http://localhost:11434` | `MainFrame.iniciarAuditoria()` |
| Modelo | `qwen2.5-coder:7b-instruct-q4_K_M` | `MainFrame.MODELO_USADO` y constructor por defecto de `AuditoriaService` |
| Base de datos | `data/cortana.db` | `MainFrame.DB_PATH` y constructor por defecto de `AuditoriaService` |
| Versión del prompt | `fase4-v1` | `MainFrame.VERSION_PROMPT` y constructor por defecto de `AuditoriaService` |
| Conexión HTTP | 10 segundos de timeout | `OllamaClient` |
| Solicitud de análisis | 5 minutos de timeout | `OllamaClient` |

Cambiar el modelo o la versión del prompt invalida la caché, porque ambos forman parte de la clave de búsqueda.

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
    │   ├── presentation/           # App, MainFrame, HistorialFrame
    │   ├── service/                # AuditoriaService
    │   ├── business/               # OllamaClient, excepciones, OllamaResponse
    │   ├── data/                   # DatabaseConnection, InformeAuditoriaDAO, HallazgoDAO
    │   ├── modelo/                 # InformeAuditoria, Hallazgo
    │   └── util/                   # HashUtil
    └── test/java/com/cortana/
        ├── business/               # OllamaClientParserTest
        ├── data/                   # HallazgoDAOTest, InformeAuditoriaDAOTest
        ├── service/                # AuditoriaServiceTest
        └── util/                   # HashUtilTest
```

## Roadmap

- [ ] Paralelismo de auditorías con `ExecutorService`.
- [ ] Base de datos vectorial para búsqueda semántica de hallazgos.
- [ ] Exportación de informes a PDF y Markdown.
- [ ] Avatar Live2D para interacción visual.
- [ ] Soporte para más lenguajes (Python, JavaScript).
- [ ] Comparación de auditorías del mismo archivo a lo largo del tiempo.

## Limitaciones actuales

- Solo se auditan archivos `.java`; no hay soporte para otros lenguajes.
- La actualización incremental es por archivo y hallazgo, no token a token: Ollama procesa cada archivo con `stream: false` y la interfaz publica los resultados cuando el archivo termina.
- Proyectos con 200 o más archivos necesitan paralelismo para mantener tiempos de respuesta cómodos.
- La configuración de URL, modelo, base de datos y prompt está en el código, no en la interfaz.
- La suite no tiene CI ni una prueba de integración automatizada contra Ollama real; la validación real se realizó manualmente con las métricas documentadas.
- La calidad de los hallazgos depende del modelo local y del hardware disponible.

## Documentación

- [Alcance del MVP](docs/ALCANCE_MVP.md)
- [Arquitectura](docs/ARQUITECTURA.md)
- [Propuesta de investigación](docs/PROPUESTA_INVESTIGACION.md)

## Licencia

Proyecto bajo licencia **MIT**. Consulta [LICENSE](LICENSE).

Desarrollado por [Ronnny159](https://github.com/Ronnny159).
