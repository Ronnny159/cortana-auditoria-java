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
 * CORRECCIONES FASE 6.1:
 * - ResultadoParalelo incluye contenido (evita re-lectura en AuditoriaParalelaService)
 * - ResultadoParalelo incluye informeId (evita doble consulta SQLite)
 * - Nueva excepción ProcesamientoParaleloException (no confunde timeout con interrupción)
 * 
 * CORRECCIONES REVISOR (post-6.1):
 * - Cancelación explícita de futures pendientes en timeout (no espera 10s)
 * - Inicialización de esquema UNA VEZ antes de lanzar tareas (no por archivo)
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
     * Inicializa el esquema de SQLite UNA SOLA VEZ antes de procesar archivos.
     * 
     * CORRECCIÓN REVISOR: evita que cada thread ejecute CREATE TABLE IF NOT EXISTS
     * en paralelo (contención sobre la BD).
     * 
     * Debe llamarse desde el hilo principal ANTES de procesarArchivos().
     */
    public void inicializarEsquema() throws SQLException, IOException {
        try (DatabaseConnection db = new DatabaseConnection(dbPath)) {
            db.inicializarEsquema();
        }
    }

    public List<ResultadoParalelo> procesarArchivos(List<Path> archivos) 
            throws InterruptedException, ProcesamientoParaleloException {
        
        ExecutorService executor = Executors.newFixedThreadPool(numThreads);
        AtomicInteger contador = new AtomicInteger(0);
        int total = archivos.size();
        boolean huboTimeout = false;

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

            for (int i = 0; i < futures.size(); i++) {
                Future<ResultadoParalelo> future = futures.get(i);
                try {
                    resultados.add(future.get(30, TimeUnit.SECONDS));
                } catch (TimeoutException e) {
                    // CORRECCIÓN REVISOR: cancelar explícitamente la tarea pendiente
                    future.cancel(true);
                    huboTimeout = true;
                    Path archivo = archivos.get(i);
                    errores.add("Timeout procesando " + archivo.getFileName() + 
                        " (30s excedidos). Tarea cancelada.");
                } catch (ExecutionException e) {
                    throw new ProcesamientoParaleloException(
                        "Error procesando archivo: " + e.getCause().getMessage(), e.getCause());
                }
            }

            // Si hubo timeouts, reportarlos como excepción (no silenciar)
            if (huboTimeout) {
                throw new ProcesamientoParaleloException(
                    "Se cancelaron " + errores.size() + " tarea(s) por timeout: " + 
                    String.join("; ", errores), null);
            }

            return resultados;

        } finally {
            // CORRECCIÓN REVISOR: shutdownNow() inmediato, no esperar 10s
            executor.shutdownNow();
            // No usamos awaitTermination porque ya cancelamos los futures con timeout
        }
    }

    /**
     * Procesa un archivo individual: leer → hash → consultar caché.
     * CORRECCIÓN FASE 6.1: conserva el contenido leído para evitar re-lecturas.
     * CORRECCIÓN REVISOR: ya NO llama a inicializarEsquema() (se hace una vez antes).
     */
    private ResultadoParalelo procesarArchivoIndividual(Path archivo, int actual, int total) 
            throws InterruptedException {
        
        try {
            // 1. Leer contenido (UNA SOLA VEZ en todo el flujo)
            String contenido = Files.readString(archivo, StandardCharsets.UTF_8);
            
            if (contenido.isBlank()) {
                return new ResultadoParalelo(archivo, null, false, null, null, null,
                    "Archivo vacío", actual, total);
            }

            // 2. Calcular hash sobre el contenido leído
            String hash = HashUtil.sha256(contenido);

            // 3. Consultar caché (sin inicializar esquema, ya está inicializado)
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