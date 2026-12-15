package com.cortana.service;

import com.cortana.business.OllamaClient;
import com.cortana.modelo.InformeAuditoria;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.*;

public class AuditoriaServiceTest {

    private final OllamaClient clienteDummy = new OllamaClient("http://localhost:11434", "test-model");

    /**
     * Helper para borrar directorios recursivamente (archivos + subdirectorios).
     * Necesario porque Files.deleteIfExists() no borra directorios no vacíos.
     */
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
                            // No silenciar: relanzar como RuntimeException para que el test falle
                            throw new RuntimeException("No se pudo borrar " + p + ": " + e.getMessage(), e);
                        }
                    });
            }
        } else {
            Files.deleteIfExists(ruta);
        }
    }

    @Test
    public void testDescubrirArchivosJavaEnDirectorioValido() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoJava = tempDir.resolve("Test.java");
        Files.writeString(archivoJava, "public class Test {}");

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
        Path rutaFalsa = Path.of("/ruta/que/no/existe/cortana-test");
        AuditoriaService service = new AuditoriaService(clienteDummy);
        service.descubrirArchivosJava(rutaFalsa);
    }

    @Test(expected = AuditoriaService.AuditoriaException.class)
    public void testRutaQueEsArchivoLanzaExcepcion() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivo = tempDir.resolve("Test.java");
        Files.writeString(archivo, "public class Test {}");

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
        Files.writeString(archivo1, "public class App {}");
        Files.writeString(archivo2, "public class Modelo {}");

        try {
            AuditoriaService service = new AuditoriaService(clienteDummy);
            List<Path> resultados = service.descubrirArchivosJava(tempDir);

            assertEquals(2, resultados.size());
            // Gracias al .sorted(), el orden es determinista
            assertTrue(resultados.get(0).toString().endsWith("App.java"));
            assertTrue(resultados.get(1).toString().endsWith("Modelo.java"));
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    @Test
    public void testArchivosNoJavaSonIgnorados() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoJava = tempDir.resolve("Test.java");
        Path archivoTxt = tempDir.resolve("nota.txt");
        Path archivoPy = tempDir.resolve("script.py");
        Files.writeString(archivoJava, "public class Test {}");
        Files.writeString(archivoTxt, "Esto es texto");
        Files.writeString(archivoPy, "print('hola')");

        try {
            AuditoriaService service = new AuditoriaService(clienteDummy);
            List<Path> resultados = service.descubrirArchivosJava(tempDir);

            assertEquals(1, resultados.size());
            assertEquals(archivoJava, resultados.get(0));
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    /**
     * B: Prueba que la lista devuelta es inmutable (List.copyOf).
     */
    @Test(expected = UnsupportedOperationException.class)
    public void testListaDevueltaEsInmutable() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoJava = tempDir.resolve("Test.java");
        Files.writeString(archivoJava, "public class Test {}");

        try {
            AuditoriaService service = new AuditoriaService(clienteDummy);
            List<Path> resultados = service.descubrirArchivosJava(tempDir);

            // Intentar modificar la lista debe lanzar UnsupportedOperationException
            resultados.add(Path.of("otro.java"));
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    /**
     * Prueba: directorios excluidos (target, .git) realmente no se recorren.
     */
    @Test
    public void testDirectoriosExcluidosNoSeRecorren() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        
        // Crear estructura con directorios excluidos
        Path targetDir = tempDir.resolve("target/generated-sources");
        Path gitDir = tempDir.resolve(".git/objects");
        Path srcDir = tempDir.resolve("src/main/java");
        Files.createDirectories(targetDir);
        Files.createDirectories(gitDir);
        Files.createDirectories(srcDir);
        
        // Archivos .java dentro de directorios excluidos (NO deben aparecer)
        Files.writeString(targetDir.resolve("Generado.java"), "public class Generado {}");
        Files.writeString(gitDir.resolve("Hook.java"), "public class Hook {}");
        
        // Archivo .java real (SÍ debe aparecer)
        Path archivoReal = srcDir.resolve("App.java");
        Files.writeString(archivoReal, "public class App {}");

        try {
            AuditoriaService service = new AuditoriaService(clienteDummy);
            List<Path> resultados = service.descubrirArchivosJava(tempDir);

            assertEquals(1, resultados.size());
            assertEquals(archivoReal, resultados.get(0));
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    /**
     * Prueba: el orden de resultados es determinista (alfabético por ruta).
     */
    @Test
    public void testOrdenDeterminista() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path srcDir = tempDir.resolve("src");
        Files.createDirectories(srcDir);
        
        // Crear archivos en orden "desordenado"
        Path archivoC = srcDir.resolve("C.java");
        Path archivoA = srcDir.resolve("A.java");
        Path archivoB = srcDir.resolve("B.java");
        Files.writeString(archivoC, "public class C {}");
        Files.writeString(archivoA, "public class A {}");
        Files.writeString(archivoB, "public class B {}");

        try {
            AuditoriaService service = new AuditoriaService(clienteDummy);
            List<Path> resultados = service.descubrirArchivosJava(tempDir);

            assertEquals(3, resultados.size());
            // Deben estar ordenados alfabéticamente por ruta completa
            assertTrue(resultados.get(0).toString().endsWith("A.java"));
            assertTrue(resultados.get(1).toString().endsWith("B.java"));
            assertTrue(resultados.get(2).toString().endsWith("C.java"));
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    /**
     * Prueba: extensiones con mayúsculas (.JAVA) NO se incluyen (case-sensitive).
     */
    @Test
    public void testExtensionMayusculasNoSeIncluye() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        
        Path archivoJava = tempDir.resolve("Test.java");
        Path archivoJAVA = tempDir.resolve("Otro.JAVA");
        Files.writeString(archivoJava, "public class Test {}");
        Files.writeString(archivoJAVA, "public class Otro {}");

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
    // STUB de OllamaClient para tests (no requiere Ollama real)
    // ============================================================

    /**
     * Stub que sobrescribe auditarCodigo() para devolver un informe fijo.
     * Así podemos probar auditarArchivo() sin necesidad de tener Ollama ejecutándose.
     */
    private static class OllamaClientStub extends OllamaClient {
        private final InformeAuditoria informeFijo;
        private int vecesLlamado = 0;

        public OllamaClientStub(InformeAuditoria informeFijo) {
            super("http://localhost:11434", "stub-model");
            this.informeFijo = informeFijo;
        }

        @Override
        public InformeAuditoria auditarCodigo(String codigoJava) 
                throws java.io.IOException, InterruptedException {
            vecesLlamado++;
            return informeFijo;
        }

        public int getVecesLlamado() {
            return vecesLlamado;
        }
    }

    // ============================================================
    // TESTS DE auditarArchivo()
    // ============================================================

    /**
     * Prueba: auditar un archivo .java válido devuelve ResultadoArchivo correcto.
     */
    @Test
    public void testAuditarArchivoValido() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoJava = tempDir.resolve("UsuarioDAO.java");
        Files.writeString(archivoJava, """
                import java.sql.*;
                public class UsuarioDAO {
                    public void buscar(String nombre) throws SQLException {
                        Connection conn = DriverManager.getConnection("jdbc:sqlite:test.db");
                    }
                }
                """, StandardCharsets.UTF_8);

        try {
            // Stub que devuelve un informe fijo
            InformeAuditoria informeFijo = new InformeAuditoria(
                25,
                "Código con vulnerabilidad SQL Injection",
                List.of(new com.cortana.modelo.Hallazgo(
                    "CRÍTICO", 4, "Inyección SQL", "Usar PreparedStatement"
                ))
            );
            OllamaClientStub stub = new OllamaClientStub(informeFijo);
            AuditoriaService service = new AuditoriaService(stub);

            AuditoriaService.ResultadoArchivo resultado = service.auditarArchivo(archivoJava);

            // Validaciones
            assertEquals(archivoJava, resultado.archivo());
            assertNotNull(resultado.hashCodigo());
            assertEquals(64, resultado.hashCodigo().length());
            assertNull("El informeId debe ser null antes de guardar", resultado.informeId());
            assertEquals(25, resultado.informe().puntuacion());
            assertEquals(1, resultado.informe().hallazgos().size());
           assertEquals("Ollama debe haberse llamado exactamente una vez", 1, stub.getVecesLlamado());
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    /**
     * Prueba: el hash es consistente (mismo archivo → mismo hash).
     */
    @Test
    public void testHashConsistente() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoJava = tempDir.resolve("Test.java");
        Files.writeString(archivoJava, "public class Test {}", StandardCharsets.UTF_8);

        try {
            OllamaClientStub stub = new OllamaClientStub(
                new InformeAuditoria(100, "OK", List.of())
            );
            AuditoriaService service = new AuditoriaService(stub);

            AuditoriaService.ResultadoArchivo r1 = service.auditarArchivo(archivoJava);
            AuditoriaService.ResultadoArchivo r2 = service.auditarArchivo(archivoJava);

            assertEquals("El mismo archivo debe producir el mismo hash",
                r1.hashCodigo(), r2.hashCodigo());
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    /**
     * Prueba: archivo inexistente lanza AuditoriaException.
     */
    @Test(expected = AuditoriaService.AuditoriaException.class)
    public void testAuditarArchivoInexistente() throws Exception {
        OllamaClientStub stub = new OllamaClientStub(
            new InformeAuditoria(100, "OK", List.of())
        );
        AuditoriaService service = new AuditoriaService(stub);
        service.auditarArchivo(Path.of("/ruta/inexistente/Test.java"));
    }

    /**
     * Prueba: archivo que no es .java lanza AuditoriaException.
     */
    @Test(expected = AuditoriaService.AuditoriaException.class)
    public void testAuditarArchivoNoJava() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoTxt = tempDir.resolve("nota.txt");
        Files.writeString(archivoTxt, "Esto no es Java", StandardCharsets.UTF_8);

        try {
            OllamaClientStub stub = new OllamaClientStub(
                new InformeAuditoria(100, "OK", List.of())
            );
            AuditoriaService service = new AuditoriaService(stub);
            service.auditarArchivo(archivoTxt);
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    /**
     * Prueba: archivo vacío lanza AuditoriaException.
     */
    @Test(expected = AuditoriaService.AuditoriaException.class)
    public void testAuditarArchivoVacio() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoJava = tempDir.resolve("Vacio.java");
        Files.writeString(archivoJava, "", StandardCharsets.UTF_8);

        try {
            OllamaClientStub stub = new OllamaClientStub(
                new InformeAuditoria(100, "OK", List.of())
            );
            AuditoriaService service = new AuditoriaService(stub);
            service.auditarArchivo(archivoJava);
        } finally {
            borrarRecursivamente(tempDir);
        }
    }

    /**
     * Prueba: ruta nula lanza AuditoriaException.
     */
    @Test(expected = AuditoriaService.AuditoriaException.class)
    public void testAuditarArchivoNulo() throws Exception {
        OllamaClientStub stub = new OllamaClientStub(
            new InformeAuditoria(100, "OK", List.of())
        );
        AuditoriaService service = new AuditoriaService(stub);
        service.auditarArchivo(null);
    }

   /**
     * P2: los enlaces simbólicos deben rechazarse en auditarArchivo().
     * Si el entorno no permite crear symlinks (Windows sin admin), el test se omite.
     */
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
                // Windows sin permisos u otro fallo → omitir test oficialmente
                org.junit.Assume.assumeTrue("Enlaces simbólicos no disponibles en este entorno: " + e.getMessage(), false);
            }

            // Si llegamos aquí, el symlink se creó correctamente
            org.junit.Assume.assumeTrue("El symlink no pudo crearse", symlinkCreado);

            OllamaClientStub stub = new OllamaClientStub(
                new InformeAuditoria(100, "OK", List.of())
            );
            AuditoriaService service = new AuditoriaService(stub);
            service.auditarArchivo(enlace);
            
            // Si llegamos aquí sin excepción, el test falla
            fail("Debería haber lanzado AuditoriaException al auditar un enlace simbólico");
        } catch (AuditoriaService.AuditoriaException e) {
            // Éxito: la excepción esperada fue lanzada
        } finally {
            // SIEMPRE limpiar, incluso si el test se omitió
            borrarRecursivamente(tempDir);
        }
    }

    /**
     * Stub que simula una interrupción durante la auditoría.
     * Verifica que el hilo fue interrumpido y restaura el flag.
     */
    private static class OllamaClientStubInterrumpido extends OllamaClient {
        public OllamaClientStubInterrumpido() {
            super("http://localhost:11434", "stub-interrumpido");
        }

        @Override
        public InformeAuditoria auditarCodigo(String codigoJava) 
                throws java.io.IOException, InterruptedException {
            // Simular trabajo que puede ser interrumpido
            try {
                Thread.sleep(5000); // Dormir 5 segundos
            } catch (InterruptedException e) {
                // NO restaurar el flag aquí; el servicio debe hacerlo
                throw e;
            }
            return new InformeAuditoria(100, "OK", List.of());
        }
    }

    /**
     * Verifica que cuando Ollama lanza InterruptedException, 
     * el servicio restaura el flag de interrupción del hilo.
     */
    @Test
    public void testInterrupcionRestauraFlagDelHilo() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoJava = tempDir.resolve("Test.java");
        Files.writeString(archivoJava, "public class Test {}", StandardCharsets.UTF_8);

        try {
            // Interrumpir el hilo actual ANTES de llamar al servicio
            Thread.currentThread().interrupt();
            assertTrue("El hilo debe estar interrumpido antes de la llamada", 
                Thread.currentThread().isInterrupted());

            OllamaClientStubInterrumpido stub = new OllamaClientStubInterrumpido();
            AuditoriaService service = new AuditoriaService(stub);

            try {
                service.auditarArchivo(archivoJava);
                fail("Debería haber lanzado AuditoriaException por interrupción");
            } catch (AuditoriaService.AuditoriaException e) {
                // Esperado
                assertTrue("El mensaje debe mencionar interrupción", 
                    e.getMessage().toLowerCase().contains("interrump"));
            }

            // VERIFICACIÓN CRÍTICA: el flag de interrupción debe seguir activo
            assertTrue("El servicio debe restaurar el flag de interrupción del hilo", 
                Thread.currentThread().isInterrupted());
        } finally {
            // Limpiar el flag para no afectar otros tests
            Thread.interrupted();
            borrarRecursivamente(tempDir);
        }
    }

}