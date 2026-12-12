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

public class InformeAuditoriaDAOTest {

    private DatabaseConnection db;
    private InformeAuditoriaDAO dao;
    private Path tempDb;

    @Before
    public void setUp() throws SQLException, IOException {
        // Base de datos temporal para no tocar la real
        tempDb = Files.createTempFile("cortana-test-", ".db");
        db = new DatabaseConnection(tempDb.toString());
        db.inicializarEsquema();
        dao = new InformeAuditoriaDAO(db.getConnection());
    }

    @After
    public void tearDown() throws Exception {
        if (db != null) db.close();
        Files.deleteIfExists(tempDb);
    }

    @Test
    public void testGuardarYRecuperarInforme() throws SQLException {
        InformeAuditoria informe = new InformeAuditoria(
            75, 
            "Código aceptable", 
            List.of(new Hallazgo("MEDIO", 5, "Variable sin usar", "Eliminarla"))
        );
        String hash = "abc123";

        int id = dao.guardarInforme(informe, hash);
        assertTrue(id > 0);

        InformeAuditoria recuperado = dao.buscarPorId(id);
        assertNotNull(recuperado);
        assertEquals(75, recuperado.puntuacion());
        assertEquals("Código aceptable", recuperado.resumen());
        assertEquals(1, recuperado.hallazgos().size());
        assertEquals("MEDIO", recuperado.hallazgos().get(0).severidad());
    }

    @Test
    public void testGuardarInformeSinHallazgos() throws SQLException {
        InformeAuditoria informe = new InformeAuditoria(100, "Perfecto", List.of());
        int id = dao.guardarInforme(informe, "hash1");
        
        InformeAuditoria recuperado = dao.buscarPorId(id);
        assertNotNull(recuperado);
        assertTrue(recuperado.hallazgos().isEmpty());
    }

    @Test
    public void testListarInformes() throws SQLException {
        dao.guardarInforme(new InformeAuditoria(50, "Informe 1", List.of()), "h1");
        dao.guardarInforme(new InformeAuditoria(80, "Informe 2", List.of()), "h2");

        List<InformeAuditoriaDAO.InformeResumen> lista = dao.listarInformes();
        assertEquals(2, lista.size());
        // Ordenados por id DESC
        assertEquals("Informe 2", lista.get(0).resumen());
        assertEquals("Informe 1", lista.get(1).resumen());
    }

    @Test
    public void testEliminarInformeEliminaHallazgos() throws SQLException {
        InformeAuditoria informe = new InformeAuditoria(
            30, "Malo", 
            List.of(new Hallazgo("CRÍTICO", 1, "Error", "Fix"),
                    new Hallazgo("ALTO", 2, "Error2", "Fix2"))
        );
        int id = dao.guardarInforme(informe, "hash");

        // Verificar que existen los hallazgos
        assertEquals(2, dao.buscarPorId(id).hallazgos().size());

        // Eliminar
        dao.eliminarInforme(id);

        // Verificar que ya no existe
        assertNull(dao.buscarPorId(id));
    }

    @Test(expected = SQLException.class)
    public void testEliminarInformeInexistenteLanzaExcepcion() throws SQLException {
        dao.eliminarInforme(9999);
    }

    @Test
    public void testBuscarInformeInexistenteDevuelveNull() throws SQLException {
        assertNull(dao.buscarPorId(9999));
    }
}