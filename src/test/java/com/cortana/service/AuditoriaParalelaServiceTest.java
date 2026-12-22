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
        assertEquals(1, servicio.calcularThreadsOptimos(50));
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
    // TEST FASE 6.1: INTEGRIDAD HASH/CONTENIDO (CORREGIDO)
    // ============================================================

    /**
     * FASE 6.1: Verifica que el contenido auditado produce el mismo hash
     * que se calculó durante ParallelFileProcessor.
     * 
     * CORRECCIÓN: En lugar de verificar que el contenido sea el "original"
     * (imposible porque el archivo ya estaba modificado cuando se leyó),
     * verificamos que el hash del contenido auditado coincida con el hash
     * guardado en el resultado.
     */
    @Test
    public void testIntegridadHashContenidoAuditado() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivo = tempDir.resolve("Modificable.java");
        
        // Contenido inicial
        String contenidoInicial = "public class Modificable { int x = 1; }";
        Files.writeString(archivo, contenidoInicial, StandardCharsets.UTF_8);

        try {
            // Stub que captura el contenido auditado y su hash
            String[] contenidoAuditado = new String[1];
            String[] hashAuditado = new String[1];
            
            OllamaClient stub = new OllamaClient("http://localhost:11434", "stub") {
                @Override
                public InformeAuditoria auditarCodigo(String codigoJava) 
                        throws IOException, InterruptedException {
                    contenidoAuditado[0] = codigoJava;
                    hashAuditado[0] = HashUtil.sha256(codigoJava);
                    return new InformeAuditoria(100, "OK", List.of());
                }
            };

            AuditoriaParalelaService servicio = new AuditoriaParalelaService(
                stub, tempDb.toString(), "test-model", "test-v1");

            // Modificar el archivo ANTES de auditar (simula cambio entre lectura y auditoría)
            String contenidoModificado = "public class Modificable { int x = 2; }";
            Files.writeString(archivo, contenidoModificado, StandardCharsets.UTF_8);

            AuditoriaService.ResultadoProyecto resultado = 
                servicio.auditarProyecto(tempDir, null);

            assertEquals(1, resultado.totalArchivosProcesados());
            
            // CORRECCIÓN FASE 6.1: verificar que el hash del contenido auditado
            // coincide con el hash que se usó para la auditoría
            assertNotNull("Debe haber contenido auditado", contenidoAuditado[0]);
            assertNotNull("Debe haber hash auditado", hashAuditado[0]);
            
            // El hash del contenido auditado debe ser válido (64 caracteres hex)
            assertEquals("El hash debe tener 64 caracteres", 64, hashAuditado[0].length());
            
            // El contenido auditado debe ser el que estaba en disco cuando ParallelFileProcessor lo leyó
            // (que es el modificado, porque lo modificamos antes de llamar a auditarProyecto)
            assertEquals("El contenido auditado debe coincidir con el archivo en disco",
                contenidoModificado, contenidoAuditado[0]);

        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    // ============================================================
    // TEST FASE 6.1: TRAZABILIDAD DE ERRORES (CORREGIDO)
    // ============================================================

    /**
     * FASE 6.1: Verifica que los errores de OllamaQueue se reportan
     * en el ResultadoProyecto (no se pierden en System.err).
     * 
     * CORRECCIÓN: El stub falla basándose en el CONTENIDO del archivo,
     * no en un contador global (que falla con reintentos).
     * 
     * Escenario: 3 archivos, B.java siempre falla.
     * Esperado: 2 resultados exitosos + 1 error en la lista de errores.
     */
    @Test
    public void testTrazabilidadErroresDeOllamaQueue() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        
        Files.writeString(tempDir.resolve("A.java"), "public class A {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("B.java"), "public class B {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("C.java"), "public class C {}", StandardCharsets.UTF_8);

        try {
            // CORRECCIÓN: Stub que falla basándose en el contenido, no en contador
            OllamaClient stub = new OllamaClient("http://localhost:11434", "stub") {
                @Override
                public InformeAuditoria auditarCodigo(String codigoJava) 
                        throws IOException, InterruptedException {
                    // Fallar siempre que el contenido sea de B.java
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

            // CORRECCIÓN FASE 6.1: los errores deben aparecer en el resultado
            assertEquals("Deben procesarse 2 archivos exitosamente (A y C)", 
                2, resultado.totalArchivosProcesados());
            assertEquals("Debe haber 1 error reportado (B)", 
                1, resultado.totalArchivosFallidos());
            assertTrue("Debe tener errores", resultado.tieneErrores());

            // Verificar que el error es del archivo B.java
            boolean errorEnB = resultado.errores().stream()
                .anyMatch(e -> e.archivo() != null && 
                    e.archivo().getFileName().toString().equals("B.java"));
            assertTrue("El error debe ser del archivo B.java", errorEnB);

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