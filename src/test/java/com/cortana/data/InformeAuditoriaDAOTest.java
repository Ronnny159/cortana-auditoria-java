package com.cortana.data;

import com.cortana.data.InformeAuditoriaDAO.InformeDetalle;
import com.cortana.data.InformeAuditoriaDAO.InformeResumen;
import com.cortana.modelo.Hallazgo;
import com.cortana.modelo.InformeAuditoria;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;

import static org.junit.Assert.*;

public class InformeAuditoriaDAOTest {

    // Hashes SHA-256 válidos (64 caracteres hex) para usar en tests
    private static final String HASH_1 = "a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2";
    private static final String HASH_2 = "b1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2";
    private static final String HASH_3 = "c1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2";
    private static final String HASH_4 = "d1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2";

    // ============================================================
    // TESTS ORIGINALES (ya pasaban)
    // ============================================================

    @Test
    public void testGuardarInformeYRecuperarlo() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        try (DatabaseConnection db = new DatabaseConnection(tempDb.toString())) {
            db.inicializarEsquema();
            InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());

            InformeAuditoria informe = new InformeAuditoria(
                    75, "Código aceptable",
                    List.of(new Hallazgo("MEDIO", 5, "Variable sin usar", "Eliminarla"))
            );

            int id = dao.guardarInforme(informe, HASH_1, "modelo-test", "v1");
            assertTrue("El ID debe ser positivo", id > 0);

            // CORRECCIÓN: usar buscarDetallePorId() para obtener metadatos completos
            InformeDetalle recuperado = dao.buscarDetallePorId(id);
            assertNotNull(recuperado);
            assertEquals(id, recuperado.id());
            assertEquals(75, recuperado.puntuacion());
            assertEquals("Código aceptable", recuperado.resumen());
            assertEquals(HASH_1, recuperado.hashCodigo());
            assertEquals("modelo-test", recuperado.modelo());
            assertEquals("v1", recuperado.versionPrompt());
            assertEquals(1, recuperado.hallazgos().size());
            assertEquals("MEDIO", recuperado.hallazgos().get(0).severidad());
        } finally {
            Files.deleteIfExists(tempDb);
        }
    }

    @Test
    public void testBuscarPorIdSimplificado() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        try (DatabaseConnection db = new DatabaseConnection(tempDb.toString())) {
            db.inicializarEsquema();
            InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());

            InformeAuditoria informe = new InformeAuditoria(
                    80, "Bien",
                    List.of(new Hallazgo("BAJO", 10, "Detalle", "Revisar"))
            );
            int id = dao.guardarInforme(informe, HASH_1, "modelo", "v1");

            // buscarPorId() retorna InformeAuditoria (sin metadatos)
            InformeAuditoria recuperado = dao.buscarPorId(id);
            assertNotNull(recuperado);
            assertEquals(80, recuperado.puntuacion());
            assertEquals("Bien", recuperado.resumen());
            assertEquals(1, recuperado.hallazgos().size());
        } finally {
            Files.deleteIfExists(tempDb);
        }
    }

    @Test
    public void testGuardarInformeSinHallazgos() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        try (DatabaseConnection db = new DatabaseConnection(tempDb.toString())) {
            db.inicializarEsquema();
            InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());

            InformeAuditoria informe = new InformeAuditoria(100, "Perfecto", List.of());
            int id = dao.guardarInforme(informe, HASH_2, "modelo", "v1");

            InformeDetalle recuperado = dao.buscarDetallePorId(id);
            assertNotNull(recuperado);
            assertEquals(0, recuperado.hallazgos().size());
        } finally {
            Files.deleteIfExists(tempDb);
        }
    }

    @Test(expected = SQLException.class)
    public void testGuardarInformeConHashInvalido() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        try (DatabaseConnection db = new DatabaseConnection(tempDb.toString())) {
            db.inicializarEsquema();
            InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());

            InformeAuditoria informe = new InformeAuditoria(100, "OK", List.of());
            dao.guardarInforme(informe, "hash-invalido", "modelo", "v1");
        } finally {
            Files.deleteIfExists(tempDb);
        }
    }

    @Test(expected = SQLException.class)
    public void testGuardarInformeConPuntuacionNegativa() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        try (DatabaseConnection db = new DatabaseConnection(tempDb.toString())) {
            db.inicializarEsquema();
            InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());

            InformeAuditoria informe = new InformeAuditoria(-10, "Malo", List.of());
            dao.guardarInforme(informe, HASH_1, "modelo", "v1");
        } finally {
            Files.deleteIfExists(tempDb);
        }
    }

    @Test(expected = SQLException.class)
    public void testGuardarInformeConPuntuacionMayorA100() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        try (DatabaseConnection db = new DatabaseConnection(tempDb.toString())) {
            db.inicializarEsquema();
            InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());

            InformeAuditoria informe = new InformeAuditoria(150, "Imposible", List.of());
            dao.guardarInforme(informe, HASH_1, "modelo", "v1");
        } finally {
            Files.deleteIfExists(tempDb);
        }
    }

    @Test
    public void testBuscarPorIdInexistenteRetornaNull() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        try (DatabaseConnection db = new DatabaseConnection(tempDb.toString())) {
            db.inicializarEsquema();
            InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());

            // buscarPorId() retorna InformeAuditoria (null si no existe)
            InformeAuditoria resultado = dao.buscarPorId(99999);
            assertNull("Buscar ID inexistente debe retornar null", resultado);

            // buscarDetallePorId() retorna InformeDetalle (null si no existe)
            InformeDetalle detalle = dao.buscarDetallePorId(99999);
            assertNull("Buscar detalle de ID inexistente debe retornar null", detalle);
        } finally {
            Files.deleteIfExists(tempDb);
        }
    }

    // ============================================================
    // TESTS NUEVOS — Bloque 5.2 (Historial)
    // ============================================================

    /**
     * Prueba: listar informes sin filtro (retorna List<InformeResumen>).
     */
    @Test
    public void testListarInformesSinFiltro() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        try (DatabaseConnection db = new DatabaseConnection(tempDb.toString())) {
            db.inicializarEsquema();
            InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());

            dao.guardarInforme(new InformeAuditoria(90, "Excelente", List.of()),
                    HASH_1, "modelo", "v1");
            dao.guardarInforme(new InformeAuditoria(50, "Regular", List.of()),
                    HASH_2, "modelo", "v1");

            List<InformeResumen> todos = dao.listarInformes();
            assertEquals("Debe listar los 2 informes", 2, todos.size());
            // Orden por ID descendente: el último insertado primero
            assertEquals(50, todos.get(0).puntuacion());
            assertEquals(90, todos.get(1).puntuacion());
        } finally {
            Files.deleteIfExists(tempDb);
        }
    }

    /**
     * Prueba: listar informes con filtro de puntuación mínima (retorna List<InformeDetalle>).
     */
    @Test
    public void testListarInformesConFiltro() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        try (DatabaseConnection db = new DatabaseConnection(tempDb.toString())) {
            db.inicializarEsquema();
            InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());

            // Insertar 3 informes con diferentes puntuaciones
            dao.guardarInforme(new InformeAuditoria(90, "Excelente", List.of()),
                    HASH_1, "modelo", "v1");
            dao.guardarInforme(new InformeAuditoria(50, "Regular", List.of()),
                    HASH_2, "modelo", "v1");
            dao.guardarInforme(new InformeAuditoria(20, "Malo", List.of()),
                    HASH_3, "modelo", "v1");

            // Listar todos (puntuación >= 0)
            List<InformeDetalle> todos = dao.listarInformes(0);
            assertEquals("Debe listar los 3 informes", 3, todos.size());

            // Filtrar por puntuación >= 50
            List<InformeDetalle> filtrados = dao.listarInformes(50);
            assertEquals("Debe listar 2 informes con puntuación >= 50", 2, filtrados.size());

            // Filtrar por puntuación >= 100
            List<InformeDetalle> altos = dao.listarInformes(100);
            assertEquals("No debe haber informes con puntuación >= 100", 0, altos.size());
        } finally {
            Files.deleteIfExists(tempDb);
        }
    }

    /**
     * Prueba: listarInformes(int) debe incluir hallazgos completos.
     */
    @Test
    public void testListarInformesIncluyeHallazgos() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        try (DatabaseConnection db = new DatabaseConnection(tempDb.toString())) {
            db.inicializarEsquema();
            InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());

            List<Hallazgo> hallazgos = List.of(
                new Hallazgo("CRÍTICO", 1, "Error grave", "Reescribir"),
                new Hallazgo("ALTO", 5, "Warning", "Revisar")
            );
            dao.guardarInforme(new InformeAuditoria(60, "Con hallazgos", hallazgos),
                    HASH_1, "modelo", "v1");

            List<InformeDetalle> informes = dao.listarInformes(0);
            assertEquals(1, informes.size());
            assertEquals("Debe traer los 2 hallazgos completos",
                    2, informes.get(0).hallazgos().size());
            assertEquals("CRÍTICO", informes.get(0).hallazgos().get(0).severidad());
        } finally {
            Files.deleteIfExists(tempDb);
        }
    }

    /**
     * Prueba: eliminar informe debe eliminar también sus hallazgos (cascade manual).
     */
    @Test
    public void testEliminarInformeCascade() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        try (DatabaseConnection db = new DatabaseConnection(tempDb.toString())) {
            db.inicializarEsquema();
            InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());

            // Insertar informe con hallazgos
            List<Hallazgo> hallazgos = List.of(
                new Hallazgo("CRÍTICO", 1, "Error", "Fix"),
                new Hallazgo("ALTO", 2, "Warning", "Review")
            );
            int id = dao.guardarInforme(
                new InformeAuditoria(75, "Test", hallazgos), HASH_4, "modelo", "v1"
            );

            // Verificar que existe
            List<InformeDetalle> antes = dao.listarInformes(0);
            assertEquals("Debe haber 1 informe", 1, antes.size());
            assertEquals("Debe tener 2 hallazgos", 2, antes.get(0).hallazgos().size());

            // Eliminar
            boolean eliminado = dao.eliminarInforme(id);
            assertTrue("Debe retornar true al eliminar", eliminado);

            // Verificar que se eliminó
            List<InformeDetalle> despues = dao.listarInformes(0);
            assertEquals("No debe quedar ningún informe", 0, despues.size());
        } finally {
            Files.deleteIfExists(tempDb);
        }
    }

    /**
     * Prueba: eliminar un informe inexistente retorna false (no lanza excepción).
     * Este comportamiento es correcto: eliminar algo que no existe no es error.
     */
    @Test
    public void testEliminarInformeInexistenteRetornaFalse() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        try (DatabaseConnection db = new DatabaseConnection(tempDb.toString())) {
            db.inicializarEsquema();
            InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());

            // Intentar eliminar un ID que no existe
            boolean resultado = dao.eliminarInforme(99999);
            assertFalse("Eliminar informe inexistente debe retornar false", resultado);
        } finally {
            Files.deleteIfExists(tempDb);
        }
    }
}