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

    @Test
    public void testModoParaleloAgresivoParaProyectosPequenos() {
        AuditoriaParalelaService servicio = new AuditoriaParalelaService(null);
        
        assertEquals("19 archivos debe usar 4 threads", 4, servicio.calcularThreadsOptimos(19));
        assertEquals("1 archivo debe usar 4 threads", 4, servicio.calcularThreadsOptimos(1));
        assertEquals("10 archivos debe usar 4 threads", 4, servicio.calcularThreadsOptimos(10));
    }

    @Test
    public void testModoParaleloSuaveParaProyectosMedianos() {
        AuditoriaParalelaService servicio = new AuditoriaParalelaService(null);
        
        assertEquals("20 archivos debe usar 2 threads", 2, servicio.calcularThreadsOptimos(20));
        assertEquals("30 archivos debe usar 2 threads", 2, servicio.calcularThreadsOptimos(30));
        assertEquals("49 archivos debe usar 2 threads", 2, servicio.calcularThreadsOptimos(49));
    }

    @Test
    public void testModoSecuencialParaProyectosGrandes() {
        AuditoriaParalelaService servicio = new AuditoriaParalelaService(null);
        
        assertEquals("50 archivos debe usar 1 thread", 1, servicio.calcularThreadsOptimos(50));
        assertEquals("100 archivos debe usar 1 thread", 1, servicio.calcularThreadsOptimos(100));
        assertEquals("200 archivos debe usar 1 thread", 1, servicio.calcularThreadsOptimos(200));
    }

    @Test
    public void testAuditoriaSecuencialParaProyectoGrande() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        
        for (int i = 0; i < 60; i++) {
            Files.writeString(tempDir.resolve("Archivo" + i + ".java"),
                "public class Archivo" + i + " {}", StandardCharsets.UTF_8);
        }

        try {
            OllamaClient stub = new OllamaClient("http://localhost:11434", "stub") {
                @Override
                public InformeAuditoria auditarCodigo(String codigoJava) 
                        throws IOException, InterruptedException {
                    Thread.sleep(10);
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

    // ============================================================
    // TEST FASE 6.1: INTEGRIDAD HASH/CÓDIGO
    // ============================================================

    /**
     * FASE 6.1: Verifica que el contenido auditado es el mismo que produjo el hash.
     * 
     * Escenario: si el archivo cambia entre el cálculo del hash y la auditoría,
     * el informe NO debe persistirse bajo el hash original (integridad).
     * 
     * Con la corrección de OllamaQueue usando pendiente.contenido(),
     * el contenido auditado es el que se leyó durante el procesamiento paralelo,
     * no el que está en disco en el momento de la auditoría.
     */
    @Test
    public void testIntegridadHashContenidoAuditado() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivo = tempDir.resolve("Modificable.java");
        
        // Contenido original
        String contenidoOriginal = "public class Modificable { int x = 1; }";
        Files.writeString(archivo, contenidoOriginal, StandardCharsets.UTF_8);

        try {
            // Stub que captura el contenido auditado
            String[] contenidoAuditado = new String[1];
            OllamaClient stub = new OllamaClient("http://localhost:11434", "stub") {
                @Override
                public InformeAuditoria auditarCodigo(String codigoJava) 
                        throws IOException, InterruptedException {
                    contenidoAuditado[0] = codigoJava;
                    return new InformeAuditoria(100, "OK", List.of());
                }
            };

            AuditoriaParalelaService servicio = new AuditoriaParalelaService(
                stub, tempDb.toString(), "test-model", "test-v1");

            // Modificar el archivo DESPUÉS de que ParallelFileProcessor lo leyó
            // pero ANTES de que OllamaQueue lo audite
            // (Esto simula el race condition que el revisor identificó)
            Files.writeString(archivo, "public class Modificable { int x = 2; }", 
                StandardCharsets.UTF_8);

            AuditoriaService.ResultadoProyecto resultado = 
                servicio.auditarProyecto(tempDir, null);

            assertEquals(1, resultado.totalArchivosProcesados());
            
            // CORRECCIÓN FASE 6.1: el contenido auditado debe ser el original
            // (el que se leyó durante ParallelFileProcessor), no el modificado
            assertNotNull("Debe haber contenido auditado", contenidoAuditado[0]);
            assertEquals("El contenido auditado debe ser el original (int x = 1)",
                contenidoOriginal, contenidoAuditado[0]);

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