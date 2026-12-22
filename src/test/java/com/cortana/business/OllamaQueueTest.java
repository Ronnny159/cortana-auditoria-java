package com.cortana.business;

import com.cortana.modelo.Hallazgo;
import com.cortana.modelo.InformeAuditoria;
import com.cortana.service.AuditoriaService;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class OllamaQueueTest {

    // Hashes SHA-256 válidos (64 caracteres hex)
    private static final String HASH_1 = "a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2";
    private static final String HASH_2 = "b1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2";
    private static final String HASH_3 = "c1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2";

    /**
     * Verifica que la cola procesa archivos secuencialmente y retorna
     * ResultadoCola con resultados Y errores (trazabilidad completa).
     */
    @Test
    public void testProcesarColaSecuencialmente() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");

        Path archivo1 = tempDir.resolve("A.java");
        Path archivo2 = tempDir.resolve("B.java");
        Path archivo3 = tempDir.resolve("C.java");
        Files.writeString(archivo1, "public class A {}", StandardCharsets.UTF_8);
        Files.writeString(archivo2, "public class B {}", StandardCharsets.UTF_8);
        Files.writeString(archivo3, "public class C {}", StandardCharsets.UTF_8);

        try {
            AtomicInteger contador = new AtomicInteger(0);
            OllamaClient stub = new OllamaClient("http://localhost:11434", "stub") {
                @Override
                public InformeAuditoria auditarCodigo(String codigoJava)
                        throws IOException, InterruptedException {
                    contador.incrementAndGet();
                    Thread.sleep(100);
                    return new InformeAuditoria(100, "OK", List.of());
                }
            };

            OllamaQueue queue = new OllamaQueue(stub, tempDb.toString(), "test-model", "test-v1");

            List<OllamaQueue.ArchivoPendiente> pendientes = List.of(
                new OllamaQueue.ArchivoPendiente(archivo1, HASH_1, "public class A {}"),
                new OllamaQueue.ArchivoPendiente(archivo2, HASH_2, "public class B {}"),
                new OllamaQueue.ArchivoPendiente(archivo3, HASH_3, "public class C {}")
            );

            // CORRECCIÓN: procesarCola() ahora retorna ResultadoCola
            OllamaQueue.ResultadoCola resultadoCola = queue.procesarCola(pendientes, null);

            // Verificar resultados exitosos
            List<AuditoriaService.ResultadoArchivo> resultados = resultadoCola.resultados();
            assertEquals("Debe procesar 3 archivos exitosamente", 3, resultados.size());
            assertEquals("Ollama debe ser llamado 3 veces", 3, contador.get());

            // Verificar que no hay errores
            assertEquals("No debe haber errores", 0, resultadoCola.errores().size());

            // Verificar que cada resultado tiene informeId válido
            for (int i = 0; i < resultados.size(); i++) {
                AuditoriaService.ResultadoArchivo r = resultados.get(i);
                assertNotNull("Resultado " + i + " debe tener informeId", r.informeId());
                assertTrue("Resultado " + i + " informeId debe ser positivo: " + r.informeId(), 
                    r.informeId() > 0);
            }

            // Verificar que los IDs son únicos
            long idsUnicos = resultados.stream()
                .map(AuditoriaService.ResultadoArchivo::informeId)
                .distinct()
                .count();
            assertEquals("Todos los informeId deben ser únicos", 3, idsUnicos);

        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    /**
     * Verifica que los reintentos funcionan ante HTTP 500 transitorio.
     */
    @Test
    public void testReintentoAnteHTTP500() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivo = tempDir.resolve("Test.java");
        Files.writeString(archivo, "public class Test {}", StandardCharsets.UTF_8);

        try {
            AtomicInteger intentos = new AtomicInteger(0);
            OllamaClient stub = new OllamaClient("http://localhost:11434", "stub") {
                @Override
                public InformeAuditoria auditarCodigo(String codigoJava)
                        throws IOException, InterruptedException {
                    int intento = intentos.incrementAndGet();
                    if (intento == 1) {
                        throw new OllamaConnectionException("HTTP 500 simulado");
                    }
                    return new InformeAuditoria(100, "OK", List.of());
                }
            };

            OllamaQueue queue = new OllamaQueue(stub, tempDb.toString(), "test-model", "test-v1", 2);

            List<OllamaQueue.ArchivoPendiente> pendientes = List.of(
                new OllamaQueue.ArchivoPendiente(archivo, HASH_1, "public class Test {}")
            );

            // CORRECCIÓN: procesarCola() ahora retorna ResultadoCola
            OllamaQueue.ResultadoCola resultadoCola = queue.procesarCola(pendientes, null);

            List<AuditoriaService.ResultadoArchivo> resultados = resultadoCola.resultados();
            assertEquals("Debe haber 1 resultado exitoso", 1, resultados.size());
            assertEquals("Debe haber reintentado (2 intentos totales)", 2, intentos.get());
            
            AuditoriaService.ResultadoArchivo r = resultados.get(0);
            assertNotNull("El resultado debe tener informeId", r.informeId());
            assertTrue("El informeId debe ser positivo", r.informeId() > 0);

            // Verificar que no hay errores (el reintento fue exitoso)
            assertEquals("No debe haber errores tras reintento exitoso", 
                0, resultadoCola.errores().size());

        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    /**
     * FASE 6.1: Verifica que errores individuales se reportan en ResultadoCola.errores()
     * en lugar de perderse en System.err.
     * 
     * Escenario: 3 archivos, el segundo falla permanentemente.
     * Esperado: 2 resultados exitosos + 1 error en la lista.
     */
    @Test
    public void testErroresIndividualesSeReportanEnResultadoCola() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");

        Path archivo1 = tempDir.resolve("A.java");
        Path archivo2 = tempDir.resolve("B.java");
        Path archivo3 = tempDir.resolve("C.java");
        Files.writeString(archivo1, "public class A {}", StandardCharsets.UTF_8);
        Files.writeString(archivo2, "public class B {}", StandardCharsets.UTF_8);
        Files.writeString(archivo3, "public class C {}", StandardCharsets.UTF_8);

        try {
            AtomicInteger contador = new AtomicInteger(0);
            OllamaClient stub = new OllamaClient("http://localhost:11434", "stub") {
                @Override
                public InformeAuditoria auditarCodigo(String codigoJava)
                        throws IOException, InterruptedException {
                    int n = contador.incrementAndGet();
                    // El segundo archivo siempre falla (simula HTTP 500 permanente)
                    if (n == 2) {
                        throw new OllamaConnectionException("HTTP 500 simulado permanente");
                    }
                    return new InformeAuditoria(100, "OK", List.of());
                }
            };

            // maxReintentos = 1 para que el fallo sea inmediato
            OllamaQueue queue = new OllamaQueue(stub, tempDb.toString(), "test-model", "test-v1", 1);

            List<OllamaQueue.ArchivoPendiente> pendientes = List.of(
                new OllamaQueue.ArchivoPendiente(archivo1, HASH_1, "public class A {}"),
                new OllamaQueue.ArchivoPendiente(archivo2, HASH_2, "public class B {}"),
                new OllamaQueue.ArchivoPendiente(archivo3, HASH_3, "public class C {}")
            );

            OllamaQueue.ResultadoCola resultadoCola = queue.procesarCola(pendientes, null);

            // CORRECCIÓN FASE 6.1: verificar trazabilidad completa
            assertEquals("Deben procesarse 2 archivos exitosamente", 
                2, resultadoCola.resultados().size());
            assertEquals("Debe haber 1 error reportado", 
                1, resultadoCola.errores().size());

            // Verificar que el error es del archivo B.java
            AuditoriaService.ErrorArchivo error = resultadoCola.errores().get(0);
            assertNotNull("El error debe tener archivo asociado", error.archivo());
            assertEquals("El error debe ser de B.java", 
                "B.java", error.archivo().getFileName().toString());
            assertEquals("El tipo de error debe ser COMUNICACION",
                AuditoriaService.AuditoriaException.Tipo.COMUNICACION, error.tipo());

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