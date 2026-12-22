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

    // ============================================================
    // TESTS DE OPTIMIZACIÓN JOIN (Bloque 5.4 — Corrección N+1)
    // ============================================================

    /**
     * FASE 5.4: Verifica que el JOIN agrupa correctamente los hallazgos por informe.
     * Inserta 3 informes con diferente cantidad de hallazgos y verifica que
     * cada InformeDetalle trae exactamente sus hallazgos (ni más ni menos).
     */
    @Test
    public void testListarInformesConJoinAgrupaHallazgosCorrectamente() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        try (DatabaseConnection db = new DatabaseConnection(tempDb.toString())) {
            db.inicializarEsquema();
            InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());

            // Informe 1: 3 hallazgos
            dao.guardarInforme(
                new InformeAuditoria(90, "Excelente", List.of(
                    new Hallazgo("CRÍTICO", 1, "P1", "S1"),
                    new Hallazgo("ALTO", 2, "P2", "S2"),
                    new Hallazgo("MEDIO", 3, "P3", "S3")
                )), HASH_1, "modelo", "v1");

            // Informe 2: 1 hallazgo
            dao.guardarInforme(
                new InformeAuditoria(70, "Bien", List.of(
                    new Hallazgo("BAJO", 5, "P4", "S4")
                )), HASH_2, "modelo", "v1");

            // Informe 3: 0 hallazgos
            dao.guardarInforme(
                new InformeAuditoria(50, "Regular", List.of()), HASH_3, "modelo", "v1");

            List<InformeDetalle> informes = dao.listarInformes(0);
            assertEquals("Deben listarse los 3 informes", 3, informes.size());

            // Verificar que cada informe tiene sus hallazgos correctos
            // (el orden es DESC por fecha, así que el último insertado va primero)
            InformeDetalle ultimo = informes.get(0);
            assertEquals(HASH_3, ultimo.hashCodigo());
            assertEquals(0, ultimo.hallazgos().size());

            InformeDetalle medio = informes.get(1);
            assertEquals(HASH_2, medio.hashCodigo());
            assertEquals(1, medio.hallazgos().size());
            assertEquals("BAJO", medio.hallazgos().get(0).severidad());

            InformeDetalle primero = informes.get(2);
            assertEquals(HASH_1, primero.hashCodigo());
            assertEquals(3, primero.hallazgos().size());
            assertEquals("CRÍTICO", primero.hallazgos().get(0).severidad());
            assertEquals("ALTO", primero.hallazgos().get(1).severidad());
            assertEquals("MEDIO", primero.hallazgos().get(2).severidad());
        } finally {
            Files.deleteIfExists(tempDb);
        }
    }

    /**
     * FASE 5.4: Verifica que buscarDetallePorId() también usa JOIN (1 sola consulta).
     */
    @Test
    public void testBuscarDetallePorIdConJoin() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        try (DatabaseConnection db = new DatabaseConnection(tempDb.toString())) {
            db.inicializarEsquema();
            InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());

            List<Hallazgo> hallazgos = List.of(
                new Hallazgo("ALTO", 10, "Problema X", "Solución X"),
                new Hallazgo("MEDIO", 20, "Problema Y", "Solución Y")
            );
            int id = dao.guardarInforme(
                new InformeAuditoria(80, "Resumen test", hallazgos), HASH_1, "modelo", "v1");

            InformeDetalle detalle = dao.buscarDetallePorId(id);
            assertNotNull(detalle);
            assertEquals(id, detalle.id());
            assertEquals(80, detalle.puntuacion());
            assertEquals("Resumen test", detalle.resumen());
            assertEquals(HASH_1, detalle.hashCodigo());
            assertEquals("modelo", detalle.modelo());
            assertEquals("v1", detalle.versionPrompt());
            assertEquals(2, detalle.hallazgos().size());
            assertEquals("ALTO", detalle.hallazgos().get(0).severidad());
            assertEquals("MEDIO", detalle.hallazgos().get(1).severidad());
        } finally {
            Files.deleteIfExists(tempDb);
        }
    }

    /**
     * FASE 5.4: Verifica que buscarPorHashYModelo() también usa JOIN.
     */
    @Test
    public void testBuscarPorHashYModeloConJoin() throws Exception {
        Path tempDb = Files.createTempFile("cortana-test-", ".db");
        try (DatabaseConnection db = new DatabaseConnection(tempDb.toString())) {
            db.inicializarEsquema();
            InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());

            List<Hallazgo> hallazgos = List.of(
                new Hallazgo("CRÍTICO", 1, "Bug", "Fix"),
                new Hallazgo("ALTO", 2, "Otro bug", "Otra solución")
            );
            dao.guardarInforme(
                new InformeAuditoria(60, "Resumen caché", hallazgos), HASH_1, "mi-modelo", "v2");

            // Buscar con la misma combinación hash+modelo+prompt
            InformeDetalle cache = dao.buscarPorHashYModelo(HASH_1, "mi-modelo", "v2");
            assertNotNull("Debe encontrar el informe en caché", cache);
            assertEquals(60, cache.puntuacion());
            assertEquals("La caché debe recuperar todos los hallazgos", 2, cache.hallazgos().size());
            assertEquals("CRÍTICO", cache.hallazgos().get(0).severidad());
            assertEquals("ALTO", cache.hallazgos().get(1).severidad());

            // Buscar con modelo diferente → no debe encontrar
            InformeDetalle cacheMiss = dao.buscarPorHashYModelo(HASH_1, "otro-modelo", "v2");
            assertNull("No debe encontrar con modelo diferente", cacheMiss);
        } finally {
            Files.deleteIfExists(tempDb);
        }
    }
}