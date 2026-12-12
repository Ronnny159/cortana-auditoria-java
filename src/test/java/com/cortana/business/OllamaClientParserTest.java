package com.cortana.business;

import com.cortana.modelo.InformeAuditoria;
import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.*;

public class OllamaClientParserTest {

    private final OllamaClient client = new OllamaClient("http://localhost:11434", "test-model");

    @Test
    public void testJsonValidoConVariosHallazgos() throws IOException {
        String json = """
            {
              "puntuacion": 45,
              "resumen": "Código con problemas",
              "hallazgos": [
                {"severidad": "CRÍTICO", "linea": 5, "descripcion": "SQL Injection", "recomendacion": "Usar PreparedStatement"},
                {"severidad": "ALTO", "linea": 10, "descripcion": "Recursos sin cerrar", "recomendacion": "Usar try-with-resources"}
              ]
            }
            """;
        
        InformeAuditoria informe = client.parsearInformeEstricto(json);
        
        assertEquals(45, informe.puntuacion());
        assertEquals("Código con problemas", informe.resumen());
        assertEquals(2, informe.hallazgos().size());
        assertEquals("CRÍTICO", informe.hallazgos().get(0).severidad());
        assertEquals(5, informe.hallazgos().get(0).linea());
    }

    @Test
    public void testJsonValidoSinHallazgos() throws IOException {
        String json = """
            {
              "puntuacion": 100,
              "resumen": "Código limpio",
              "hallazgos": []
            }
            """;
        
        InformeAuditoria informe = client.parsearInformeEstricto(json);
        
        assertEquals(100, informe.puntuacion());
        assertTrue(informe.hallazgos().isEmpty());
    }

    @Test(expected = IOException.class)
    public void testJsonMalformado() throws IOException {
        String json = "{ esto no es json válido }";
        client.parsearInformeEstricto(json);
    }

    @Test(expected = IOException.class)
    public void testPuntuacionFueraDeRangoAlta() throws IOException {
        String json = """
            {
              "puntuacion": 150,
              "resumen": "Inválido",
              "hallazgos": []
            }
            """;
        client.parsearInformeEstricto(json);
    }

    @Test(expected = IOException.class)
    public void testPuntuacionNegativa() throws IOException {
        String json = """
            {
              "puntuacion": -10,
              "resumen": "Inválido",
              "hallazgos": []
            }
            """;
        client.parsearInformeEstricto(json);
    }

    @Test(expected = IOException.class)
    public void testFaltaPuntuacion() throws IOException {
        String json = """
            {
              "resumen": "Falta puntuacion",
              "hallazgos": []
            }
            """;
        client.parsearInformeEstricto(json);
    }

    @Test(expected = IOException.class)
    public void testFaltaResumen() throws IOException {
        String json = """
            {
              "puntuacion": 50,
              "hallazgos": []
            }
            """;
        client.parsearInformeEstricto(json);
    }

    @Test(expected = IOException.class)
    public void testFaltaHallazgos() throws IOException {
        String json = """
            {
              "puntuacion": 50,
              "resumen": "Falta hallazgos"
            }
            """;
        client.parsearInformeEstricto(json);
    }

    @Test(expected = IOException.class)
    public void testPuntuacionEsString() throws IOException {
        String json = """
            {
              "puntuacion": "cincuenta",
              "resumen": "Tipo incorrecto",
              "hallazgos": []
            }
            """;
        client.parsearInformeEstricto(json);
    }

    @Test(expected = IOException.class)
    public void testHallazgosEsString() throws IOException {
        String json = """
            {
              "puntuacion": 50,
              "resumen": "hallazgos no es array",
              "hallazgos": "no es un arreglo"
            }
            """;
        client.parsearInformeEstricto(json);
    }

    @Test(expected = IOException.class)
    public void testRespuestaOllamaSinCampoResponse() throws IOException {
        String jsonExterior = """
            {
              "model": "test",
              "created_at": "2026-01-01",
              "done": true
            }
            """;
        client.validarYParsearInforme(jsonExterior);
    }
}