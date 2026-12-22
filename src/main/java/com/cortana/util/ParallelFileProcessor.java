package com.cortana.util;

import com.cortana.data.DatabaseConnection;
import com.cortana.data.InformeAuditoriaDAO;
import com.cortana.modelo.InformeAuditoria;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Procesador paralelo de archivos para auditoría.
 * 
 * FASE 6: Lee archivos, calcula hash y consulta caché en paralelo (4 threads CPU).
 * NO llama a Ollama (eso lo hace OllamaQueue después).
 */
public class ParallelFileProcessor {

    private final int numThreads;
    private final String dbPath;
    private final String modelo;
    private final String versionPrompt;

    public ParallelFileProcessor(int numThreads, String dbPath, 
                                  String modelo, String versionPrompt) {
        if (numThreads < 1) throw new IllegalArgumentException("numThreads debe ser >= 1");
        this.numThreads = numThreads;
        this.dbPath = dbPath;
        this.modelo = modelo;
        this.versionPrompt = versionPrompt;
    }

    /**
     * Procesa lista de archivos en paralelo.
     * 
     * @param archivos lista de archivos .java a procesar
     * @return lista de resultados (cache-hit o cache-miss)
     * @throws InterruptedException si el hilo es interrumpido
     */
    public List<ResultadoParalelo> procesarArchivos(List<Path> archivos) 
            throws InterruptedException {
        
        ExecutorService executor = Executors.newFixedThreadPool(numThreads);
        AtomicInteger contador = new AtomicInteger(0);
        int total = archivos.size();

        try {
            List<Future<ResultadoParalelo>> futures = new ArrayList<>();

            for (Path archivo : archivos) {
                Future<ResultadoParalelo> future = executor.submit(() -> {
                    int actual = contador.incrementAndGet();
                    return procesarArchivoIndividual(archivo, actual, total);
                });
                futures.add(future);
            }

            // Recoger resultados (manteniendo orden)
            List<ResultadoParalelo> resultados = new ArrayList<>();
            for (Future<ResultadoParalelo> future : futures) {
                try {
                    resultados.add(future.get(30, TimeUnit.SECONDS)); // timeout por archivo
                } catch (TimeoutException e) {
                    throw new InterruptedException("Timeout procesando archivo: " + e.getMessage());
                } catch (ExecutionException e) {
                    throw new InterruptedException("Error procesando archivo: " + e.getCause().getMessage());
                }
            }

            return resultados;

        } finally {
            executor.shutdown();
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        }
    }

    /**
     * Procesa un archivo individual: leer → hash → consultar caché.
     */
    private ResultadoParalelo procesarArchivoIndividual(Path archivo, int actual, int total) 
            throws InterruptedException {
        
        try {
            // 1. Leer contenido
            String contenido = Files.readString(archivo, StandardCharsets.UTF_8);
            
            if (contenido.isBlank()) {
                return new ResultadoParalelo(archivo, null, false, null, 
                    "Archivo vacío", actual, total);
            }

            // 2. Calcular hash
            String hash = HashUtil.sha256(contenido);

            // 3. Consultar caché
            try (DatabaseConnection db = new DatabaseConnection(dbPath)) {
                db.inicializarEsquema();
                InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());
                
                InformeAuditoriaDAO.InformeDetalle cache = 
                    dao.buscarPorHashYModelo(hash, modelo, versionPrompt);

                if (cache != null) {
                    // Cache HIT
                    InformeAuditoria informe = new InformeAuditoria(
                        cache.puntuacion(), cache.resumen(), cache.hallazgos()
                    );
                    return new ResultadoParalelo(archivo, hash, true, informe, 
                        null, actual, total);
                } else {
                    // Cache MISS
                    return new ResultadoParalelo(archivo, hash, false, null, 
                        null, actual, total);
                }
            }

        } catch (IOException | SQLException e) {
            return new ResultadoParalelo(archivo, null, false, null, 
                e.getMessage(), actual, total);
        }
    }

    /**
     * Resultado del procesamiento paralelo de un archivo.
     */
    public record ResultadoParalelo(
        Path archivo,
        String hash,
        boolean cacheHit,
        InformeAuditoria informeCacheado,  // null si cache miss
        String error,                      // null si éxito
        int actual,
        int total
    ) {}
}