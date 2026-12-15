package com.cortana.service;

import com.cortana.business.OllamaClient;
import com.cortana.data.DatabaseConnection;
import com.cortana.data.InformeAuditoriaDAO;
import com.cortana.modelo.InformeAuditoria;
import com.cortana.util.HashUtil;

import java.io.IOException;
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

/**
 * Intermediario entre la interfaz gráfica y las capas de negocio/persistencia.
 * 
 * NO depende de Swing. Puede probarse de forma independiente.
 * 
 * Política de enlaces simbólicos:
 * - Se EXCLUYEN los enlaces simbólicos a archivos.
 * - Motivación: limitar el análisis al contenido real del proyecto.
 */
public class AuditoriaService {

    private final OllamaClient ollamaClient;
    private final String dbPath;
    private final String modeloUsado;
    private final String versionPrompt;

    /**
     * Constructor principal con inyección de dependencias y validación.
     */
    public AuditoriaService(OllamaClient ollamaClient, String dbPath,
                            String modeloUsado, String versionPrompt) {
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

    public record ResultadoArchivo(
            Path archivo,
            String hashCodigo,
            Integer informeId,
            InformeAuditoria informe
    ) {}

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

    public record ErrorArchivo(
            Path archivo,
            String mensaje
    ) {}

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
    // - auditarArchivo(): ✅ Implementado (Fase 4.4.2)
    // - guardarInforme(): ✅ Implementado (Fase 4.4.3)
    // - auditarProyecto(): ✅ Implementado (Fase 4.4.4)
    // ============================================================

    public List<Path> descubrirArchivosJava(Path directorio) throws AuditoriaException {
        if (directorio == null) {
            throw new AuditoriaException("El directorio no puede ser nulo");
        }
        if (!Files.exists(directorio)) {
            throw new AuditoriaException("El directorio no existe: " + directorio);
        }
        if (!Files.isDirectory(directorio)) {
            throw new AuditoriaException("La ruta no es un directorio: " + directorio);
        }

        Set<String> directoriosExcluidos = Set.of(
                "target", "build", "out", ".git", "node_modules", ".idea", ".vscode"
        );

        List<Path> archivosJava = new ArrayList<>();

        try {
            Files.walkFileTree(directorio, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (!dir.equals(directorio)
                            && directoriosExcluidos.contains(dir.getFileName().toString())) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (Files.isSymbolicLink(file)) {
                        return FileVisitResult.CONTINUE;
                    }
                    if (file.toString().endsWith(".java")) {
                        archivosJava.add(file);
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) throws IOException {
                    // Abortar ante cualquier fallo de visita.
                    // No podemos garantizar una auditoría completa si hay rutas inaccesibles.
                    throw new IOException("No se pudo acceder a '" + file
                            + "'. La auditoría se detiene para evitar resultados parciales. Causa: "
                            + exc.getMessage(), exc);
                }
            });
        } catch (IOException e) {
            throw new AuditoriaException("No se pudo leer el directorio: " + e.getMessage(), e);
        }

        if (archivosJava.isEmpty()) {
            throw new AuditoriaException("El directorio no contiene archivos Java: " + directorio);
        }

        Collections.sort(archivosJava);
        return List.copyOf(archivosJava);
    }

    public ResultadoArchivo auditarArchivo(Path archivoJava) throws AuditoriaException {
        if (archivoJava == null) {
            throw new AuditoriaException("La ruta del archivo no puede ser nula");
        }
        if (!Files.exists(archivoJava)) {
            throw new AuditoriaException("El archivo no existe: " + archivoJava);
        }
        if (!Files.isRegularFile(archivoJava)) {
            throw new AuditoriaException("La ruta no es un archivo regular: " + archivoJava);
        }
        if (Files.isSymbolicLink(archivoJava)) {
            throw new AuditoriaException("Los enlaces simbólicos no se auditan: " + archivoJava);
        }
        if (!archivoJava.toString().endsWith(".java")) {
            throw new AuditoriaException("El archivo no tiene extensión .java: " + archivoJava);
        }

        String contenido;
        try {
            contenido = Files.readString(archivoJava, java.nio.charset.StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AuditoriaException("No se pudo leer el archivo: " + e.getMessage(), e);
        }

        if (contenido.isBlank()) {
            throw new AuditoriaException("El archivo está vacío: " + archivoJava);
        }

        String hash = HashUtil.sha256(contenido);

        InformeAuditoria informe;
        try {
            informe = ollamaClient.auditarCodigo(contenido);
        } catch (IOException e) {
            throw new AuditoriaException("Error al comunicar con Ollama: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            // CRÍTICO: restaurar el estado de interrupción del hilo
            Thread.currentThread().interrupt();
            throw new AuditoriaException("La auditoría fue interrumpida: " + e.getMessage(), e);
        }

        return new ResultadoArchivo(archivoJava, hash, null, informe);
    }

    public ResultadoArchivo guardarInforme(ResultadoArchivo resultado) throws AuditoriaException {
        if (resultado == null) {
            throw new AuditoriaException("El resultado no puede ser nulo");
        }
        if (resultado.informe() == null) {
            throw new AuditoriaException("El informe del resultado no puede ser nulo");
        }
        if (resultado.hashCodigo() == null || !HashUtil.esHashSha256Valido(resultado.hashCodigo())) {
            throw new AuditoriaException("El hash del resultado no es válido");
        }

        try (DatabaseConnection db = new DatabaseConnection(dbPath)) {
            db.inicializarEsquema();

            InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());
            int informeId = dao.guardarInforme(
                    resultado.informe(),
                    resultado.hashCodigo(),
                    modeloUsado,
                    versionPrompt
            );

            return new ResultadoArchivo(
                    resultado.archivo(),
                    resultado.hashCodigo(),
                    informeId,
                    resultado.informe()
            );

        } catch (java.sql.SQLException e) {
            throw new AuditoriaException("Error al persistir el informe o abrir la base de datos: " + e.getMessage(), e);
        } 
    }

    /**
     * Orquesta el proceso completo de auditoría de un proyecto.
     * 
     * Política de fallos:
     * - Si un archivo individual falla, se registra en errores y se continúa.
     * - Si el directorio no se puede leer, se aborta todo (AuditoriaException).
     * - Si se detecta interrupción del hilo, se aborta inmediatamente y se
     *   restaura el flag de interrupción.
     * - Si se acumulan 2+ errores de conexión con Ollama, se aborta para evitar
     *   repetir intentos inútiles contra un servidor caído.
     */
    public ResultadoProyecto auditarProyecto(Path directorioProyecto) throws AuditoriaException {
        // Paso 1: descubrir archivos (si esto falla, aborta todo)
        List<Path> archivos = descubrirArchivosJava(directorioProyecto);

        List<ResultadoArchivo> resultados = new ArrayList<>();
        List<ErrorArchivo> errores = new ArrayList<>();
        int erroresConexionConsecutivos = 0;

        for (Path archivo : archivos) {
            // Verificar interrupción antes de cada archivo
            if (Thread.currentThread().isInterrupted()) {
                Thread.currentThread().interrupt(); // mantener flag
                throw new AuditoriaException("La auditoría del proyecto fue cancelada por interrupción");
            }

            try {
                // Paso 2: auditar
                ResultadoArchivo resultado = auditarArchivo(archivo);
                // Paso 3: guardar
                resultado = guardarInforme(resultado);
                resultados.add(resultado);
                erroresConexionConsecutivos = 0; // resetear contador en éxito

            } catch (AuditoriaException e) {
                // Detectar interrupción propagada desde auditarArchivo()
                if (Thread.currentThread().isInterrupted()) {
                    Thread.currentThread().interrupt(); // mantener flag
                    throw new AuditoriaException(
                        "La auditoría del proyecto fue cancelada por interrupción", e);
                }

                // Detectar errores de conexión
                if (esErrorDeConexion(e)) {
                    erroresConexionConsecutivos++;
                    if (erroresConexionConsecutivos >= 2) {
                        throw new AuditoriaException(
                            "Ollama no está disponible tras " + erroresConexionConsecutivos 
                            + " intentos. Deteniendo la auditoría. "
                            + "Verifica que el servidor esté ejecutándose.", e);
                    }
                } else {
                    erroresConexionConsecutivos = 0; // resetear si no es error de conexión
                }

                // Registrar el error individual y continuar
                errores.add(new ErrorArchivo(archivo, e.getMessage()));
            }
        }

        return new ResultadoProyecto(directorioProyecto, resultados, errores,
                modeloUsado, versionPrompt);
    }

    /**
     * Detecta si una AuditoriaException corresponde a un fallo de conexión con Ollama.
     */
    private boolean esErrorDeConexion(AuditoriaException e) {
        String mensaje = e.getMessage() == null ? "" : e.getMessage().toLowerCase();
        return mensaje.contains("no se pudo conectar")
                || mensaje.contains("connection refused")
                || mensaje.contains("connectexception");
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