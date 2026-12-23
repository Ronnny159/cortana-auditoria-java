package com.cortana.service;

import com.cortana.business.OllamaClient;
import com.cortana.business.OllamaQueue;
import com.cortana.util.ParallelFileProcessor;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Servicio de auditoría con procesamiento HÍBRIDO ADAPTATIVO.
 * 
 * FASE 6.1: Elige automáticamente el modo óptimo según el tamaño del proyecto.
 * 
 * CORRECCIÓN REVISOR: Hook entreFasesCallback para tests de integridad.
 */
public class AuditoriaParalelaService {

    private final OllamaClient ollamaClient;
    private final String dbPath;
    private final String modeloUsado;
    private final String versionPrompt;
    
    // CORRECCIÓN REVISOR: Hook para tests (null en producción)
    private Consumer<List<Path>> entreFasesCallback;

    private static final int UMBRAL_PARALELO_AGRESIVO = 20;
    private static final int UMBRAL_PARALELO_SUAVE = 50;
    private static final int THREADS_PARALELO_AGRESIVO = 4;
    private static final int THREADS_PARALELO_SUAVE = 2;
    private static final int THREADS_SECUENCIAL = 1;

    public AuditoriaParalelaService(OllamaClient ollamaClient, String dbPath,
                                     String modeloUsado, String versionPrompt) {
        this.ollamaClient = ollamaClient;
        this.dbPath = dbPath;
        this.modeloUsado = modeloUsado;
        this.versionPrompt = versionPrompt;
    }

    public AuditoriaParalelaService(OllamaClient ollamaClient) {
        this(ollamaClient, "data/cortana.db",
             "qwen2.5-coder:7b-instruct-q4_K_M", "fase4-v1");
    }

    /**
     * CORRECCIÓN REVISOR: Hook para inyectar lógica entre FASE 1 y FASE 2.
     * Solo debe usarse en tests para simular race conditions.
     * 
     * @param callback se ejecuta después de ParallelFileProcessor y antes de OllamaQueue
     *                 Recibe la lista de archivos procesados
     */
    public void setEntreFasesCallback(Consumer<List<Path>> callback) {
        this.entreFasesCallback = callback;
    }

    public int calcularThreadsOptimos(int numArchivos) {
        if (numArchivos < UMBRAL_PARALELO_AGRESIVO) {
            return THREADS_PARALELO_AGRESIVO;
        } else if (numArchivos <= UMBRAL_PARALELO_SUAVE) {
            return THREADS_PARALELO_SUAVE;
        } else {
            return THREADS_SECUENCIAL;
        }
    }

    /**
     * Auditoría completa con modo híbrido adaptativo.
     * 
     * CORRECCIÓN REVISOR: Ejecuta entreFasesCallback entre FASE 1 y FASE 2 (si está definido).
     */
    public AuditoriaService.ResultadoProyecto auditarProyecto(
            Path directorioProyecto, 
            AuditoriaService.ProgresoAuditoria progreso) 
            throws AuditoriaService.AuditoriaException {
        
        // 1. Descubrir archivos
        AuditoriaService servicioBase = new AuditoriaService(
            ollamaClient, dbPath, modeloUsado, versionPrompt);
        List<Path> archivos = servicioBase.descubrirArchivosJava(directorioProyecto);

        // 2. FASE HÍBRIDA: elegir número de threads según tamaño
        int numThreads = calcularThreadsOptimos(archivos.size());
        
        if (progreso != null) {
            String modo = numThreads == THREADS_PARALELO_AGRESIVO ? "PARALELO (4 threads)" :
                          numThreads == THREADS_PARALELO_SUAVE ? "PARALELO SUAVE (2 threads)" :
                          "SECUENCIAL (optimizado para I/O)";
            progreso.onArchivo(0, archivos.size(), 
                String.format("Modo: %s para %d archivos", modo, archivos.size()));
        }

        // 3. FASE 1: Procesamiento (paralelo o secuencial según threads)
        ParallelFileProcessor processor = new ParallelFileProcessor(
            numThreads, dbPath, modeloUsado, versionPrompt);
        
        try {
            processor.inicializarEsquema();
        } catch (SQLException e) {
            throw new AuditoriaService.AuditoriaException(
                "No se pudo inicializar la base de datos: " + e.getMessage(),
                AuditoriaService.AuditoriaException.Tipo.PERSISTENCIA,
                e);
        } catch (IOException e) {
            throw new AuditoriaService.AuditoriaException(
                "No se pudo acceder a la base de datos: " + e.getMessage(),
                AuditoriaService.AuditoriaException.Tipo.PERSISTENCIA,
                e);
        }

        List<ParallelFileProcessor.ResultadoParalelo> resultadosParalelos;
        try {
            resultadosParalelos = processor.procesarArchivos(archivos);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AuditoriaService.AuditoriaException(
                "Procesamiento interrumpido",
                AuditoriaService.AuditoriaException.Tipo.INTERRUPCION,
                e);
        } catch (ParallelFileProcessor.ProcesamientoParaleloException e) {
            throw new AuditoriaService.AuditoriaException(
                "Error en procesamiento paralelo: " + e.getMessage(),
                AuditoriaService.AuditoriaException.Tipo.OTRO,
                e);
        }

        // CORRECCIÓN REVISOR: Hook entre FASE 1 y FASE 2 (solo para tests)
        if (entreFasesCallback != null) {
            entreFasesCallback.accept(archivos);
        }

        // 4. Separar cache-hit de cache-miss
        List<AuditoriaService.ResultadoArchivo> cacheHits = new ArrayList<>();
        List<OllamaQueue.ArchivoPendiente> cacheMiss = new ArrayList<>();
        List<AuditoriaService.ErrorArchivo> errores = new ArrayList<>();

        for (ParallelFileProcessor.ResultadoParalelo r : resultadosParalelos) {
            if (r.error() != null) {
                errores.add(new AuditoriaService.ErrorArchivo(
                    r.archivo(), r.error(), AuditoriaService.AuditoriaException.Tipo.IO));
            } else if (r.cacheHit()) {
                AuditoriaService.ResultadoArchivo resultado = new AuditoriaService.ResultadoArchivo(
                    r.archivo(), r.hash(), r.informeId(), r.informeCacheado());
                cacheHits.add(resultado);

                if (progreso != null) {
                    String nombreArchivo = r.archivo().getFileName().toString();
                    for (com.cortana.modelo.Hallazgo h : r.informeCacheado().hallazgos()) {
                        progreso.onHallazgo(nombreArchivo, h);
                    }
                }
            } else {
                cacheMiss.add(new OllamaQueue.ArchivoPendiente(
                    r.archivo(), r.hash(), r.contenido()));
            }
        }

        // 5. FASE 2: Cola optimizada para Ollama
        List<AuditoriaService.ResultadoArchivo> resultadosOllama = new ArrayList<>();
        if (!cacheMiss.isEmpty()) {
            OllamaQueue queue = new OllamaQueue(ollamaClient, dbPath, modeloUsado, versionPrompt);
            try {
                OllamaQueue.ResultadoCola resultadoCola = queue.procesarCola(cacheMiss, progreso);
                resultadosOllama = resultadoCola.resultados();
                errores.addAll(resultadoCola.errores());
            } catch (AuditoriaService.AuditoriaException e) {
                if (e.getTipo() == AuditoriaService.AuditoriaException.Tipo.INTERRUPCION) {
                    throw e;
                }
                errores.add(new AuditoriaService.ErrorArchivo(
                    null, e.getMessage(), e.getTipo()));
            }
        }

        // 6. Combinar resultados
        List<AuditoriaService.ResultadoArchivo> todos = new ArrayList<>();
        todos.addAll(cacheHits);
        todos.addAll(resultadosOllama);

        return new AuditoriaService.ResultadoProyecto(
            directorioProyecto, todos, errores, modeloUsado, versionPrompt);
    }

    public String getModeloUsado() { return modeloUsado; }
    public String getVersionPrompt() { return versionPrompt; }
    public String getDbPath() { return dbPath; }
}