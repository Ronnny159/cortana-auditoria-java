package com.cortana.service;

import com.cortana.business.OllamaClient;
import com.cortana.business.OllamaQueue;
import com.cortana.service.AuditoriaService.AuditoriaException;
import com.cortana.util.ParallelFileProcessor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Servicio de auditoría con procesamiento paralelo.
 * 
 * FASE 6: Orquesta FASE 1 (paralelo) + FASE 2 (cola Ollama) + FASE 3 (streaming).
 * 
 * Mantiene compatibilidad con AuditoriaService original.
 */
public class AuditoriaParalelaService {

    private final OllamaClient ollamaClient;
    private final String dbPath;
    private final String modeloUsado;
    private final String versionPrompt;
    private final int numThreads;

    public AuditoriaParalelaService(OllamaClient ollamaClient, String dbPath,
                                    String modeloUsado, String versionPrompt,
                                    int numThreads) {
        if (numThreads < 1) throw new IllegalArgumentException("numThreads debe ser >= 1");
        this.ollamaClient = ollamaClient;
        this.dbPath = dbPath;
        this.modeloUsado = modeloUsado;
        this.versionPrompt = versionPrompt;
        this.numThreads = numThreads;
    }

    // === NUEVO CONSTRUCTOR (4 argumentos) ===
    /**
     * Constructor con número de threads automático.
     * Usa min(4, procesadores disponibles) para no saturar la CPU.
     */
    public AuditoriaParalelaService(OllamaClient ollamaClient, String dbPath,
                                    String modeloUsado, String versionPrompt) {
        this(ollamaClient, dbPath, modeloUsado, versionPrompt,
            Math.min(4, Runtime.getRuntime().availableProcessors()));
    }
    // === Fin nuevo constructor ===

    public AuditoriaParalelaService(OllamaClient ollamaClient) {
        this(ollamaClient, "data/cortana.db",
            "qwen2.5-coder:7b-instruct-q4_K_M", "fase4-v1");
    }

    /**
     * Auditoría completa con paralelismo.
     * 
     * @param directorioProyecto directorio del proyecto Java
     * @param progreso callback para reportar progreso (opcional)
     * @return resultado de la auditoría
     * @throws AuditoriaException si hay error fatal
     */
    public AuditoriaService.ResultadoProyecto auditarProyecto(
            Path directorioProyecto, 
            AuditoriaService.ProgresoAuditoria progreso) 
            throws AuditoriaService.AuditoriaException {
        
        // 1. Descubrir archivos (usa el método existente)
        AuditoriaService servicioBase = new AuditoriaService(ollamaClient, dbPath, modeloUsado, versionPrompt);
        List<Path> archivos = servicioBase.descubrirArchivosJava(directorioProyecto);

        // 2. FASE 1: Procesamiento paralelo (lectura + hash + caché)
        ParallelFileProcessor processor = new ParallelFileProcessor(
            numThreads, dbPath, modeloUsado, versionPrompt);
        
        List<ParallelFileProcessor.ResultadoParalelo> resultadosParalelos;
        try {
            resultadosParalelos = processor.procesarArchivos(archivos);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AuditoriaService.AuditoriaException(
                "Procesamiento paralelo interrumpido",
                AuditoriaService.AuditoriaException.Tipo.INTERRUPCION,
                e);
        }

        // 3. Separar cache-hit de cache-miss
        List<AuditoriaService.ResultadoArchivo> cacheHits = new ArrayList<>();
        List<OllamaQueue.ArchivoPendiente> cacheMiss = new ArrayList<>();
        List<AuditoriaService.ErrorArchivo> errores = new ArrayList<>();

        for (ParallelFileProcessor.ResultadoParalelo r : resultadosParalelos) {
            if (r.error() != null) {
                errores.add(new AuditoriaService.ErrorArchivo(
                    r.archivo(), r.error(), AuditoriaService.AuditoriaException.Tipo.IO));
            } else if (r.cacheHit()) {
                // Cache HIT: reconstruir resultado
                AuditoriaService.ResultadoArchivo resultado = new AuditoriaService.ResultadoArchivo(
                    r.archivo(), r.hash(), null, r.informeCacheado());
                
                // Buscar informeId en BD
                resultado = buscarInformeId(resultado);
                cacheHits.add(resultado);

                // Notificar hallazgos (streaming)
                if (progreso != null) {
                    String nombreArchivo = r.archivo().getFileName().toString();
                    for (com.cortana.modelo.Hallazgo h : r.informeCacheado().hallazgos()) {
                        progreso.onHallazgo(nombreArchivo, h);
                    }
                }
            } else {
                // Cache MISS: añadir a cola de Ollama
                try {
                    String contenido = Files.readString(r.archivo(), java.nio.charset.StandardCharsets.UTF_8);
                    cacheMiss.add(new OllamaQueue.ArchivoPendiente(r.archivo(), r.hash(), contenido));
                } catch (java.io.IOException e) {
                    errores.add(new AuditoriaService.ErrorArchivo(
                        r.archivo(), "No se pudo leer: " + e.getMessage(),
                        AuditoriaService.AuditoriaException.Tipo.IO));
                }
            }
        }

        // 4. FASE 2: Cola optimizada para Ollama
        List<AuditoriaService.ResultadoArchivo> resultadosOllama = new ArrayList<>();
        if (!cacheMiss.isEmpty()) {
            OllamaQueue queue = new OllamaQueue(ollamaClient, dbPath, modeloUsado, versionPrompt);
            try {
                resultadosOllama = queue.procesarCola(cacheMiss, progreso);
            } catch (AuditoriaService.AuditoriaException e) {
                if (e.getTipo() == AuditoriaService.AuditoriaException.Tipo.INTERRUPCION) {
                    throw e;
                }
                errores.add(new AuditoriaService.ErrorArchivo(
                    null, e.getMessage(), e.getTipo()));
            }
        }

        // 5. Combinar resultados
        List<AuditoriaService.ResultadoArchivo> todos = new ArrayList<>();
        todos.addAll(cacheHits);
        todos.addAll(resultadosOllama);

        return new AuditoriaService.ResultadoProyecto(
            directorioProyecto, todos, errores, modeloUsado, versionPrompt);
    }

    /**
     * Busca informeId en BD para cache-hit.
     */
    private AuditoriaService.ResultadoArchivo buscarInformeId(
            AuditoriaService.ResultadoArchivo resultado) {
        
        try (com.cortana.data.DatabaseConnection db = new com.cortana.data.DatabaseConnection(dbPath)) {
            db.inicializarEsquema();
            com.cortana.data.InformeAuditoriaDAO dao = 
                new com.cortana.data.InformeAuditoriaDAO(db.getConnection());
            
            com.cortana.data.InformeAuditoriaDAO.InformeDetalle detalle = 
                dao.buscarPorHashYModelo(resultado.hashCodigo(), modeloUsado, versionPrompt);
            
            if (detalle != null) {
                return new AuditoriaService.ResultadoArchivo(
                    resultado.archivo(),
                    resultado.hashCodigo(),
                    detalle.id(),
                    resultado.informe()
                );
            }
        } catch (Exception e) {
            // Si falla, retornar sin informeId (no crítico)
        }
        
        return resultado;
    }

    public String getModeloUsado() { return modeloUsado; }
    public String getVersionPrompt() { return versionPrompt; }
    public String getDbPath() { return dbPath; }
}