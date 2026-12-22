package com.cortana.service;

import com.cortana.business.OllamaClient;
import com.cortana.business.OllamaQueue;
import com.cortana.util.ParallelFileProcessor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Servicio de auditoría con procesamiento HÍBRIDO ADAPTATIVO.
 * 
 * FASE 6: Elige automáticamente el modo óptimo según el tamaño del proyecto:
 * - < 20 archivos  → Paralelo agresivo (4 threads)
 * - 20-50 archivos → Paralelo suave (2 threads)
 * - > 50 archivos  → Secuencial (1 thread, evita contención de I/O)
 * 
 * Mantiene OllamaQueue siempre (esa sí ayuda en todos los casos).
 */
public class AuditoriaParalelaService {

    private final OllamaClient ollamaClient;
    private final String dbPath;
    private final String modeloUsado;
    private final String versionPrompt;

    // Umbrales basados en pruebas reales (SabanaLe 19 arch, PetClinic 50 arch)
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
     * Calcula el número óptimo de threads según el tamaño del proyecto.
     * 
     * Basado en métricas reales:
     * - 19 archivos: 4 threads → 3:42 (42% más rápido que secuencial)
     * - 50 archivos: 4 threads → 13:44 (28% MÁS LENTO que secuencial)
     * 
     * @param numArchivos cantidad de archivos .java a auditar
     * @return número de threads óptimo
     */
    public int calcularThreadsOptimos(int numArchivos) {
        if (numArchivos < UMBRAL_PARALELO_AGRESIVO) {
            return THREADS_PARALELO_AGRESIVO;
        } else if (numArchivos < UMBRAL_PARALELO_SUAVE) {
            return THREADS_PARALELO_SUAVE;
        } else {
            return THREADS_SECUENCIAL;
        }
    }

    /**
     * Auditoría completa con modo híbrido adaptativo.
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
        
        // 1. Descubrir archivos
        AuditoriaService servicioBase = new AuditoriaService(
            ollamaClient, dbPath, modeloUsado, versionPrompt);
        List<Path> archivos = servicioBase.descubrirArchivosJava(directorioProyecto);

        // 2. FASE HÍBRIDA: elegir número de threads según tamaño
        int numThreads = calcularThreadsOptimos(archivos.size());
        
        // Notificar al usuario el modo elegido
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
        
        List<ParallelFileProcessor.ResultadoParalelo> resultadosParalelos;
        try {
            resultadosParalelos = processor.procesarArchivos(archivos);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AuditoriaService.AuditoriaException(
                "Procesamiento interrumpido",
                AuditoriaService.AuditoriaException.Tipo.INTERRUPCION,
                e);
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
                    r.archivo(), r.hash(), null, r.informeCacheado());
                resultado = buscarInformeId(resultado);
                cacheHits.add(resultado);

                if (progreso != null) {
                    String nombreArchivo = r.archivo().getFileName().toString();
                    for (com.cortana.modelo.Hallazgo h : r.informeCacheado().hallazgos()) {
                        progreso.onHallazgo(nombreArchivo, h);
                    }
                }
            } else {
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

        // 5. FASE 2: Cola optimizada para Ollama (siempre se usa, ayuda en todos los casos)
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

        // 6. Combinar resultados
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
        
        try (com.cortana.data.DatabaseConnection db = 
                new com.cortana.data.DatabaseConnection(dbPath)) {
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