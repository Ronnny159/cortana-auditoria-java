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
 * FASE 6.1: Lee archivos UNA SOLA VEZ, calcula hash, consulta caché
 * y CONSERVA el contenido original para evitar re-lecturas.
 * 
 * CORRECCIONES REVISOR (post-6.1):
 * - Timeout GLOBAL por lote (no por archivo) → evita acumulación de esperas
 * - Cancelación en cascada: si un archivo hace timeout, se cancelan todos los pendientes
 * - Inicialización de esquema UNA VEZ antes de lanzar tareas
 */
public class ParallelFileProcessor {

    private final int numThreads;
    private final String dbPath;
    private final String modelo;
    private final String versionPrompt;
    
    // CORRECCIÓN REVISOR: timeout global por lote (30s total, no por archivo)
    private static final long TIMEOUT_LOTE_MS = 30000;

    public ParallelFileProcessor(int numThreads, String dbPath, 
                                  String modelo, String versionPrompt) {
        if (numThreads < 1) throw new IllegalArgumentException("numThreads debe ser >= 1");
        this.numThreads = numThreads;
        this.dbPath = dbPath;
        this.modelo = modelo;
        this.versionPrompt = versionPrompt;
    }

    public void inicializarEsquema() throws SQLException, IOException {
        try (DatabaseConnection db = new DatabaseConnection(dbPath)) {
            db.inicializarEsquema();
        }
    }

    /**
     * Procesa lista de archivos en paralelo con TIMEOUT GLOBAL.
     * 
     * CORRECCIÓN REVISOR: Si un archivo excede el timeout, se cancelan TODOS
     * los futures pendientes (no se siguen esperando 30s cada uno).
     */
    public List<ResultadoParalelo> procesarArchivos(List<Path> archivos) 
            throws InterruptedException, ProcesamientoParaleloException {
        
        ExecutorService executor = Executors.newFixedThreadPool(numThreads);
        AtomicInteger contador = new AtomicInteger(0);
        int total = archivos.size();
        long inicioLote = System.currentTimeMillis();

        try {
            List<Future<ResultadoParalelo>> futures = new ArrayList<>();

            for (Path archivo : archivos) {
                Future<ResultadoParalelo> future = executor.submit(() -> {
                    int actual = contador.incrementAndGet();
                    return procesarArchivoIndividual(archivo, actual, total);
                });
                futures.add(future);
            }

            List<ResultadoParalelo> resultados = new ArrayList<>();
            List<String> errores = new ArrayList<>();
            boolean huboTimeout = false;

            // CORRECCIÓN REVISOR: timeout global por lote
            for (int i = 0; i < futures.size(); i++) {
                Future<ResultadoParalelo> future = futures.get(i);
                
                // Calcular tiempo restante del lote
                long tiempoTranscurrido = System.currentTimeMillis() - inicioLote;
                long tiempoRestante = TIMEOUT_LOTE_MS - tiempoTranscurrido;
                
                if (tiempoRestante <= 0) {
                    // CORRECCIÓN REVISOR: timeout global excedido, cancelar todos los pendientes
                    future.cancel(true);
                    huboTimeout = true;
                    Path archivo = archivos.get(i);
                    errores.add("Timeout global: " + archivo.getFileName() + " no pudo procesarse");
                    continue;
                }
                
                try {
                    resultados.add(future.get(tiempoRestante, TimeUnit.MILLISECONDS));
                } catch (TimeoutException e) {
                    // CORRECCIÓN REVISOR: cancelar este future y todos los pendientes
                    future.cancel(true);
                    huboTimeout = true;
                    Path archivo = archivos.get(i);
                    errores.add("Timeout en " + archivo.getFileName() + " (" + 
                        tiempoRestante + "ms restantes)");
                    
                    // Cancelar todos los futures pendientes restantes
                    for (int j = i + 1; j < futures.size(); j++) {
                        futures.get(j).cancel(true);
                        Path archivoPendiente = archivos.get(j);
                        errores.add("Cancelado: " + archivoPendiente.getFileName());
                    }
                    break; // Salir del loop, no esperar más
                } catch (ExecutionException e) {
                    throw new ProcesamientoParaleloException(
                        "Error procesando archivo: " + e.getCause().getMessage(), e.getCause());
                }
            }

            if (huboTimeout) {
                throw new ProcesamientoParaleloException(
                    "Timeout global excedido (" + TIMEOUT_LOTE_MS + "ms). " +
                    errores.size() + " archivo(s) afectados: " + 
                    String.join("; ", errores), null);
            }

            return resultados;

        } finally {
            executor.shutdownNow();
        }
    }

    private ResultadoParalelo procesarArchivoIndividual(Path archivo, int actual, int total) 
            throws InterruptedException {
        
        try {
            String contenido = Files.readString(archivo, StandardCharsets.UTF_8);
            
            if (contenido.isBlank()) {
                return new ResultadoParalelo(archivo, null, false, null, null, null,
                    "Archivo vacío", actual, total);
            }

            String hash = HashUtil.sha256(contenido);

            try (DatabaseConnection db = new DatabaseConnection(dbPath)) {
                InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());
                
                InformeAuditoriaDAO.InformeDetalle cache = 
                    dao.buscarPorHashYModelo(hash, modelo, versionPrompt);

                if (cache != null) {
                    InformeAuditoria informe = new InformeAuditoria(
                        cache.puntuacion(), cache.resumen(), cache.hallazgos()
                    );
                    return new ResultadoParalelo(archivo, hash, true, informe, 
                        cache.id(), contenido, null, actual, total);
                } else {
                    return new ResultadoParalelo(archivo, hash, false, null, 
                        null, contenido, null, actual, total);
                }
            }

        } catch (IOException | SQLException e) {
            return new ResultadoParalelo(archivo, null, false, null, null, null,
                e.getMessage(), actual, total);
        }
    }

    public record ResultadoParalelo(
        Path archivo,
        String hash,
        boolean cacheHit,
        InformeAuditoria informeCacheado,
        Integer informeId,
        String contenido,
        String error,
        int actual,
        int total
    ) {}

    public static class ProcesamientoParaleloException extends Exception {
        public ProcesamientoParaleloException(String mensaje, Throwable causa) {
            super(mensaje, causa);
        }
    }
}