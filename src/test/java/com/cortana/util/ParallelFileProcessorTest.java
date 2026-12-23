package com.cortana.util;

import com.cortana.data.DatabaseConnection;
import com.cortana.data.InformeAuditoriaDAO;
import com.cortana.modelo.Hallazgo;
import com.cortana.modelo.InformeAuditoria;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.*;

public class ParallelFileProcessorTest {

    private static final String HASH_1 = "a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2";
    private static final String HASH_2 = "b1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2";

    @Test
    public void testProcesar25ArchivosEnMenosDe3Segundos() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        
        for (int i = 0; i < 25; i++) {
            Files.writeString(tempDir.resolve("Archivo" + i + ".java"),
                "public class Archivo" + i + " {}", StandardCharsets.UTF_8);
        }

        try {
            ParallelFileProcessor processor = new ParallelFileProcessor(
                4, tempDb.toString(), "test-model", "test-v1");
            
            // CORRECCIÓN: inicializar esquema ANTES de procesar
            processor.inicializarEsquema();

            List<Path> archivos = Files.list(tempDir)
                .filter(p -> p.toString().endsWith(".java"))
                .sorted()
                .toList();

            long inicio = System.currentTimeMillis();
            List<ParallelFileProcessor.ResultadoParalelo> resultados = 
                processor.procesarArchivos(archivos);
            long duracion = System.currentTimeMillis() - inicio;

            assertEquals(25, resultados.size());
            assertTrue("Debe procesar 25 archivos en <3 seg, tardó: " + duracion + "ms",
                duracion < 3000);
            
            long cacheMiss = resultados.stream()
                .filter(r -> !r.cacheHit())
                .count();
            assertEquals(25, cacheMiss);

        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    @Test
    public void testCacheHitNoLlamaAOllama() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivo = tempDir.resolve("Test.java");
        Files.writeString(archivo, "public class Test {}", StandardCharsets.UTF_8);

        try {
            // Pre-poblar caché
            try (DatabaseConnection db = new DatabaseConnection(tempDb.toString())) {
                db.inicializarEsquema();
                InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());
                dao.guardarInforme(
                    new InformeAuditoria(100, "OK", List.of()),
                    HashUtil.sha256("public class Test {}"),
                    "test-model", "test-v1");
            }

            ParallelFileProcessor processor = new ParallelFileProcessor(
                4, tempDb.toString(), "test-model", "test-v1");
            
            // CORRECCIÓN: inicializar esquema ANTES de procesar
            processor.inicializarEsquema();

            List<ParallelFileProcessor.ResultadoParalelo> resultados = 
                processor.procesarArchivos(List.of(archivo));

            assertEquals(1, resultados.size());
            assertTrue("Debe ser cache-hit", resultados.get(0).cacheHit());
            assertNotNull(resultados.get(0).informeCacheado());

        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    @Test
    public void testProcesamientoParaleloReal() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        
        for (int i = 0; i < 10; i++) {
            Files.writeString(tempDir.resolve("Archivo" + i + ".java"),
                "public class Archivo" + i + " { int x = " + i + "; }", 
                StandardCharsets.UTF_8);
        }

        try {
            ParallelFileProcessor processor = new ParallelFileProcessor(
                4, tempDb.toString(), "test-model", "test-v1");
            
            // CORRECCIÓN: inicializar esquema ANTES de procesar
            processor.inicializarEsquema();

            List<Path> archivos = Files.list(tempDir)
                .filter(p -> p.toString().endsWith(".java"))
                .sorted()
                .toList();

            List<ParallelFileProcessor.ResultadoParalelo> resultados = 
                processor.procesarArchivos(archivos);

            assertEquals(10, resultados.size());
            
            // Verificar que todos tienen hash calculado
            resultados.forEach(r -> {
                assertNotNull("Hash no debe ser null para " + r.archivo().getFileName(), r.hash());
                assertEquals(64, r.hash().length());
            });

        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    private static void borrarRecursivamente(Path ruta) throws java.io.IOException {
        if (ruta == null || !Files.exists(ruta)) return;
        if (Files.isDirectory(ruta)) {
            try (var stream = Files.walk(ruta)) {
                stream.sorted(java.util.Comparator.reverseOrder())
                    .forEach(p -> {
                        try { Files.deleteIfExists(p); } 
                        catch (java.io.IOException e) { throw new RuntimeException(e); }
                    });
            }
        } else {
            Files.deleteIfExists(ruta);
        }
    }
}