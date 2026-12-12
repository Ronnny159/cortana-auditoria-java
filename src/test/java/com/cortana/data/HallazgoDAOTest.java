package com.cortana.data;

import com.cortana.modelo.Hallazgo;
import com.cortana.modelo.InformeAuditoria;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import static org.junit.Assert.*;

public class HallazgoDAOTest {

    private DatabaseConnection db;
    private HallazgoDAO hallazgoDAO;
    private InformeAuditoriaDAO informeDAO;
    private Path tempDb;

    @Before
    public void setUp() throws SQLException, IOException {
        tempDb = Files.createTempFile("cortana-test-", ".db");
        db = new DatabaseConnection(tempDb.toString());
        db.inicializarEsquema();
        hallazgoDAO = new HallazgoDAO(db.getConnection());
        informeDAO = new InformeAuditoriaDAO(db.getConnection());
    }

    @After
    public void tearDown() throws Exception {
        if (db != null) db.close();
        Files.deleteIfExists(tempDb);
    }

    @Test
    public void testGuardarYBuscarHallazgos() throws SQLException {
        int informeId = informeDAO.guardarInforme(
            new InformeAuditoria(50, "Test", List.of()), "a".repeat(64), "m", "v1"
        );

        List<Hallazgo> hallazgos = List.of(
            new Hallazgo("CRÍTICO", 1, "Error 1", "Fix 1"),
            new Hallazgo("ALTO", 2, "Error 2", "Fix 2"),
            new Hallazgo("BAJO", 3, "Error 3", "Fix 3")
        );
        hallazgoDAO.guardarHallazgos(informeId, hallazgos);

        List<Hallazgo> recuperados = hallazgoDAO.buscarPorInformeId(informeId);
        assertEquals(3, recuperados.size());
        assertEquals("CRÍTICO", recuperados.get(0).severidad());
    }

    @Test
    public void testBuscarHallazgosDeInformeSinHallazgos() throws SQLException {
        int informeId = informeDAO.guardarInforme(
            new InformeAuditoria(100, "Perfecto", List.of()), "b".repeat(64), "m", "v1"
        );
        assertTrue(hallazgoDAO.buscarPorInformeId(informeId).isEmpty());
    }

    @Test
    public void testEliminarHallazgosPorInformeId() throws SQLException {
        int informeId = informeDAO.guardarInforme(
            new InformeAuditoria(50, "Test", List.of()), "c".repeat(64), "m", "v1"
        );
        hallazgoDAO.guardarHallazgos(informeId, List.of(
            new Hallazgo("ALTO", 1, "Error", "Fix")
        ));

        hallazgoDAO.eliminarPorInformeId(informeId);
        assertTrue(hallazgoDAO.buscarPorInformeId(informeId).isEmpty());
    }

    @Test
    public void testHallazgosDeDiferentesInformesNoSeMezclan() throws SQLException {
        int id1 = informeDAO.guardarInforme(new InformeAuditoria(50, "A", List.of()), 
            "d".repeat(64), "m", "v1");
        int id2 = informeDAO.guardarInforme(new InformeAuditoria(60, "B", List.of()), 
            "e".repeat(64), "m", "v1");

        hallazgoDAO.guardarHallazgos(id1, List.of(
            new Hallazgo("ALTO", 1, "Error en A", "Fix A")
        ));
        hallazgoDAO.guardarHallazgos(id2, List.of(
            new Hallazgo("MEDIO", 2, "Error en B", "Fix B"),
            new Hallazgo("BAJO", 3, "Error en B2", "Fix B2")
        ));

        assertEquals(1, hallazgoDAO.buscarPorInformeId(id1).size());
        assertEquals(2, hallazgoDAO.buscarPorInformeId(id2).size());
    }

    /**
     * CORRECCIÓN P3: Verifica que el CHECK de severidad de la BD rechaza valores inválidos.
     */
    @Test(expected = SQLException.class)
    public void testSeveridadInvalidaRechazadaPorBD() throws SQLException {
        int informeId = informeDAO.guardarInforme(
            new InformeAuditoria(50, "Test", List.of()), "f".repeat(64), "m", "v1"
        );
        // Insertamos directamente para saltar validación Java
        Connection conn = db.getConnection();
        try (var ps = conn.prepareStatement(
                "INSERT INTO hallazgos (informe_id, severidad, linea, descripcion, recomendacion) VALUES (?, ?, ?, ?, ?)")) {
            ps.setInt(1, informeId);
            ps.setString(2, "SEVERIDAD_PROHIBIDA");
            ps.setInt(3, 1);
            ps.setString(4, "desc");
            ps.setString(5, "rec");
            ps.executeUpdate();
        }
    }

    /**
     * CORRECCIÓN P3: Verifica que el CHECK de línea rechaza valores negativos.
     */
    @Test(expected = SQLException.class)
    public void testLineaNegativaRechazadaPorBD() throws SQLException {
        int informeId = informeDAO.guardarInforme(
            new InformeAuditoria(50, "Test", List.of()), "g".repeat(64), "m", "v1"
        );
        Connection conn = db.getConnection();
        try (var ps = conn.prepareStatement(
                "INSERT INTO hallazgos (informe_id, severidad, linea, descripcion, recomendacion) VALUES (?, ?, ?, ?, ?)")) {
            ps.setInt(1, informeId);
            ps.setString(2, "ALTO");
            ps.setInt(3, -5);
            ps.setString(4, "desc");
            ps.setString(5, "rec");
            ps.executeUpdate();
        }
    }
}