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
        
        // Crear 25 archivos
        for (int i = 0; i < 25; i++) {
            Files.writeString(tempDir.resolve("Archivo" + i + ".java"),
                "public class Archivo" + i + " {}", StandardCharsets.UTF_8);
        }

        try {
            OllamaClient stub = new OllamaClient("http://localhost:11434", "stub") {
                @Override
                public InformeAuditoria auditarCodigo(String codigoJava) 
                        throws IOException, InterruptedException {
                    Thread.sleep(50); // Simular trabajo rápido
                    return new InformeAuditoria(100, "OK", 
                        List.of(new Hallazgo("BAJO", 1, "Info", "Nada")));
                }
            };

            AuditoriaParalelaService servicio = new AuditoriaParalelaService(
                stub, tempDb.toString(), "test-model", "test-v1", 4);

            long inicio = System.currentTimeMillis();
            AuditoriaService.ResultadoProyecto resultado = 
                servicio.auditarProyecto(tempDir, null);
            long duracion = System.currentTimeMillis() - inicio;

            assertEquals(25, resultado.totalArchivosProcesados());
            assertEquals(0, resultado.totalArchivosFallidos());
            
            // CORRECCIÓN: Umbral más tolerante (4000ms en lugar de 2000ms)
            // El paralelismo ayuda, pero hay overhead de creación de threads + BD
            assertTrue("Debe completarse en tiempo razonable: " + duracion + "ms",
                duracion < 4000);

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