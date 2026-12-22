package com.cortana.service;

import com.cortana.business.OllamaClient;
import com.cortana.business.OllamaConnectionException;
import com.cortana.business.OllamaValidationException;
import com.cortana.data.DatabaseConnection;
import com.cortana.data.InformeAuditoriaDAO;
import com.cortana.modelo.Hallazgo;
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

public class AuditoriaService {

    private final OllamaClient ollamaClient;
    private final String dbPath;
    private final String modeloUsado;
    private final String versionPrompt;

    public AuditoriaService(OllamaClient ollamaClient, String dbPath,
                            String modeloUsado, String versionPrompt) {
        Objects.requireNonNull(ollamaClient, "OllamaClient no puede ser nulo");
        Objects.requireNonNull(dbPath, "dbPath no puede ser nulo");
        Objects.requireNonNull(modeloUsado, "modeloUsado no puede ser nulo");
        Objects.requireNonNull(versionPrompt, "versionPrompt no puede ser nulo");

        if (dbPath.isBlank()) throw new IllegalArgumentException("dbPath no puede estar vacío");
        if (modeloUsado.isBlank()) throw new IllegalArgumentException("modeloUsado no puede estar vacío");
        if (versionPrompt.isBlank()) throw new IllegalArgumentException("versionPrompt no puede estar vacío");

        this.ollamaClient = ollamaClient;
        this.dbPath = dbPath;
        this.modeloUsado = modeloUsado;
        this.versionPrompt = versionPrompt;
    }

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

        public int totalArchivosProcesados() { return resultados.size(); }
        public int totalArchivosFallidos() { return errores.size(); }
        public boolean tieneErrores() { return !errores.isEmpty(); }
    }

    public record ErrorArchivo(
            Path archivo,
            String mensaje,
            AuditoriaException.Tipo tipo
    ) {}

    public static class AuditoriaException extends Exception {
        public enum Tipo {
            COMUNICACION,
            VALIDACION,
            IO,
            INTERRUPCION,
            PERSISTENCIA,
            OTRO
        }

        private final Tipo tipo;

        public AuditoriaException(String mensaje, Tipo tipo) {
            super(mensaje);
            this.tipo = tipo;
        }

        public AuditoriaException(String mensaje, Tipo tipo, Throwable causa) {
            super(mensaje, causa);
            this.tipo = tipo;
        }

        public Tipo getTipo() {
            return tipo;
        }
    }

    /**
     * Callback para reportar progreso durante la auditoría de un proyecto.
     * 
     * FASE 5.3: Se añade onHallazgo() como método default para mantener
     * compatibilidad con código existente que solo implementa onArchivo().
     */
    @FunctionalInterface
    public interface ProgresoAuditoria {
        void onArchivo(int actual, int total, String nombreArchivo);

        /**
         * Invocado por cada hallazgo encontrado, en tiempo real.
         * Implementación por defecto vacía para no romper código existente.
         */
        default void onHallazgo(String nombreArchivo, Hallazgo hallazgo) {
            // Implementación por defecto: no hace nada
        }
    }

    // ============================================================
    // MÉTODOS DEL CONTRATO
    // ============================================================

    public List<Path> descubrirArchivosJava(Path directorio) throws AuditoriaException {
        if (directorio == null) {
            throw new AuditoriaException("El directorio no puede ser nulo", AuditoriaException.Tipo.IO);
        }
        if (!Files.exists(directorio)) {
            throw new AuditoriaException("El directorio no existe: " + directorio, AuditoriaException.Tipo.IO);
        }
        if (!Files.isDirectory(directorio)) {
            throw new AuditoriaException("La ruta no es un directorio: " + directorio, AuditoriaException.Tipo.IO);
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
                    throw new IOException("No se pudo acceder a '" + file
                            + "'. La auditoría se detiene para evitar resultados parciales. Causa: "
                            + exc.getMessage(), exc);
                }
            });
        } catch (IOException e) {
            throw new AuditoriaException("No se pudo leer el directorio: " + e.getMessage(),
                    AuditoriaException.Tipo.IO, e);
        }

        if (archivosJava.isEmpty()) {
            throw new AuditoriaException("El directorio no contiene archivos Java: " + directorio,
                    AuditoriaException.Tipo.IO);
        }

        Collections.sort(archivosJava);
        return List.copyOf(archivosJava);
    }

    public ResultadoArchivo auditarArchivo(Path archivoJava) throws AuditoriaException {
        if (archivoJava == null) {
            throw new AuditoriaException("La ruta del archivo no puede ser nula", AuditoriaException.Tipo.IO);
        }
        if (!Files.exists(archivoJava)) {
            throw new AuditoriaException("El archivo no existe: " + archivoJava, AuditoriaException.Tipo.IO);
        }
        if (!Files.isRegularFile(archivoJava)) {
            throw new AuditoriaException("La ruta no es un archivo regular: " + archivoJava, AuditoriaException.Tipo.IO);
        }
        if (Files.isSymbolicLink(archivoJava)) {
            throw new AuditoriaException("Los enlaces simbólicos no se auditan: " + archivoJava, AuditoriaException.Tipo.IO);
        }
        if (!archivoJava.toString().endsWith(".java")) {
            throw new AuditoriaException("El archivo no tiene extensión .java: " + archivoJava, AuditoriaException.Tipo.IO);
        }

        String contenido;
        try {
            contenido = Files.readString(archivoJava, java.nio.charset.StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AuditoriaException("No se pudo leer el archivo: " + e.getMessage(),
                    AuditoriaException.Tipo.IO, e);
        }

        if (contenido.isBlank()) {
            throw new AuditoriaException("El archivo está vacío: " + archivoJava, AuditoriaException.Tipo.IO);
        }

        String hash = HashUtil.sha256(contenido);

        // === BLOQUE 5.1: Consulta de caché ===
        try (DatabaseConnection db = new DatabaseConnection(dbPath)) {
            db.inicializarEsquema();
            InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());

            InformeAuditoriaDAO.InformeDetalle cache = dao.buscarPorHashYModelo(hash, modeloUsado, versionPrompt);

            if (cache != null) {
                InformeAuditoria informeReconstruido = new InformeAuditoria(
                        cache.puntuacion(),
                        cache.resumen(),
                        cache.hallazgos()
                );
                return new ResultadoArchivo(archivoJava, hash, cache.id(), informeReconstruido);
            }
        } catch (java.sql.SQLException e) {
            throw new AuditoriaException("Error al consultar caché: " + e.getMessage(),
                    AuditoriaException.Tipo.PERSISTENCIA, e);
        }
        // === Fin bloque 5.1 ===

        // Cache miss: auditar con Ollama
        InformeAuditoria informe;
        try {
            informe = ollamaClient.auditarCodigo(contenido);
        } catch (OllamaConnectionException e) {
            throw new AuditoriaException(e.getMessage(), AuditoriaException.Tipo.COMUNICACION, e);
        } catch (OllamaValidationException e) {
            throw new AuditoriaException(e.getMessage(), AuditoriaException.Tipo.VALIDACION, e);
        } catch (IOException e) {
            throw new AuditoriaException(e.getMessage(), AuditoriaException.Tipo.IO, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AuditoriaException("La auditoría fue interrumpida",
                    AuditoriaException.Tipo.INTERRUPCION, e);
        }

        return new ResultadoArchivo(archivoJava, hash, null, informe);
    }

    public ResultadoArchivo guardarInforme(ResultadoArchivo resultado) throws AuditoriaException {
        if (resultado == null) {
            throw new AuditoriaException("El resultado no puede ser nulo", AuditoriaException.Tipo.PERSISTENCIA);
        }
        if (resultado.informe() == null) {
            throw new AuditoriaException("El informe del resultado no puede ser nulo", AuditoriaException.Tipo.PERSISTENCIA);
        }
        if (resultado.hashCodigo() == null || !HashUtil.esHashSha256Valido(resultado.hashCodigo())) {
            throw new AuditoriaException("El hash del resultado no es válido", AuditoriaException.Tipo.PERSISTENCIA);
        }

        // === GUARDA DEFENSIVA (Bloque 5.1) ===
        if (resultado.informeId() != null) {
            return resultado;
        }
        // === Fin guarda defensiva ===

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
            throw new AuditoriaException("Error al persistir el informe: " + e.getMessage(),
                    AuditoriaException.Tipo.PERSISTENCIA, e);
        }
    }

    public ResultadoProyecto auditarProyecto(Path directorioProyecto) throws AuditoriaException {
        return auditarProyecto(directorioProyecto, null);
    }

    public ResultadoProyecto auditarProyecto(Path directorioProyecto, ProgresoAuditoria progreso)
            throws AuditoriaException {
        List<Path> archivos = descubrirArchivosJava(directorioProyecto);

        List<ResultadoArchivo> resultados = new ArrayList<>();
        List<ErrorArchivo> errores = new ArrayList<>();
        int erroresConexionConsecutivos = 0;
        int total = archivos.size();
        int actual = 0;

        for (Path archivo : archivos) {
            actual++;

            if (Thread.currentThread().isInterrupted()) {
                Thread.currentThread().interrupt();
                throw new AuditoriaException("La auditoría del proyecto fue cancelada por interrupción",
                        AuditoriaException.Tipo.INTERRUPCION);
            }

            if (progreso != null) {
                progreso.onArchivo(actual, total, archivo.getFileName().toString());
            }

            try {
                ResultadoArchivo resultado = auditarArchivo(archivo);

                if (resultado.informeId() == null) {
                    resultado = guardarInforme(resultado);
                }

                // === FASE 5.3: Notificar hallazgos en tiempo real ===
                if (progreso != null) {
                    String nombreArchivo = archivo.getFileName().toString();
                    for (Hallazgo h : resultado.informe().hallazgos()) {
                        progreso.onHallazgo(nombreArchivo, h);
                    }
                }
                // === Fin fase 5.3 ===

                resultados.add(resultado);
                erroresConexionConsecutivos = 0;

            } catch (AuditoriaException e) {
                if (e.getTipo() == AuditoriaException.Tipo.INTERRUPCION
                        || Thread.currentThread().isInterrupted()) {
                    Thread.currentThread().interrupt();
                    throw new AuditoriaException(
                            "La auditoría del proyecto fue cancelada por interrupción",
                            AuditoriaException.Tipo.INTERRUPCION, e);
                }

                if (e.getTipo() == AuditoriaException.Tipo.COMUNICACION) {
                    erroresConexionConsecutivos++;
                    if (erroresConexionConsecutivos >= 2) {
                        throw new AuditoriaException(
                                "Ollama no está disponible tras " + erroresConexionConsecutivos
                                + " intentos. Deteniendo la auditoría. "
                                + "Verifica que el servidor esté ejecutándose.",
                                AuditoriaException.Tipo.COMUNICACION, e);
                    }
                } else {
                    erroresConexionConsecutivos = 0;
                }

                errores.add(new ErrorArchivo(archivo, e.getMessage(), e.getTipo()));
            }
        }

        return new ResultadoProyecto(directorioProyecto, resultados, errores,
                modeloUsado, versionPrompt);
    }

    public String getModeloUsado() { return modeloUsado; }
    public String getVersionPrompt() { return versionPrompt; }
    public String getDbPath() { return dbPath; }
}