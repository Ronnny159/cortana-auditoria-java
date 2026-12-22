package com.cortana.service;

import com.cortana.business.OllamaClient;
import com.cortana.modelo.Hallazgo;
import com.cortana.modelo.InformeAuditoria;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.*;

public class AuditoriaParalelaServiceTest {

    @Test
    public void testAuditoriaCompleta25Archivos() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        
        for (int i = 0; i < 25; i++) {
            Files.writeString(tempDir.resolve("Archivo" + i + ".java"),
                "public class Archivo" + i + " {}", StandardCharsets.UTF_8);
        }

        try {
            OllamaClient stub = new OllamaClient("http://localhost:11434", "stub") {
                @Override
                public InformeAuditoria auditarCodigo(String codigoJava) 
                        throws IOException, InterruptedException {
                    Thread.sleep(50);
                    return new InformeAuditoria(100, "OK", 
                        List.of(new Hallazgo("BAJO", 1, "Info", "Nada")));
                }
            };

            AuditoriaParalelaService servicio = new AuditoriaParalelaService(
                stub, tempDb.toString(), "test-model", "test-v1");

            long inicio = System.currentTimeMillis();
            AuditoriaService.ResultadoProyecto resultado = 
                servicio.auditarProyecto(tempDir, null);
            long duracion = System.currentTimeMillis() - inicio;

            assertEquals(25, resultado.totalArchivosProcesados());
            assertEquals(0, resultado.totalArchivosFallidos());
            
            // 25 archivos → modo PARALELO SUAVE (2 threads)
            // Umbral tolerante: < 4000ms
            assertTrue("Debe completarse en tiempo razonable: " + duracion + "ms",
                duracion < 4000);

        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    // ============================================================
    // TESTS DEL MODO HÍBRIDO
    // ============================================================

    /**
     * Verifica que proyectos pequeños (< 20 archivos) usen 4 threads.
     */
    @Test
    public void testModoParaleloAgresivoParaProyectosPequenos() {
        AuditoriaParalelaService servicio = new AuditoriaParalelaService(null);
        
        assertEquals("19 archivos debe usar 4 threads", 4, servicio.calcularThreadsOptimos(19));
        assertEquals("1 archivo debe usar 4 threads", 4, servicio.calcularThreadsOptimos(1));
        assertEquals("10 archivos debe usar 4 threads", 4, servicio.calcularThreadsOptimos(10));
    }

    /**
     * Verifica que proyectos medianos (20-50) usen 2 threads.
     */
    @Test
    public void testModoParaleloSuaveParaProyectosMedianos() {
        AuditoriaParalelaService servicio = new AuditoriaParalelaService(null);
        
        assertEquals("20 archivos debe usar 2 threads", 2, servicio.calcularThreadsOptimos(20));
        assertEquals("30 archivos debe usar 2 threads", 2, servicio.calcularThreadsOptimos(30));
        assertEquals("49 archivos debe usar 2 threads", 2, servicio.calcularThreadsOptimos(49));
    }

    /**
     * Verifica que proyectos grandes (> 50) usen 1 thread (secuencial).
     */
    @Test
    public void testModoSecuencialParaProyectosGrandes() {
        AuditoriaParalelaService servicio = new AuditoriaParalelaService(null);
        
        assertEquals("50 archivos debe usar 1 thread", 1, servicio.calcularThreadsOptimos(50));
        assertEquals("100 archivos debe usar 1 thread", 1, servicio.calcularThreadsOptimos(100));
        assertEquals("200 archivos debe usar 1 thread", 1, servicio.calcularThreadsOptimos(200));
    }

    /**
     * Verifica que el modo secuencial no falle con proyectos grandes.
     */
    @Test
    public void testAuditoriaSecuencialParaProyectoGrande() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        
        // 60 archivos (debe activar modo secuencial)
        for (int i = 0; i < 60; i++) {
            Files.writeString(tempDir.resolve("Archivo" + i + ".java"),
                "public class Archivo" + i + " {}", StandardCharsets.UTF_8);
        }

        try {
            OllamaClient stub = new OllamaClient("http://localhost:11434", "stub") {
                @Override
                public InformeAuditoria auditarCodigo(String codigoJava) 
                        throws IOException, InterruptedException {
                    Thread.sleep(10); // Muy rápido para no alargar el test
                    return new InformeAuditoria(100, "OK", List.of());
                }
            };

            AuditoriaParalelaService servicio = new AuditoriaParalelaService(
                stub, tempDb.toString(), "test-model", "test-v1");

            AuditoriaService.ResultadoProyecto resultado = 
                servicio.auditarProyecto(tempDir, null);

            assertEquals(60, resultado.totalArchivosProcesados());
            assertEquals(0, resultado.totalArchivosFallidos());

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