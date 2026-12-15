package com.cortana.service;

import com.cortana.business.OllamaClient;
import org.junit.Test;

import java.io.IOException;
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
}