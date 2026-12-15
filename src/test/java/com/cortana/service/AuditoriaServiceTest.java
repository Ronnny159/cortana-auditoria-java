package com.cortana.service;

import com.cortana.business.OllamaClient;
import com.cortana.data.DatabaseConnection;
import com.cortana.modelo.Hallazgo;
import com.cortana.modelo.InformeAuditoria;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public class AuditoriaServiceTest {

    private final OllamaClient clienteDummy = new OllamaClient("http://localhost:11434", "test-model");

    // ============================================================
    // STUBS
    // ============================================================

    private static class OllamaClientStub extends OllamaClient {
        private final InformeAuditoria informeFijo;
        private int vecesLlamado = 0;

        public OllamaClientStub(InformeAuditoria informeFijo) {
            super("http://localhost:11434", "stub-model");
            this.informeFijo = informeFijo;
        }

        @Override
        public InformeAuditoria auditarCodigo(String codigoJava)
                throws IOException, InterruptedException {
            vecesLlamado++;
            return informeFijo;
        }

        public int getVecesLlamado() {
            return vecesLlamado;
        }
    }

    private static class OllamaClientStubInterrumpido extends OllamaClient {
        public OllamaClientStubInterrumpido() {
            super("http://localhost:11434", "stub-interrumpido");
        }

        @Override
        public InformeAuditoria auditarCodigo(String codigoJava)
                throws IOException, InterruptedException {
            Thread.sleep(5000);
            return new InformeAuditoria(100, "OK", List.of());
        }
    }

    /**
     * Stub que usa CountDownLatch para sincronizar la interrupción desde el test.
     * - startLatch: el stub espera a que el test le dé permiso para empezar.
     * - workingLatch: el test espera a confirmar que el stub está trabajando.
     */
    private static class OllamaClientStubSincronizado extends OllamaClient {
        private final CountDownLatch startLatch;
        private final CountDownLatch workingLatch;
        private final InformeAuditoria informeFijo;

        public OllamaClientStubSincronizado(CountDownLatch startLatch,
                                            CountDownLatch workingLatch,
                                            InformeAuditoria informeFijo) {
            super("http://localhost:11434", "stub-sincronizado");
            this.startLatch = startLatch;
            this.workingLatch = workingLatch;
            this.informeFijo = informeFijo;
        }

        @Override
        public InformeAuditoria auditarCodigo(String codigoJava)
                throws IOException, InterruptedException {
            // Señalar al test que ya estamos trabajando
            workingLatch.countDown();
            // Esperar a que el test nos dé permiso (o nos interrumpa)
            startLatch.await(10, TimeUnit.SECONDS);
            // Simular trabajo largo
            Thread.sleep(30000);
            return informeFijo;
        }
    }

    private static class OllamaClientStubConFallos extends OllamaClient {
        private final Set<String> archivosFallidos;
        private final String mensajeError;

        public OllamaClientStubConFallos(Set<String> archivosFallidos, String mensajeError) {
            super("http://localhost:11434", "stub-fallos");
            this.archivosFallidos = archivosFallidos;
            this.mensajeError = mensajeError;
        }

        @Override
        public InformeAuditoria auditarCodigo(String codigoJava)
                throws IOException, InterruptedException {
            for (String archivo : archivosFallidos) {
                if (codigoJava.contains(archivo)) {
                    throw new IOException(mensajeError);
                }
            }
            return new InformeAuditoria(100, "OK", List.of());
        }
    }

    private static class OllamaClientStubSinConexion extends OllamaClient {
        public OllamaClientStubSinConexion() {
            super("http://localhost:11434", "stub-sin-conexion");
        }

        @Override
        public InformeAuditoria auditarCodigo(String codigoJava)
                throws IOException, InterruptedException {
            throw new IOException("No se pudo conectar con Ollama en http://localhost:11434");
        }
    }

    // ============================================================
    // HELPERS
    // ============================================================

    private static void borrarRecursivamente(Path ruta) throws IOException {
        if (ruta == null || !Files.exists(ruta)) {
            return;
        }
        if (Files.isDirectory(ruta)) {
            try (Stream<Path> stream = Files.walk(ruta)) {
                stream.sorted(java.util.Comparator.reverseOrder())
                        .forEach(p -> {
                            try {
                                Files.deleteIfExists(p);
                            } catch (IOException e) {
                                throw new RuntimeException("No se pudo borrar " + p + ": " + e.getMessage(), e);
                            }
                        });
            }
        } else {
            Files.deleteIfExists(ruta);
        }
    }

    // ============================================================
    // TESTS DE descubrirArchivosJava()
    // ============================================================

    @Test
    public void testDescubrirArchivosJavaEnDirectorioValido() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoJava = tempDir.resolve("Test.java");
        Files.writeString(archivoJava, "public class Test {}", StandardCharsets.UTF_8);

        try {
            AuditoriaService service = new AuditoriaService(clienteDummy);
            List<Path> resultados = service.descubrirArchivosJava(tempDir);
            assertEquals(1, resultados.size());
            assertEquals(archivoJava, resultados.get(0));
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    @Test(expected = AuditoriaService.AuditoriaException.class)
    public void testDirectorioSinArchivosJavaLanzaExcepcion() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-vacio-");
        try {
            AuditoriaService service = new AuditoriaService(clienteDummy);
            service.descubrirArchivosJava(tempDir);
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    @Test(expected = AuditoriaService.AuditoriaException.class)
    public void testDirectorioInexistenteLanzaExcepcion() throws Exception {
        AuditoriaService service = new AuditoriaService(clienteDummy);
        service.descubrirArchivosJava(Path.of("/ruta/que/no/existe/cortana-test"));
    }

    @Test(expected = AuditoriaService.AuditoriaException.class)
    public void testRutaQueEsArchivoLanzaExcepcion() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivo = tempDir.resolve("Test.java");
        Files.writeString(archivo, "public class Test {}", StandardCharsets.UTF_8);
        try {
            AuditoriaService service = new AuditoriaService(clienteDummy);
            service.descubrirArchivosJava(archivo);
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    @Test
    public void testArchivosJavaEnSubdirectorios() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path subDir = tempDir.resolve("src/main/java");
        Files.createDirectories(subDir);
        Path archivo1 = subDir.resolve("App.java");
        Path archivo2 = subDir.resolve("Modelo.java");
        Files.writeString(archivo1, "public class App {}", StandardCharsets.UTF_8);
        Files.writeString(archivo2, "public class Modelo {}", StandardCharsets.UTF_8);

        try {
            AuditoriaService service = new AuditoriaService(clienteDummy);
            List<Path> resultados = service.descubrirArchivosJava(tempDir);
            assertEquals(2, resultados.size());
            assertTrue(resultados.get(0).toString().endsWith("App.java"));
            assertTrue(resultados.get(1).toString().endsWith("Modelo.java"));
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    @Test
    public void testArchivosNoJavaSonIgnorados() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Files.writeString(tempDir.resolve("Test.java"), "public class Test {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("nota.txt"), "texto", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("script.py"), "print(1)", StandardCharsets.UTF_8);

        try {
            AuditoriaService service = new AuditoriaService(clienteDummy);
            List<Path> resultados = service.descubrirArchivosJava(tempDir);
            assertEquals(1, resultados.size());
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    @Test
    public void testDirectoriosExcluidosNoSeRecorren() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path targetDir = tempDir.resolve("target/generated-sources");
        Path gitDir = tempDir.resolve(".git/objects");
        Path srcDir = tempDir.resolve("src/main/java");
        Files.createDirectories(targetDir);
        Files.createDirectories(gitDir);
        Files.createDirectories(srcDir);
        Files.writeString(targetDir.resolve("Generado.java"), "public class Generado {}", StandardCharsets.UTF_8);
        Files.writeString(gitDir.resolve("Hook.java"), "public class Hook {}", StandardCharsets.UTF_8);
        Path archivoReal = srcDir.resolve("App.java");
        Files.writeString(archivoReal, "public class App {}", StandardCharsets.UTF_8);

        try {
            AuditoriaService service = new AuditoriaService(clienteDummy);
            List<Path> resultados = service.descubrirArchivosJava(tempDir);
            assertEquals(1, resultados.size());
            assertEquals(archivoReal, resultados.get(0));
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    @Test
    public void testOrdenDeterminista() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Files.writeString(tempDir.resolve("C.java"), "public class C {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("A.java"), "public class A {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("B.java"), "public class B {}", StandardCharsets.UTF_8);

        try {
            AuditoriaService service = new AuditoriaService(clienteDummy);
            List<Path> resultados = service.descubrirArchivosJava(tempDir);
            assertEquals(3, resultados.size());
            assertTrue(resultados.get(0).toString().endsWith("A.java"));
            assertTrue(resultados.get(1).toString().endsWith("B.java"));
            assertTrue(resultados.get(2).toString().endsWith("C.java"));
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    @Test(expected = UnsupportedOperationException.class)
    public void testListaDevueltaEsInmutable() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Files.writeString(tempDir.resolve("Test.java"), "public class Test {}", StandardCharsets.UTF_8);
        try {
            AuditoriaService service = new AuditoriaService(clienteDummy);
            List<Path> resultados = service.descubrirArchivosJava(tempDir);
            resultados.add(Path.of("otro.java"));
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    @Test
    public void testExtensionMayusculasNoSeIncluye() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoJava = tempDir.resolve("Test.java");
        Files.writeString(archivoJava, "public class Test {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("Otro.JAVA"), "public class Otro {}", StandardCharsets.UTF_8);

        try {
            AuditoriaService service = new AuditoriaService(clienteDummy);
            List<Path> resultados = service.descubrirArchivosJava(tempDir);
            assertEquals(1, resultados.size());
            assertEquals(archivoJava, resultados.get(0));
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    // ============================================================
    // TESTS DE auditarArchivo()
    // ============================================================

    @Test
    public void testAuditarArchivoValido() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoJava = tempDir.resolve("UsuarioDAO.java");
        Files.writeString(archivoJava, "import java.sql.*;\npublic class UsuarioDAO {}", StandardCharsets.UTF_8);

        try {
            InformeAuditoria informeFijo = new InformeAuditoria(
                    25, "Código con vulnerabilidad SQL Injection",
                    List.of(new Hallazgo("CRÍTICO", 4, "Inyección SQL", "Usar PreparedStatement")));
            OllamaClientStub stub = new OllamaClientStub(informeFijo);
            AuditoriaService service = new AuditoriaService(stub);

            AuditoriaService.ResultadoArchivo resultado = service.auditarArchivo(archivoJava);

            assertEquals(archivoJava, resultado.archivo());
            assertNotNull(resultado.hashCodigo());
            assertEquals(64, resultado.hashCodigo().length());
            assertNull("El informeId debe ser null antes de guardar", resultado.informeId());
            assertEquals(25, resultado.informe().puntuacion());
            assertEquals(1, stub.getVecesLlamado());
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    @Test
    public void testHashConsistente() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoJava = tempDir.resolve("Test.java");
        Files.writeString(archivoJava, "public class Test {}", StandardCharsets.UTF_8);

        try {
            OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(100, "OK", List.of()));
            AuditoriaService service = new AuditoriaService(stub);
            assertEquals(service.auditarArchivo(archivoJava).hashCodigo(),
                    service.auditarArchivo(archivoJava).hashCodigo());
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    @Test(expected = AuditoriaService.AuditoriaException.class)
    public void testAuditarArchivoInexistente() throws Exception {
        OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(100, "OK", List.of()));
        new AuditoriaService(stub).auditarArchivo(Path.of("/ruta/inexistente/Test.java"));
    }

    @Test(expected = AuditoriaService.AuditoriaException.class)
    public void testAuditarArchivoNoJava() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoTxt = tempDir.resolve("nota.txt");
        Files.writeString(archivoTxt, "Esto no es Java", StandardCharsets.UTF_8);
        try {
            OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(100, "OK", List.of()));
            new AuditoriaService(stub).auditarArchivo(archivoTxt);
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    @Test(expected = AuditoriaService.AuditoriaException.class)
    public void testAuditarArchivoVacio() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoJava = tempDir.resolve("Vacio.java");
        Files.writeString(archivoJava, "", StandardCharsets.UTF_8);
        try {
            OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(100, "OK", List.of()));
            new AuditoriaService(stub).auditarArchivo(archivoJava);
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    @Test(expected = AuditoriaService.AuditoriaException.class)
    public void testAuditarArchivoNulo() throws Exception {
        OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(100, "OK", List.of()));
        new AuditoriaService(stub).auditarArchivo(null);
    }

    @Test
    public void testAuditarArchivoEnlaceSimbolicoRechazado() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoReal = tempDir.resolve("Real.java");
        Files.writeString(archivoReal, "public class Real {}", StandardCharsets.UTF_8);

        Path enlace = tempDir.resolve("Enlace.java");
        boolean symlinkCreado = false;

        try {
            try {
                Files.createSymbolicLink(enlace, archivoReal);
                symlinkCreado = true;
            } catch (UnsupportedOperationException | IOException e) {
                assumeTrue("Enlaces simbólicos no disponibles en este entorno: " + e.getMessage(), false);
            }

            assumeTrue("El symlink no pudo crearse", symlinkCreado);

            OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(100, "OK", List.of()));
            new AuditoriaService(stub).auditarArchivo(enlace);
            fail("Debería haber lanzado AuditoriaException al auditar un enlace simbólico");
        } catch (AuditoriaService.AuditoriaException e) {
            // Éxito
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    @Test
    public void testInterrupcionRestauraFlagDelHilo() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoJava = tempDir.resolve("Test.java");
        Files.writeString(archivoJava, "public class Test {}", StandardCharsets.UTF_8);

        try {
            Thread.currentThread().interrupt();
            assertTrue(Thread.currentThread().isInterrupted());

            OllamaClientStubInterrumpido stub = new OllamaClientStubInterrumpido();
            AuditoriaService service = new AuditoriaService(stub);

            try {
                service.auditarArchivo(archivoJava);
                fail("Debería haber lanzado AuditoriaException por interrupción");
            } catch (AuditoriaService.AuditoriaException e) {
                assertTrue(e.getMessage().toLowerCase().contains("interrump"));
            }

            assertTrue("El servicio debe restaurar el flag de interrupción",
                    Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
            borrarRecursivamente(tempDir);
        }
    }

    // ============================================================
    // TESTS DE guardarInforme()
    // ============================================================

    @Test
    public void testGuardarInformeValido() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoJava = tempDir.resolve("Test.java");
        Files.writeString(archivoJava, "public class Test {}", StandardCharsets.UTF_8);

        try {
            OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(
                    75, "Código aceptable",
                    List.of(new Hallazgo("MEDIO", 5, "Variable sin usar", "Eliminarla"))));
            AuditoriaService service = new AuditoriaService(stub, tempDb.toString(), "test-model", "test-v1");

            AuditoriaService.ResultadoArchivo resultado = service.auditarArchivo(archivoJava);
            assertNull(resultado.informeId());

            AuditoriaService.ResultadoArchivo guardado = service.guardarInforme(resultado);

            assertNotNull(guardado.informeId());
            assertTrue(guardado.informeId() > 0);
            assertEquals(resultado.archivo(), guardado.archivo());
            assertEquals(resultado.hashCodigo(), guardado.hashCodigo());
            assertEquals(resultado.informe().puntuacion(), guardado.informe().puntuacion());
        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    @Test
    public void testGuardarDosInformesGeneraIdsDiferentes() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Files.writeString(tempDir.resolve("Uno.java"), "public class Uno {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("Dos.java"), "public class Dos {}", StandardCharsets.UTF_8);

        try {
            OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(100, "OK", List.of()));
            AuditoriaService service = new AuditoriaService(stub, tempDb.toString(), "test-model", "test-v1");

            int id1 = service.guardarInforme(service.auditarArchivo(tempDir.resolve("Uno.java"))).informeId();
            int id2 = service.guardarInforme(service.auditarArchivo(tempDir.resolve("Dos.java"))).informeId();

            assertNotEquals(id1, id2);
        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    @Test(expected = AuditoriaService.AuditoriaException.class)
    public void testGuardarInformeNulo() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        try {
            OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(100, "OK", List.of()));
            new AuditoriaService(stub, tempDb.toString(), "test-model", "test-v1").guardarInforme(null);
        } finally {
            Files.deleteIfExists(tempDb);
        }
    }

    @Test(expected = AuditoriaService.AuditoriaException.class)
    public void testGuardarInformeConHashInvalido() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        try {
            OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(100, "OK", List.of()));
            AuditoriaService service = new AuditoriaService(stub, tempDb.toString(), "test-model", "test-v1");
            AuditoriaService.ResultadoArchivo resultado = new AuditoriaService.ResultadoArchivo(
                    Path.of("Test.java"), "hash-invalido", null,
                    new InformeAuditoria(100, "OK", List.of()));
            service.guardarInforme(resultado);
        } finally {
            Files.deleteIfExists(tempDb);
        }
    }

    // ============================================================
    // TESTS DE auditarProyecto()
    // ============================================================

    @Test
    public void testAuditarProyectoVariosArchivosValidos() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Files.writeString(tempDir.resolve("A.java"), "public class A {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("B.java"), "public class B {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("C.java"), "public class C {}", StandardCharsets.UTF_8);

        try {
            OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(100, "OK", List.of()));
            AuditoriaService service = new AuditoriaService(stub, tempDb.toString(), "test-model", "test-v1");

            AuditoriaService.ResultadoProyecto resultado = service.auditarProyecto(tempDir);

            assertEquals(3, resultado.totalArchivosProcesados());
            assertEquals(0, resultado.totalArchivosFallidos());
            assertFalse(resultado.tieneErrores());
        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    @Test
    public void testAuditarProyectoUnArchivoFallaContinua() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Files.writeString(tempDir.resolve("Malo.java"), "codigo FALLAR aqui", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("Bueno.java"), "public class Bueno {}", StandardCharsets.UTF_8);

        try {
            Set<String> fallidos = Set.of("FALLAR");
            OllamaClientStubConFallos stub = new OllamaClientStubConFallos(fallidos, "Error simulado");
            AuditoriaService service = new AuditoriaService(stub, tempDb.toString(), "test-model", "test-v1");

            AuditoriaService.ResultadoProyecto resultado = service.auditarProyecto(tempDir);

            assertEquals(1, resultado.totalArchivosProcesados());
            assertEquals(1, resultado.totalArchivosFallidos());
            assertTrue(resultado.tieneErrores());
        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    @Test
    public void testAuditarProyectoOllamaDesconectadoDetiene() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Files.writeString(tempDir.resolve("A.java"), "public class A {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("B.java"), "public class B {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("C.java"), "public class C {}", StandardCharsets.UTF_8);

        try {
            OllamaClientStubSinConexion stub = new OllamaClientStubSinConexion();
            AuditoriaService service = new AuditoriaService(stub, tempDb.toString(), "test-model", "test-v1");

            AuditoriaService.AuditoriaException excepcion = assertThrows(
                    AuditoriaService.AuditoriaException.class,
                    () -> service.auditarProyecto(tempDir)
            );

            assertTrue("El mensaje debe mencionar Ollama no disponible",
                    excepcion.getMessage().contains("Ollama no está disponible"));
        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    /**
     * Prueba de interrupción PREVIA: el hilo ya está interrumpido antes de empezar.
     */
    @Test
    public void testAuditarProyectoInterrupcionPreviaDetiene() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        for (int i = 0; i < 5; i++) {
            Files.writeString(tempDir.resolve("Archivo" + i + ".java"),
                    "public class Archivo" + i + " {}", StandardCharsets.UTF_8);
        }

        try {
            OllamaClientStubInterrumpido stub = new OllamaClientStubInterrumpido();
            AuditoriaService service = new AuditoriaService(stub, tempDb.toString(), "test-model", "test-v1");

            Thread.currentThread().interrupt();

            AuditoriaService.AuditoriaException excepcion = assertThrows(
                    AuditoriaService.AuditoriaException.class,
                    () -> service.auditarProyecto(tempDir)
            );

            assertTrue("El mensaje debe mencionar cancelación",
                    excepcion.getMessage().contains("cancelada"));
            assertTrue("El flag de interrupción debe conservarse",
                    Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    /**
     * === NUEVO ===
     * Prueba de interrupción DURANTE la ejecución real.
     * Usa CountDownLatch para sincronizar: el stub espera a que el test lo interrumpa
     * mientras está "trabajando" en un archivo.
     */
    @Test
    public void testAuditarProyectoInterrupcionDuranteEjecucion() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        // Crear varios archivos para que haya trabajo pendiente tras la interrupción
        for (int i = 0; i < 5; i++) {
            Files.writeString(tempDir.resolve("Archivo" + i + ".java"),
                    "public class Archivo" + i + " {}", StandardCharsets.UTF_8);
        }

        // Latches para sincronizar el test con el stub
        CountDownLatch workingLatch = new CountDownLatch(1); // el stub señala que empezó
        CountDownLatch startLatch = new CountDownLatch(1);   // el test libera al stub

        try {
            OllamaClientStubSincronizado stub = new OllamaClientStubSincronizado(
                    startLatch, workingLatch, new InformeAuditoria(100, "OK", List.of()));
            AuditoriaService service = new AuditoriaService(stub, tempDb.toString(), "test-model", "test-v1");

            // Ejecutar la auditoría en un hilo separado
            Thread hiloAuditoria = new Thread(() -> {
                try {
                    service.auditarProyecto(tempDir);
                } catch (AuditoriaService.AuditoriaException e) {
                    // Esperado
                }
            });
            hiloAuditoria.start();

            // Esperar a que el stub esté trabajando (timeout 5s)
            assertTrue("El stub debería haber empezado a trabajar",
                    workingLatch.await(5, TimeUnit.SECONDS));

            // Interrumpir el hilo de auditoría MIENTRAS está trabajando
            hiloAuditoria.interrupt();

            // Liberar al stub para que pueda terminar (será interrumpido en el sleep)
            startLatch.countDown();

            // Esperar a que el hilo termine (timeout 10s)
            hiloAuditoria.join(10000);
            assertFalse("El hilo de auditoría debería haber terminado", hiloAuditoria.isAlive());

            // Verificar que el flag de interrupción del hilo de auditoría quedó activo
            // (no podemos verificarlo directamente desde aquí, pero verificamos que el hilo terminó)
        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    @Test(expected = AuditoriaService.AuditoriaException.class)
    public void testAuditarProyectoSinArchivosJava() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-vacio-");
        try {
            OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(100, "OK", List.of()));
            AuditoriaService service = new AuditoriaService(stub);
            service.auditarProyecto(tempDir);
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    @Test
    public void testAuditarProyectoGuardaMetadatos() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Files.writeString(tempDir.resolve("Test.java"), "public class Test {}", StandardCharsets.UTF_8);

        try {
            OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(100, "OK", List.of()));
            AuditoriaService service = new AuditoriaService(stub, tempDb.toString(), "mi-modelo-custom", "mi-version-v2");

            service.auditarProyecto(tempDir);

            try (DatabaseConnection db = new DatabaseConnection(tempDb.toString())) {
                db.inicializarEsquema();
                try (java.sql.Statement stmt = db.getConnection().createStatement();
                     java.sql.ResultSet rs = stmt.executeQuery(
                             "SELECT modelo, version_prompt FROM informes_auditoria LIMIT 1")) {
                    assertTrue("Debe haber al menos un informe", rs.next());
                    assertEquals("mi-modelo-custom", rs.getString("modelo"));
                    assertEquals("mi-version-v2", rs.getString("version_prompt"));
                }
            }
        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    /**
     * === NUEVO ===
     * Prueba de fallo de persistencia individual: si guardarInforme() falla para un archivo,
     * los demás archivos deben seguir procesándose.
     */
    @Test
    public void testAuditarProyectoFalloPersistenciaContinua() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Files.writeString(tempDir.resolve("A.java"), "public class A {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("B.java"), "public class B {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("C.java"), "public class C {}", StandardCharsets.UTF_8);

        try {
            OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(100, "OK", List.of()));

            // Subclase que falla al guardar el archivo "B.java"
            AuditoriaService serviceConFallo = new AuditoriaService(stub, tempDb.toString(), "test-model", "test-v1") {
                @Override
                public ResultadoArchivo guardarInforme(ResultadoArchivo resultado) throws AuditoriaException {
                    if (resultado.archivo().getFileName().toString().equals("B.java")) {
                        throw new AuditoriaException("Simulación de fallo de persistencia en B.java");
                    }
                    return super.guardarInforme(resultado);
                }
            };

            AuditoriaService.ResultadoProyecto resultado = serviceConFallo.auditarProyecto(tempDir);

            // A y C se guardaron correctamente
            assertEquals(2, resultado.totalArchivosProcesados());
            // B falló al guardar
            assertEquals(1, resultado.totalArchivosFallidos());
            assertTrue(resultado.tieneErrores());

            // Verificar que el error es el esperado
            boolean errorEnB = resultado.errores().stream()
                    .anyMatch(e -> e.archivo().getFileName().toString().equals("B.java")
                            && e.mensaje().contains("persistencia"));
            assertTrue("Debe haber un error de persistencia en B.java", errorEnB);
        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }
}