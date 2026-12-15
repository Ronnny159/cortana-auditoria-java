package com.cortana.service;

import com.cortana.business.OllamaClient;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.*;

public class AuditoriaServiceTest {

    private final OllamaClient clienteDummy = new OllamaClient("http://localhost:11434", "test-model");

    /**
     * Prueba básica: directorio con un archivo .java
     */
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
            Files.deleteIfExists(archivoJava);
            Files.deleteIfExists(tempDir);
        }
    }

    /**
     * Prueba: directorio vacío sin archivos Java
     */
    @Test(expected = AuditoriaService.AuditoriaException.class)
    public void testDirectorioSinArchivosJavaLanzaExcepcion() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-vacio-");
        try {
            AuditoriaService service = new AuditoriaService(clienteDummy);
            service.descubrirArchivosJava(tempDir);
        } finally {
            Files.deleteIfExists(tempDir);
        }
    }

    /**
     * Prueba: directorio inexistente
     */
    @Test(expected = AuditoriaService.AuditoriaException.class)
    public void testDirectorioInexistenteLanzaExcepcion() throws Exception {
        Path rutaFalsa = Path.of("/ruta/que/no/existe/cortana-test");
        AuditoriaService service = new AuditoriaService(clienteDummy);
        service.descubrirArchivosJava(rutaFalsa);
    }

    /**
     * Prueba: ruta que apunta a un archivo en vez de directorio
     */
    @Test(expected = AuditoriaService.AuditoriaException.class)
    public void testRutaQueEsArchivoLanzaExcepcion() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivo = tempDir.resolve("Test.java");
        Files.writeString(archivo, "public class Test {}");

        try {
            AuditoriaService service = new AuditoriaService(clienteDummy);
            service.descubrirArchivosJava(archivo); // Pasamos archivo, no directorio
        } finally {
            Files.deleteIfExists(archivo);
            Files.deleteIfExists(tempDir);
        }
    }

    /**
     * Prueba: archivos Java en subdirectorios
     */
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
            Files.deleteIfExists(archivo1);
            Files.deleteIfExists(archivo2);
            Files.deleteIfExists(subDir);
            Files.deleteIfExists(tempDir);
        }
    }

    /**
     * Prueba: archivos que no son Java deben ser ignorados
     */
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
            Files.deleteIfExists(archivoJava);
            Files.deleteIfExists(archivoTxt);
            Files.deleteIfExists(archivoPy);
            Files.deleteIfExists(tempDir);
        }
    }
}