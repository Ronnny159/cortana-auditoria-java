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

public class InformeAuditoriaDAOTest {

    private DatabaseConnection db;
    private InformeAuditoriaDAO dao;
    private Path tempDb;

    @Before
    public void setUp() throws SQLException, IOException {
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
    public void testGuardarYRecuperarDetalleCompleto() throws SQLException {
        InformeAuditoria informe = new InformeAuditoria(
            75, "Código aceptable", 
            List.of(new Hallazgo("MEDIO", 5, "Variable sin usar", "Eliminarla"))
        );
        String hash = "a".repeat(64);

        int id = dao.guardarInforme(informe, hash, "qwen2.5", "fase3-v1");
        assertTrue(id > 0);

        InformeAuditoriaDAO.InformeDetalle detalle = dao.buscarDetallePorId(id);
        assertNotNull(detalle);
        assertEquals(id, detalle.id());
        assertEquals(hash, detalle.hashCodigo());
        assertEquals(75, detalle.puntuacion());
        assertEquals("Código aceptable", detalle.resumen());
        assertEquals("qwen2.5", detalle.modelo());
        assertEquals("fase3-v1", detalle.versionPrompt());
        assertNotNull(detalle.fechaCreacion());
        assertEquals(1, detalle.hallazgos().size());
    }

    @Test
    public void testGuardarInformeSinHallazgos() throws SQLException {
        int id = dao.guardarInforme(
            new InformeAuditoria(100, "Perfecto", List.of()), 
            "b".repeat(64), "modelo", "v1"
        );
        InformeAuditoria recuperado = dao.buscarPorId(id);
        assertNotNull(recuperado);
        assertTrue(recuperado.hallazgos().isEmpty());
    }

    @Test
    public void testListarInformes() throws SQLException {
        dao.guardarInforme(new InformeAuditoria(50, "Informe 1", List.of()), 
            "c".repeat(64), "m1", "v1");
        dao.guardarInforme(new InformeAuditoria(80, "Informe 2", List.of()), 
            "d".repeat(64), "m2", "v1");

        List<InformeAuditoriaDAO.InformeResumen> lista = dao.listarInformes();
        assertEquals(2, lista.size());
        assertEquals("Informe 2", lista.get(0).resumen());
    }

    /**
     * CORRECCIÓN P3: Prueba de ROLLBACK.
     * Simula un fallo durante la inserción de hallazgos forzando una severidad inválida
     * a nivel de BD (violando el CHECK).
     */
    @Test
    public void testRollbackCuandoFallaInsercionDeHallazgos() throws Exception {
        // Insertamos manualmente un informe "huérfano" para luego forzar un fallo
        // y verificar que no queda basura.
        Connection conn = db.getConnection();
        int contadorAntes = contarInformes(conn);

        // Intentamos guardar un informe con un hallazgo que violará el CHECK de severidad
        // al insertarse directamente (simulamos fallo inyectando SQL inválido vía DAO corrupto)
        // En este caso, usamos un enfoque más directo: forzamos excepción en el DAO.
        
        // Estrategia: creamos un DAO con conexión en modo que rechace severidad inválida
        InformeAuditoria informe = new InformeAuditoria(
            50, "Test rollback",
            List.of(new Hallazgo("SEVERIDAD_INVALIDA", 1, "desc", "rec"))
        );

        SQLException thrown = assertThrows(SQLException.class, () -> {
            dao.guardarInforme(informe, "e".repeat(64), "modelo", "v1");
        });

        // Verificamos que NO quedó ningún informe huérfano
        assertEquals(contadorAntes, contarInformes(conn));
        assertTrue(thrown.getMessage().contains("CHECK") || thrown.getMessage().contains("severidad"));
    }

    /**
     * CORRECCIÓN P3: Prueba de ELIMINACIÓN EN CASCADA.
     * Al borrar un informe, sus hallazgos deben desaparecer automáticamente.
     */
    @Test
    public void testEliminarInformeEliminaHallazgosEnCascada() throws SQLException {
        InformeAuditoria informe = new InformeAuditoria(
            30, "Malo", 
            List.of(
                new Hallazgo("CRÍTICO", 1, "Error", "Fix"),
                new Hallazgo("ALTO", 2, "Error2", "Fix2")
            )
        );
        int id = dao.guardarInforme(informe, "f".repeat(64), "modelo", "v1");

        // Verificar que los hallazgos existen
        assertEquals(2, dao.buscarPorId(id).hallazgos().size());

        // Eliminar el informe
        dao.eliminarInforme(id);

        // Verificar cascada: el informe ya no existe
        assertNull(dao.buscarPorId(id));

        // Verificar cascada directa en BD: no debe haber hallazgos huérfanos
        Connection conn = db.getConnection();
        try (Statement stmt = conn.createStatement();
             var rs = stmt.executeQuery("SELECT COUNT(*) FROM hallazgos WHERE informe_id = " + id)) {
            rs.next();
            assertEquals(0, rs.getInt(1));
        }
    }

    @Test(expected = SQLException.class)
    public void testEliminarInformeInexistenteLanzaExcepcion() throws SQLException {
        dao.eliminarInforme(9999);
    }

    @Test
    public void testBuscarInformeInexistenteDevuelveNull() throws SQLException {
        assertNull(dao.buscarPorId(9999));
    }

    /**
     * Prueba de restricción CHECK: puntuación fuera de rango debe ser rechazada por la BD.
     */
    @Test(expected = SQLException.class)
    public void testPuntuacionFueraDeRangoRechazadaPorBD() throws SQLException {
        // Insertamos directamente para saltar la validación de Java
        Connection conn = db.getConnection();
        try (var ps = conn.prepareStatement(
                "INSERT INTO informes_auditoria (hash_codigo, puntuacion, resumen, modelo, fecha_creacion) VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, "a".repeat(64));
            ps.setInt(2, 150); // Fuera de rango
            ps.setString(3, "Test");
            ps.setString(4, "modelo");
            ps.setString(5, "2026-01-01");
            ps.executeUpdate();
        }
    }

    private int contarInformes(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement();
             var rs = stmt.executeQuery("SELECT COUNT(*) FROM informes_auditoria")) {
            rs.next();
            return rs.getInt(1);
        }
    }
    /**
     * P3: Demuestra que los datos persisten después de cerrar y reabrir la conexión.
     * Este es el criterio P3-11 del checklist de Fase 3.
     */
    @Test
    public void testPersistenciaTrasCerrarYReabrirConexion() throws Exception {
        Path tempDb = Files.createTempFile("cortana-persist-", ".db");
        
        try {
            // 1. Primera conexión: guardar informe
            DatabaseConnection db1 = new DatabaseConnection(tempDb.toString());
            db1.inicializarEsquema();
            InformeAuditoriaDAO dao1 = new InformeAuditoriaDAO(db1.getConnection());
            
            int id = dao1.guardarInforme(
                new InformeAuditoria(85, "Informe persistente", 
                    List.of(new Hallazgo("BAJO", 1, "Detalle menor", "Revisar"))),
                "a".repeat(64), "modelo-test", "v1"
            );
            assertTrue(id > 0);
            db1.close();
            
            // 2. Segunda conexión: recuperar (simula reinicio de Cortana)
            DatabaseConnection db2 = new DatabaseConnection(tempDb.toString());
            db2.inicializarEsquema();
            InformeAuditoriaDAO dao2 = new InformeAuditoriaDAO(db2.getConnection());
            
            InformeAuditoriaDAO.InformeDetalle detalle = dao2.buscarDetallePorId(id);
            
            assertNotNull("El informe debe persistir tras cerrar la conexión", detalle);
            assertEquals(85, detalle.puntuacion());
            assertEquals("Informe persistente", detalle.resumen());
            assertEquals("modelo-test", detalle.modelo());
            assertEquals("v1", detalle.versionPrompt());
            assertEquals("a".repeat(64), detalle.hashCodigo());
            assertNotNull(detalle.fechaCreacion());
            assertEquals(1, detalle.hallazgos().size());
            assertEquals("BAJO", detalle.hallazgos().get(0).severidad());
            
            db2.close();
        } finally {
            Files.deleteIfExists(tempDb);
        }
    }
}