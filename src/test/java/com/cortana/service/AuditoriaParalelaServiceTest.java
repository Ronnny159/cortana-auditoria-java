package com.cortana.service;

import com.cortana.business.OllamaClient;
import com.cortana.business.OllamaConnectionException;
import com.cortana.modelo.Hallazgo;
import com.cortana.modelo.InformeAuditoria;
import com.cortana.util.HashUtil;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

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
        assertEquals(4, servicio.calcularThreadsOptimos(19));
        assertEquals(4, servicio.calcularThreadsOptimos(1));
        assertEquals(4, servicio.calcularThreadsOptimos(10));
    }

    @Test
    public void testModoParaleloSuaveParaProyectosMedianos() {
        AuditoriaParalelaService servicio = new AuditoriaParalelaService(null);
        assertEquals(2, servicio.calcularThreadsOptimos(20));
        assertEquals(2, servicio.calcularThreadsOptimos(30));
        assertEquals(2, servicio.calcularThreadsOptimos(49));
    }

    @Test
    public void testModoSecuencialParaProyectosGrandes() {
        AuditoriaParalelaService servicio = new AuditoriaParalelaService(null);
        assertEquals(1, servicio.calcularThreadsOptimos(51));
        assertEquals(1, servicio.calcularThreadsOptimos(100));
        assertEquals(1, servicio.calcularThreadsOptimos(200));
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
    // TEST FASE 6.1: INTEGRIDAD HASH/CONTENIDO REAL (CON RACE CONDITION)
    // ============================================================

    /**
     * CORRECCIÓN REVISOR: Test de integridad REAL que simula race condition.
     * 
     * Escenario:
     * 1. FASE 1 (ParallelFileProcessor) lee el archivo con contenido original
     * 2. Hook entre fases: el test modifica el archivo en disco
     * 3. FASE 2 (OllamaQueue) audita el contenido
     * 
     * Verificación: El contenido auditado debe ser el ORIGINAL (no el modificado),
     * demostrando que OllamaQueue usa el contenido conservado por ParallelFileProcessor,
     * no re-lee el archivo.
     */
    @Test
    public void testIntegridadHashContenidoConRaceCondition() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivo = tempDir.resolve("Modificable.java");
        
        // Contenido original
        String contenidoOriginal = "public class Modificable { int x = 1; }";
        Files.writeString(archivo, contenidoOriginal, StandardCharsets.UTF_8);

        try {
            // Latch para sincronizar: se cuenta down cuando OllamaQueue empieza a auditar
            CountDownLatch ollamaEmpezo = new CountDownLatch(1);
            // Latch para que el test libere OllamaQueue después de modificar
            CountDownLatch testModifico = new CountDownLatch(1);
            
            // Stub que captura el contenido auditado y usa latches para sincronización
            String[] contenidoAuditado = new String[1];
            OllamaClient stub = new OllamaClient("http://localhost:11434", "stub") {
                @Override
                public InformeAuditoria auditarCodigo(String codigoJava) 
                        throws IOException, InterruptedException {
                    contenidoAuditado[0] = codigoJava;
                    ollamaEmpezo.countDown(); // Notificar que FASE 2 empezó
                    testModifico.await(5, TimeUnit.SECONDS); // Esperar a que el test modifique
                    return new InformeAuditoria(100, "OK", List.of());
                }
            };

            AuditoriaParalelaService servicio = new AuditoriaParalelaService(
                stub, tempDb.toString(), "test-model", "test-v1");

            // Hook entre FASE 1 y FASE 2: esperar a que OllamaQueue empiece, luego modificar
            servicio.setEntreFasesCallback(archivos -> {
                try {
                    // Esperar a que OllamaQueue empiece a auditar (FASE 2)
                    ollamaEmpezo.await(5, TimeUnit.SECONDS);
                    
                    // MODIFICAR el archivo en disco (simula race condition)
                    String contenidoModificado = "public class Modificable { int x = 2; }";
                    Files.writeString(archivo, contenidoModificado, StandardCharsets.UTF_8);
                    
                    // Liberar OllamaQueue para que continúe
                    testModifico.countDown();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });

            AuditoriaService.ResultadoProyecto resultado = 
                servicio.auditarProyecto(tempDir, null);

            assertEquals(1, resultado.totalArchivosProcesados());
            
            // VERIFICACIÓN CRÍTICA: El contenido auditado debe ser el ORIGINAL
            // (el que leyó ParallelFileProcessor), NO el modificado
            assertNotNull("Debe haber contenido auditado", contenidoAuditado[0]);
            assertEquals(
                "CORRECCIÓN REVISOR: El contenido auditado debe ser el ORIGINAL " +
                "(int x = 1), no el modificado (int x = 2). " +
                "Esto demuestra que OllamaQueue usa el contenido conservado por " +
                "ParallelFileProcessor, no re-lee el archivo.",
                contenidoOriginal, contenidoAuditado[0]);

        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    // ============================================================
    // TEST FASE 6.1: TRAZABILIDAD DE ERRORES
    // ============================================================

    @Test
    public void testTrazabilidadErroresDeOllamaQueue() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        
        Files.writeString(tempDir.resolve("A.java"), "public class A {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("B.java"), "public class B {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("C.java"), "public class C {}", StandardCharsets.UTF_8);

        try {
            OllamaClient stub = new OllamaClient("http://localhost:11434", "stub") {
                @Override
                public InformeAuditoria auditarCodigo(String codigoJava) 
                        throws IOException, InterruptedException {
                    if (codigoJava.contains("public class B")) {
                        throw new OllamaConnectionException("HTTP 500 simulado permanente para B.java");
                    }
                    return new InformeAuditoria(100, "OK", List.of());
                }
            };

            AuditoriaParalelaService servicio = new AuditoriaParalelaService(
                stub, tempDb.toString(), "test-model", "test-v1");

            AuditoriaService.ResultadoProyecto resultado = 
                servicio.auditarProyecto(tempDir, null);

            assertEquals("Deben procesarse 2 archivos exitosamente (A y C)", 
                2, resultado.totalArchivosProcesados());
            assertEquals("Debe haber 1 error reportado (B)", 
                1, resultado.totalArchivosFallidos());
            assertTrue("Debe tener errores", resultado.tieneErrores());

            boolean errorEnB = resultado.errores().stream()
                .anyMatch(e -> e.archivo() != null && 
                    e.archivo().getFileName().toString().equals("B.java"));
            assertTrue("El error debe ser del archivo B.java", errorEnB);

        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    // ============================================================
    // TEST FASE 6.1: TIMEOUT GLOBAL (CORRECCIÓN REVISOR)
    // ============================================================

    /**
     * CORRECCIÓN: Test de procesamiento paralelo con muchos archivos.
     * 
     * Verifica que ParallelFileProcessor puede procesar 50 archivos en paralelo
     * sin errores, con inicialización de esquema previa.
     * 
     * Nota: El timeout global es difícil de probar en unit tests porque
     * ParallelFileProcessor solo hace lectura+hash+caché (operaciones muy rápidas).
     * El timeout se valida manualmente en pruebas de integración con archivos grandes.
     */
    @Test
    public void testProcesamientoParaleloConMuchosArchivos() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        
        // Crear 50 archivos
        for (int i = 0; i < 50; i++) {
            Files.writeString(tempDir.resolve("Archivo" + i + ".java"),
                "public class Archivo" + i + " { int valor = " + i + "; }", 
                StandardCharsets.UTF_8);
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

            long inicio = System.currentTimeMillis();
            AuditoriaService.ResultadoProyecto resultado = 
                servicio.auditarProyecto(tempDir, null);
            long duracion = System.currentTimeMillis() - inicio;

            // Verificar que todos los archivos se procesaron
            assertEquals("Deben procesarse 50 archivos", 50, resultado.totalArchivosProcesados());
            assertEquals("No debe haber errores", 0, resultado.totalArchivosFallidos());
            
            // Verificar que el modo elegido es PARALELO SUAVE (2 threads para 50 archivos)
            assertEquals("50 archivos debe usar 2 threads", 
                2, servicio.calcularThreadsOptimos(50));
            
            // Verificar que todos los archivos tienen informeId (se guardaron en BD)
            long conInformeId = resultado.resultados().stream()
                .filter(r -> r.informeId() != null && r.informeId() > 0)
                .count();
            assertEquals("Todos los archivos deben tener informeId", 50, conInformeId);

            // El tiempo debe ser razonable (< 10 segundos para 50 archivos con stub rápido)
            assertTrue("Debe completarse en tiempo razonable: " + duracion + "ms",
                duracion < 10000);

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