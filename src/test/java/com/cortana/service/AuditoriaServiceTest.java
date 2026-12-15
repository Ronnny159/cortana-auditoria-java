package com.cortana.service;

import com.cortana.business.OllamaClient;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.*;

public class AuditoriaServiceTest {

    /**
     * Cliente dummy para tests que no requieren Ollama.
     * No se usará en estos tests, pero el constructor lo exige.
     */
    private final OllamaClient clienteDummy = new OllamaClient("http://localhost:11434", "test-model");

    @Test
    public void testDescubrirArchivosJavaEnDirectorioValido() throws Exception {
        // Crear directorio temporal con un archivo .java
        Path tempDir = Files.createTempDirectory("cortana-test-");
        Path archivoJava = tempDir.resolve("Test.java");
        Files.writeString(archivoJava, "public class Test {}");

        AuditoriaService service = new AuditoriaService(clienteDummy);
        List<Path> resultados = service.descubrirArchivosJava(tempDir);

        assertEquals(1, resultados.size());
        assertEquals(archivoJava, resultados.get(0));

        // Limpieza
        Files.deleteIfExists(archivoJava);
        Files.deleteIfExists(tempDir);
    }

    @Test(expected = AuditoriaService.AuditoriaException.class)
    public void testDirectorioSinArchivosJavaLanzaExcepcion() throws Exception {
        Path tempDir = Files.createTempDirectory("cortana-test-vacio-");
        AuditoriaService service = new AuditoriaService(clienteDummy);
        service.descubrirArchivosJava(tempDir);
    }
}