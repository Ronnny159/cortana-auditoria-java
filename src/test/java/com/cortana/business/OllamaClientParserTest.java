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

    // === NUEVOS TESTS PARA VALIDACIONES SEMÁNTICAS ===

    @Test(expected = IOException.class)
    public void testSeveridadInvalida() throws IOException {
        String json = """
            {
              "puntuacion": 50,
              "resumen": "Severidad inválida",
              "hallazgos": [
                {"severidad": "URGENTE", "linea": 1, "descripcion": "Algo", "recomendacion": "Arreglar"}
              ]
            }
            """;
        client.parsearInformeEstricto(json);
    }

    @Test(expected = IOException.class)
    public void testResumenVacio() throws IOException {
        String json = """
            {
              "puntuacion": 50,
              "resumen": "   ",
              "hallazgos": []
            }
            """;
        client.parsearInformeEstricto(json);
    }

    @Test(expected = IOException.class)
    public void testDescripcionVacia() throws IOException {
        String json = """
            {
              "puntuacion": 50,
              "resumen": "OK",
              "hallazgos": [
                {"severidad": "ALTO", "linea": 1, "descripcion": "", "recomendacion": "Arreglar"}
              ]
            }
            """;
        client.parsearInformeEstricto(json);
    }

    @Test(expected = IOException.class)
    public void testRecomendacionVacia() throws IOException {
        String json = """
            {
              "puntuacion": 50,
              "resumen": "OK",
              "hallazgos": [
                {"severidad": "ALTO", "linea": 1, "descripcion": "Problema", "recomendacion": ""}
              ]
            }
            """;
        client.parsearInformeEstricto(json);
    }

    @Test(expected = IOException.class)
    public void testLineaNegativa() throws IOException {
        String json = """
            {
              "puntuacion": 50,
              "resumen": "OK",
              "hallazgos": [
                {"severidad": "ALTO", "linea": -5, "descripcion": "Problema", "recomendacion": "Arreglar"}
              ]
            }
            """;
        client.parsearInformeEstricto(json);
    }

    @Test(expected = IOException.class)
    public void testLineaEsString() throws IOException {
        String json = """
            {
              "puntuacion": 50,
              "resumen": "OK",
              "hallazgos": [
                {"severidad": "ALTO", "linea": "desconocida", "descripcion": "Problema", "recomendacion": "Arreglar"}
              ]
            }
            """;
        client.parsearInformeEstricto(json);
    }

    @Test
    public void testHallazgoSinCampoLinea() throws IOException {
        // Si no existe el campo "linea", se acepta 0 como valor por defecto
        String json = """
            {
              "puntuacion": 50,
              "resumen": "OK",
              "hallazgos": [
                {"severidad": "ALTO", "descripcion": "Problema sin línea conocida", "recomendacion": "Arreglar"}
              ]
            }
            """;
        InformeAuditoria informe = client.parsearInformeEstricto(json);
        assertEquals(1, informe.hallazgos().size());
        assertEquals(0, informe.hallazgos().get(0).linea());
    }
}