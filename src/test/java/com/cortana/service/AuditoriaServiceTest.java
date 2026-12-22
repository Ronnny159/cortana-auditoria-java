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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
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
            throw new com.cortana.business.OllamaConnectionException(
                    "No se pudo conectar con Ollama en http://localhost:11434");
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
                assertEquals(AuditoriaService.AuditoriaException.Tipo.INTERRUPCION, e.getTipo());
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
            assertEquals(AuditoriaService.AuditoriaException.Tipo.COMUNICACION, excepcion.getTipo());
        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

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
            assertEquals(AuditoriaService.AuditoriaException.Tipo.INTERRUPCION, excepcion.getTipo());
            assertTrue("El flag de interrupción debe conservarse",
                    Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    @Test
    public void testAuditarProyectoInterrupcionDuranteEjecucion() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        int totalArchivos = 5;
        for (int i = 0; i < totalArchivos; i++) {
            Files.writeString(tempDir.resolve("Archivo" + i + ".java"),
                    "public class Archivo" + i + " {}", StandardCharsets.UTF_8);
        }

        AtomicInteger contadorLlamadas = new AtomicInteger(0);
        CountDownLatch workingLatch = new CountDownLatch(1);
        CountDownLatch startLatch = new CountDownLatch(1);

        OllamaClient stub = new OllamaClient("http://localhost:11434", "stub") {
            @Override
            public InformeAuditoria auditarCodigo(String codigoJava)
                    throws IOException, InterruptedException {
                contadorLlamadas.incrementAndGet();
                workingLatch.countDown();
                startLatch.await(10, TimeUnit.SECONDS);
                Thread.sleep(30000);
                return new InformeAuditoria(100, "OK", List.of());
            }
        };

        AuditoriaService service = new AuditoriaService(stub, tempDb.toString(), "test-model", "test-v1");

        AtomicReference<AuditoriaService.AuditoriaException> excepcionCapturada = new AtomicReference<>();
        AtomicReference<Boolean> flagInterrupcionAlFinal = new AtomicReference<>(false);

        try {
            Thread hiloAuditoria = new Thread(() -> {
                try {
                    service.auditarProyecto(tempDir);
                } catch (AuditoriaService.AuditoriaException e) {
                    excepcionCapturada.set(e);
                } finally {
                    flagInterrupcionAlFinal.set(Thread.currentThread().isInterrupted());
                }
            });
            hiloAuditoria.start();

            assertTrue("El stub debería haber empezado",
                    workingLatch.await(5, TimeUnit.SECONDS));

            hiloAuditoria.interrupt();
            startLatch.countDown();

            hiloAuditoria.join(10000);
            assertFalse("El hilo de auditoría debería haber terminado", hiloAuditoria.isAlive());

            assertNotNull("Debería haberse capturado una AuditoriaException", excepcionCapturada.get());
            assertEquals("El tipo debe ser INTERRUPCION",
                    AuditoriaService.AuditoriaException.Tipo.INTERRUPCION,
                    excepcionCapturada.get().getTipo());
            assertTrue("El flag de interrupción debe quedar activo",
                    flagInterrupcionAlFinal.get());
            assertTrue("No se debieron procesar todos los archivos (se canceló antes). Llamadas: "
                            + contadorLlamadas.get(),
                    contadorLlamadas.get() < totalArchivos);

        } finally {
            Thread.interrupted();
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

    @Test
    public void testAuditarProyectoFalloPersistenciaContinua() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Files.writeString(tempDir.resolve("A.java"), "public class A {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("B.java"), "public class B {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("C.java"), "public class C {}", StandardCharsets.UTF_8);

        try {
            OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(100, "OK", List.of()));

            AuditoriaService serviceConFallo = new AuditoriaService(stub, tempDb.toString(), "test-model", "test-v1") {
                @Override
                public ResultadoArchivo guardarInforme(ResultadoArchivo resultado) throws AuditoriaException {
                    if (resultado.archivo().getFileName().toString().equals("B.java")) {
                        throw new AuditoriaException(
                                "Simulación de fallo de persistencia en B.java",
                                AuditoriaException.Tipo.PERSISTENCIA);
                    }
                    return super.guardarInforme(resultado);
                }
            };

            AuditoriaService.ResultadoProyecto resultado = serviceConFallo.auditarProyecto(tempDir);

            assertEquals(2, resultado.totalArchivosProcesados());
            assertEquals(1, resultado.totalArchivosFallidos());
            assertTrue(resultado.tieneErrores());

            boolean errorEnB = resultado.errores().stream()
                    .anyMatch(e -> e.archivo().getFileName().toString().equals("B.java")
                            && e.tipo() == AuditoriaService.AuditoriaException.Tipo.PERSISTENCIA);
            assertTrue("Debe haber un error de persistencia en B.java", errorEnB);
        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    // ============================================================
    // TESTS DE CACHÉ (Bloque 5.1)
    // ============================================================

    @Test
    public void testCacheHitReutilizaInforme() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoJava = tempDir.resolve("Test.java");
        Files.writeString(archivoJava, "public class Test {}", StandardCharsets.UTF_8);

        try {
            OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(100, "OK", List.of()));
            AuditoriaService service = new AuditoriaService(stub, tempDb.toString(), "test-model", "test-v1");

            // Primera auditoría: cache miss
            AuditoriaService.ResultadoArchivo r1 = service.auditarArchivo(archivoJava);
            r1 = service.guardarInforme(r1);
            assertEquals("Debe llamar a Ollama la primera vez", 1, stub.getVecesLlamado());

            // Segunda auditoría: cache hit
            AuditoriaService.ResultadoArchivo r2 = service.auditarArchivo(archivoJava);
            assertEquals("No debe llamar a Ollama en cache hit", 1, stub.getVecesLlamado());
            assertEquals("Debe reutilizar el mismo informe", r1.informeId(), r2.informeId());
        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    @Test
    public void testCacheMissLlamaAOllama() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoJava = tempDir.resolve("Nuevo.java");
        Files.writeString(archivoJava, "public class Nuevo {}", StandardCharsets.UTF_8);

        try {
            OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(100, "OK", List.of()));
            AuditoriaService service = new AuditoriaService(stub, tempDb.toString(), "test-model", "test-v1");

            service.auditarArchivo(archivoJava);
            assertEquals("Debe llamar a Ollama para archivo nuevo", 1, stub.getVecesLlamado());
        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    @Test
    public void testCacheInvalidadoPorModelo() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoJava = tempDir.resolve("Test.java");
        Files.writeString(archivoJava, "public class Test {}", StandardCharsets.UTF_8);

        try {
            OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(100, "OK", List.of()));

            // Primera auditoría con modelo "v1"
            AuditoriaService service1 = new AuditoriaService(stub, tempDb.toString(), "modelo-v1", "test-v1");
            AuditoriaService.ResultadoArchivo r1 = service1.auditarArchivo(archivoJava);
            r1 = service1.guardarInforme(r1);
            assertEquals("Primera auditoría debe llamar a Ollama", 1, stub.getVecesLlamado());

            // Segunda auditoría con modelo "v2" (cambio de modelo)
            AuditoriaService service2 = new AuditoriaService(stub, tempDb.toString(), "modelo-v2", "test-v1");
            AuditoriaService.ResultadoArchivo r2 = service2.auditarArchivo(archivoJava);
            assertEquals("Debe re-auditar si cambia el modelo", 2, stub.getVecesLlamado());
            assertNull("No debe tener informeId hasta guardar", r2.informeId());
        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    // ============================================================
    // TESTS DE REGRESIÓN — Bug de duplicados en caché (Bloque 5.1)
    // ============================================================

    @Test
    public void testAuditarProyectoSegundaEjecucionNoDuplicaInformes() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Files.writeString(tempDir.resolve("A.java"), "public class A {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("B.java"), "public class B {}", StandardCharsets.UTF_8);

        try {
            OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(100, "OK", List.of()));
            AuditoriaService service = new AuditoriaService(stub, tempDb.toString(), "test-model", "test-v1");

            // Primera auditoría: cache miss, se guardan 2 informes
            AuditoriaService.ResultadoProyecto r1 = service.auditarProyecto(tempDir);
            assertEquals(2, r1.totalArchivosProcesados());
            assertEquals(2, stub.getVecesLlamado());

            // Contar informes en BD tras primera pasada
            int informesTrasPrimera;
            try (DatabaseConnection db = new DatabaseConnection(tempDb.toString())) {
                db.inicializarEsquema();
                try (java.sql.Statement stmt = db.getConnection().createStatement();
                     java.sql.ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM informes_auditoria")) {
                    rs.next();
                    informesTrasPrimera = rs.getInt(1);
                }
            }
            assertEquals("Primera pasada debe crear 2 informes", 2, informesTrasPrimera);

            // Segunda auditoría: cache hit, NO debe guardar nada nuevo
            AuditoriaService.ResultadoProyecto r2 = service.auditarProyecto(tempDir);
            assertEquals(2, r2.totalArchivosProcesados());
            assertEquals("Ollama no debe ser llamado en cache hit", 2, stub.getVecesLlamado());

            // Contar informes en BD tras segunda pasada
            int informesTrasSegunda;
            try (DatabaseConnection db = new DatabaseConnection(tempDb.toString())) {
                db.inicializarEsquema();
                try (java.sql.Statement stmt = db.getConnection().createStatement();
                     java.sql.ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM informes_auditoria")) {
                    rs.next();
                    informesTrasSegunda = rs.getInt(1);
                }
            }
            assertEquals("Segunda pasada NO debe duplicar informes",
                    informesTrasPrimera, informesTrasSegunda);

            // Verificar que los IDs reutilizados coinciden
            Set<Integer> idsPrimera = new HashSet<>();
            r1.resultados().forEach(ra -> idsPrimera.add(ra.informeId()));
            Set<Integer> idsSegunda = new HashSet<>();
            r2.resultados().forEach(ra -> idsSegunda.add(ra.informeId()));
            assertEquals("Los IDs deben ser los mismos en ambas pasadas", idsPrimera, idsSegunda);
        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    @Test
    public void testGuardarInformeConCacheHitNoDuplica() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoJava = tempDir.resolve("Test.java");
        Files.writeString(archivoJava, "public class Test {}", StandardCharsets.UTF_8);

        try {
            OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(100, "OK", List.of()));
            AuditoriaService service = new AuditoriaService(stub, tempDb.toString(), "test-model", "test-v1");

            // Primera vez: auditar + guardar
            AuditoriaService.ResultadoArchivo r1 = service.auditarArchivo(archivoJava);
            r1 = service.guardarInforme(r1);
            int idOriginal = r1.informeId();
            assertNotNull(idOriginal);

            // Segunda vez: cache hit (ya trae informeId) + guardarInforme()
            AuditoriaService.ResultadoArchivo r2 = service.auditarArchivo(archivoJava);
            assertNotNull("Cache hit debe traer informeId", r2.informeId());
            r2 = service.guardarInforme(r2);

            // Verificar que sigue habiendo exactamente 1 informe en BD
            try (DatabaseConnection db = new DatabaseConnection(tempDb.toString())) {
                db.inicializarEsquema();
                try (java.sql.Statement stmt = db.getConnection().createStatement();
                     java.sql.ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM informes_auditoria")) {
                    rs.next();
                    assertEquals("No debe haber duplicados", 1, rs.getInt(1));
                }
            }
            assertEquals("El ID debe permanecer igual", Integer.valueOf(idOriginal), r2.informeId());
        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }
    /**
     * Escenario 11: fallo en consulta de caché debe propagar error, no silenciarlo.
     */
    @Test
    public void testFalloEnConsultaDeCachePropagaError() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoJava = tempDir.resolve("Test.java");
        Files.writeString(archivoJava, "public class Test {}", StandardCharsets.UTF_8);

        try {
            OllamaClientStub stub = new OllamaClientStub(new InformeAuditoria(100, "OK", List.of()));
            
            // Service con ruta de BD inválida para forzar error de caché
            AuditoriaService service = new AuditoriaService(stub, "/ruta/invalida/cortana.db", "test-model", "test-v1");

            AuditoriaService.AuditoriaException excepcion = assertThrows(
                    AuditoriaService.AuditoriaException.class,
                    () -> service.auditarArchivo(archivoJava)
            );

            assertEquals("El tipo debe ser PERSISTENCIA",
                    AuditoriaService.AuditoriaException.Tipo.PERSISTENCIA,
                    excepcion.getTipo());
            assertTrue("El mensaje debe mencionar caché o BD",
                    excepcion.getMessage().toLowerCase().contains("caché") 
                    || excepcion.getMessage().toLowerCase().contains("base de datos"));
        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }
    // ============================================================
    // TESTS DE STREAMING (Bloque 5.3)
    // ============================================================

    /**
     * FASE 5.3: Verifica que onHallazgo() se invoca por cada hallazgo encontrado,
     * en el orden correcto, y que onArchivo() se invoca por cada archivo.
     */
    @Test
    public void testStreamingPublicaHallazgosEnOrden() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Files.writeString(tempDir.resolve("A.java"), "public class A {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("B.java"), "public class B {}", StandardCharsets.UTF_8);

        try {
            // Stub que devuelve 2 hallazgos por archivo
            List<Hallazgo> hallazgosPorArchivo = List.of(
                new Hallazgo("ALTO", 1, "Problema 1", "Solución 1"),
                new Hallazgo("MEDIO", 2, "Problema 2", "Solución 2")
            );
            OllamaClientStub stub = new OllamaClientStub(
                new InformeAuditoria(70, "Resumen", hallazgosPorArchivo)
            );
            AuditoriaService service = new AuditoriaService(stub, tempDb.toString(), "test-model", "test-v1");

            // Listas para registrar el orden de invocación
            java.util.List<String> archivosProcesados = new java.util.ArrayList<>();
            java.util.List<String> hallazgosRecibidos = new java.util.ArrayList<>();

            AuditoriaService.ProgresoAuditoria progreso = new AuditoriaService.ProgresoAuditoria() {
                @Override
                public void onArchivo(int actual, int total, String nombreArchivo) {
                    archivosProcesados.add(nombreArchivo);
                }

                @Override
                public void onHallazgo(String nombreArchivo, Hallazgo hallazgo) {
                    hallazgosRecibidos.add(nombreArchivo + ":" + hallazgo.descripcion());
                }
            };

            AuditoriaService.ResultadoProyecto resultado = service.auditarProyecto(tempDir, progreso);

            // Verificaciones
            assertEquals(2, resultado.totalArchivosProcesados());
            assertEquals(2, archivosProcesados.size());
            assertEquals("A.java", archivosProcesados.get(0));
            assertEquals("B.java", archivosProcesados.get(1));

            // 2 archivos × 2 hallazgos = 4 hallazgos totales
            assertEquals("Deben recibirse 4 hallazgos (2 por archivo)", 4, hallazgosRecibidos.size());
            assertEquals("A.java:Problema 1", hallazgosRecibidos.get(0));
            assertEquals("A.java:Problema 2", hallazgosRecibidos.get(1));
            assertEquals("B.java:Problema 1", hallazgosRecibidos.get(2));
            assertEquals("B.java:Problema 2", hallazgosRecibidos.get(3));
        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }

    /**
     * FASE 5.3: Verifica que el streaming no bloquea la auditoría.
     * El callback puede ser lento y la auditoría debe continuar.
     */
    @Test
    public void testStreamingNoBloqueaAuditoria() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Files.writeString(tempDir.resolve("A.java"), "public class A {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("B.java"), "public class B {}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("C.java"), "public class C {}", StandardCharsets.UTF_8);

        try {
            OllamaClientStub stub = new OllamaClientStub(
                new InformeAuditoria(80, "OK",
                    List.of(new Hallazgo("BAJO", 1, "Info", "Nada")))
            );
            AuditoriaService service = new AuditoriaService(stub, tempDb.toString(), "test-model", "test-v1");

            // Callback que simula procesamiento lento (50ms por hallazgo)
            java.util.concurrent.atomic.AtomicInteger hallazgosProcesados = new java.util.concurrent.atomic.AtomicInteger(0);

            AuditoriaService.ProgresoAuditoria progreso = new AuditoriaService.ProgresoAuditoria() {
                @Override
                public void onArchivo(int actual, int total, String nombreArchivo) {
                    // No hacer nada
                }

                @Override
                public void onHallazgo(String nombreArchivo, Hallazgo hallazgo) {
                    try {
                        Thread.sleep(50); // Simular procesamiento lento
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    hallazgosProcesados.incrementAndGet();
                }
            };

            long inicio = System.currentTimeMillis();
            AuditoriaService.ResultadoProyecto resultado = service.auditarProyecto(tempDir, progreso);
            long duracion = System.currentTimeMillis() - inicio;

            assertEquals(3, resultado.totalArchivosProcesados());
            assertEquals(3, hallazgosProcesados.get());
            // La auditoría debe haber terminado (aunque el callback sea lento)
            assertTrue("La auditoría debe completar en tiempo razonable", duracion < 10000);
        } finally {
            Files.deleteIfExists(tempDb);
            borrarRecursivamente(tempDir);
        }
    }
}