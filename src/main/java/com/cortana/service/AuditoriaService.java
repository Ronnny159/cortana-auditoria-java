package com.cortana.service;

import com.cortana.business.OllamaClient;
import com.cortana.modelo.InformeAuditoria;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Intermediario entre la interfaz gráfica y las capas de negocio/persistencia.
 * 
 * Responsabilidades:
 * - Recibir la ruta de un proyecto Java.
 * - Coordinar el proceso de auditoría (descubrimiento de archivos, análisis con Ollama, persistencia).
 * - Devolver resultados estructurados a la interfaz.
 * 
 * NO depende de Swing. Puede probarse de forma independiente.
 * 
 * Fase 4.3: Contrato definido con decisiones de diseño cerradas.
 * Fase 4.4: Se implementará la lógica real y la integración con OllamaClient/DAOs.
 */
public class AuditoriaService {

        private final OllamaClient ollamaClient;
        private final String dbPath;
        private final String modeloUsado;
        private final String versionPrompt;

        /**
         * Constructor con inyección de dependencias.
         * P2 (CORREGIDO): validación estricta de argumentos obligatorios.
         */
        public AuditoriaService(OllamaClient ollamaClient, String dbPath, 
                            String modeloUsado, String versionPrompt) {
        // Validación primero
        Objects.requireNonNull(ollamaClient, "OllamaClient no puede ser nulo");
        Objects.requireNonNull(dbPath, "dbPath no puede ser nulo");
        Objects.requireNonNull(modeloUsado, "modeloUsado no puede ser nulo");
        Objects.requireNonNull(versionPrompt, "versionPrompt no puede ser nulo");
        
        if (dbPath.isBlank()) {
            throw new IllegalArgumentException("dbPath no puede estar vacío");
        }
        if (modeloUsado.isBlank()) {
            throw new IllegalArgumentException("modeloUsado no puede estar vacío");
        }
        if (versionPrompt.isBlank()) {
            throw new IllegalArgumentException("versionPrompt no puede estar vacío");
        }
        
        // Asignación única
        this.ollamaClient = ollamaClient;
        this.dbPath = dbPath;
        this.modeloUsado = modeloUsado;
        this.versionPrompt = versionPrompt;
    }

    /**
     * Constructor por defecto para producción.
     */
    public AuditoriaService(OllamaClient ollamaClient) {
        this(ollamaClient, "data/cortana.db", 
             "qwen2.5-coder:7b-instruct-q4_K_M", "fase4-v1");
    }

    // ============================================================
    // MODELOS DE RESULTADO
    // ============================================================

    /**
     * Resultado de auditar un único archivo Java.
     * P1 (CORREGIDO): informeId es Integer (nullable) porque se asigna tras guardar en BD.
     */
    public record ResultadoArchivo(
        Path archivo,
        String hashCodigo,
        Integer informeId,
        InformeAuditoria informe
    ) {}

    /**
     * Resultado consolidado de auditar un proyecto completo.
     * P3 (CORREGIDO): listas protegidas con List.copyOf() en el compact constructor.
     */
    public record ResultadoProyecto(
        Path directorio,
        List<ResultadoArchivo> resultados,
        List<ErrorArchivo> errores,
        String modelo,
        String versionPrompt
    ) {
        public ResultadoProyecto {
            resultados = List.copyOf(resultados);
            errores = List.copyOf(errores);
        }

        public int totalArchivosProcesados() {
            return resultados.size();
        }
        public int totalArchivosFallidos() {
            return errores.size();
        }
        public boolean tieneErrores() {
            return !errores.isEmpty();
        }
    }

    /**
     * Registro de un archivo que no pudo auditarse.
     */
    public record ErrorArchivo(
        Path archivo,
        String mensaje
    ) {}

    /**
     * Excepción específica para errores de auditoría.
     */
    public static class AuditoriaException extends Exception {
        public AuditoriaException(String mensaje, Throwable causa) {
            super(mensaje, causa);
        }
        public AuditoriaException(String mensaje) {
            super(mensaje);
        }
    }

    // ============================================================
    // MÉTODOS DEL CONTRATO
    // - descubrirArchivosJava(): ✅ Implementado (Fase 4.4.1)
    // - auditarArchivo(): ⏳ Pendiente (Fase 4.4.2)
    // - guardarInforme(): ⏳ Pendiente (Fase 4.4.3)
    // - auditarProyecto(): ⏳ Pendiente (Fase 4.4.4)
    // ============================================================

   /**
     * Descubre todos los archivos .java en el directorio y sus subdirectorios.
     * 
     * Política de exclusiones:
     * - Se excluyen enlaces simbólicos (para limitar el análisis al contenido real del proyecto).
     * - Se excluyen directorios generados automáticamente: target, build, out, .git, node_modules, .idea, .vscode.
     * - Se excluyen archivos .java generados (ej: target/generated-sources).
     * 
     * Optimización de rendimiento:
     * - Usa Files.walkFileTree() con SKIP_SUBTREE para evitar recorrer directorios excluidos.
     * 
     * @param directorio ruta del proyecto Java
     * @return lista inmutable y ordenada de archivos .java encontrados
     * @throws AuditoriaException si el directorio es nulo, no existe, no es directorio, o no contiene .java
     */
    public List<Path> descubrirArchivosJava(Path directorio) throws AuditoriaException {
        // Validación previa
        if (directorio == null) {
            throw new AuditoriaException("El directorio no puede ser nulo");
        }
        if (!Files.exists(directorio)) {
            throw new AuditoriaException("El directorio no existe: " + directorio);
        }
        if (!Files.isDirectory(directorio)) {
            throw new AuditoriaException("La ruta no es un directorio: " + directorio);
        }

        // Directorios a excluir (generados automáticamente o de control de versiones)
        Set<String> directoriosExcluidos = Set.of(
            "target", "build", "out", ".git", "node_modules", ".idea", ".vscode"
        );

        List<Path> archivosJava = new ArrayList<>();

        try {
            Files.walkFileTree(directorio, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                    // Si el directorio actual (no el raíz) está en la lista de excluidos, saltarlo
                    if (!dir.equals(directorio) && directoriosExcluidos.contains(dir.getFileName().toString())) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    // Excluir enlaces simbólicos
                    if (Files.isSymbolicLink(file)) {
                        return FileVisitResult.CONTINUE;
                    }
                    // Solo archivos .java (case-sensitive)
                    if (file.toString().endsWith(".java")) {
                        archivosJava.add(file);
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) throws IOException {
                    // Si no se puede leer un archivo/directorio (ej: sin permisos), continuar
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new AuditoriaException("No se pudo leer el directorio: " + e.getMessage(), e);
        }

        if (archivosJava.isEmpty()) {
            throw new AuditoriaException("El directorio no contiene archivos Java: " + directorio);
        }

        // Orden determinista + lista inmutable
        Collections.sort(archivosJava);
        return List.copyOf(archivosJava);
    }

    /**
     * Audita un único archivo Java y devuelve el resultado completo.
     * 
     * @param archivoJava ruta del archivo .java
     * @return resultado con hash e informe (informeId será null hasta guardar)
     * @throws AuditoriaException si falla la lectura, el análisis o el parseo
     */
    public ResultadoArchivo auditarArchivo(Path archivoJava) throws AuditoriaException {
        // TODO Fase 4.4:
        // 1. Leer contenido del archivo
        // 2. Calcular hash con HashUtil.sha256()
        // 3. Llamar a OllamaClient.auditarCodigo()
        // 4. Devolver ResultadoArchivo con informeId = null
        throw new UnsupportedOperationException(
            "auditarArchivo() se implementará en Fase 4.4"
        );
    }

    /**
     * Guarda un informe en la base de datos SQLite y actualiza el ResultadoArchivo con el ID.
     * 
     * @param resultado resultado de auditar un archivo (se actualiza con el informeId)
     * @return nuevo ResultadoArchivo con el informeId asignado
     * @throws AuditoriaException si falla la persistencia
     */
    public ResultadoArchivo guardarInforme(ResultadoArchivo resultado) throws AuditoriaException {
        // TODO Fase 4.4:
        // 1. Abrir DatabaseConnection con this.dbPath
        // 2. Llamar a InformeAuditoriaDAO.guardarInforme()
        // 3. Cerrar conexión
        // 4. Devolver nuevo ResultadoArchivo con informeId asignado
        throw new UnsupportedOperationException(
            "guardarInforme() se implementará en Fase 4.4"
        );
    }

    /**
     * Orquesta el proceso completo de auditoría de un proyecto.
     * 
     * Política de fallos:
     * - Si un archivo falla al analizarse o guardarse → registrar en errores y continuar.
     * - Si el directorio no se puede leer → detener todo (AuditoriaException).
     * - Si Ollama está apagado → detectar al principio y detener (evitar cientos de errores idénticos).
     * 
     * @param directorioProyecto ruta del proyecto Java
     * @return resultado consolidado con éxitos y fallos
     * @throws AuditoriaException si falla un paso crítico
     */
    public ResultadoProyecto auditarProyecto(Path directorioProyecto) throws AuditoriaException {
        // TODO Fase 4.4:
        // 1. descubrirArchivosJava(directorioProyecto)
        // 2. Para cada archivo:
        //    a. auditarArchivo() → si falla, añadir a errores y continuar
        //    b. guardarInforme() → si falla, añadir a errores y continuar
        // 3. Devolver ResultadoProyecto consolidado
        throw new UnsupportedOperationException(
            "auditarProyecto() se implementará en Fase 4.4"
        );
    }

    // ============================================================
    // GETTERS DE TRAZABILIDAD
    // ============================================================

    public String getModeloUsado() {
        return modeloUsado;
    }

    public String getVersionPrompt() {
        return versionPrompt;
    }

    public String getDbPath() {
        return dbPath;
    }
}