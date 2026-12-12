package com.cortana.data;

import com.cortana.modelo.Hallazgo;
import com.cortana.modelo.InformeAuditoria;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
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
            new InformeAuditoria(50, "Test", List.of()), "hash"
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
        assertEquals("ALTO", recuperados.get(1).severidad());
        assertEquals("BAJO", recuperados.get(2).severidad());
    }

    @Test
    public void testBuscarHallazgosDeInformeSinHallazgos() throws SQLException {
        int informeId = informeDAO.guardarInforme(
            new InformeAuditoria(100, "Perfecto", List.of()), "hash"
        );

        List<Hallazgo> recuperados = hallazgoDAO.buscarPorInformeId(informeId);
        assertTrue(recuperados.isEmpty());
    }

    @Test
    public void testEliminarHallazgosPorInformeId() throws SQLException {
        int informeId = informeDAO.guardarInforme(
            new InformeAuditoria(50, "Test", List.of()), "hash"
        );
        hallazgoDAO.guardarHallazgos(informeId, List.of(
            new Hallazgo("ALTO", 1, "Error", "Fix")
        ));

        hallazgoDAO.eliminarPorInformeId(informeId);

        List<Hallazgo> recuperados = hallazgoDAO.buscarPorInformeId(informeId);
        assertTrue(recuperados.isEmpty());
    }

    @Test
    public void testHallazgosDeDiferentesInformesNoSeMezclan() throws SQLException {
        int id1 = informeDAO.guardarInforme(new InformeAuditoria(50, "A", List.of()), "h1");
        int id2 = informeDAO.guardarInforme(new InformeAuditoria(60, "B", List.of()), "h2");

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
}