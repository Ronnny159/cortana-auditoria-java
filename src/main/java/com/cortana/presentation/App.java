package com.cortana.presentation;

import com.cortana.business.OllamaClient;
import com.cortana.data.DatabaseConnection;
import com.cortana.data.InformeAuditoriaDAO;
import com.cortana.modelo.Hallazgo;
import com.cortana.modelo.InformeAuditoria;
import com.cortana.util.HashUtil;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;

public class App {

    private static final String DB_PATH = "data/cortana.db";
    private static final String MODELO_USADO = "qwen2.5-coder:7b-instruct-q4_K_M";
    private static final String VERSION_PROMPT = "fase3-v1";

    // TODO P5: Este código es de demostración. En fases posteriores se permitirá
    // introducir código arbitrario desde archivo o entrada de usuario.
    private static final String CODIGO_DEMO = """
            import java.sql.*;
            public class UsuarioDAO {
                public void buscarUsuario(String nombre) {
                    Connection conn = null;
                    try {
                        conn = DriverManager.getConnection("jdbc:sqlite:test.db");
                        Statement stmt = conn.createStatement();
                        String query = "SELECT * FROM usuarios WHERE nombre = '" + nombre + "'";
                        ResultSet rs = stmt.executeQuery(query);
                        while(rs.next()) {
                            System.out.println(rs.getString("nombre"));
                        }
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                }
            }
            """;

    public static void main(String[] args) {
        String url = "http://localhost:11434";
        OllamaClient client = new OllamaClient(url, MODELO_USADO);

        try {
            System.out.println("================================");
            System.out.println("   CORTANA - INICIANDO AUDITORÍA");
            System.out.println("================================\n");

            // 1. Calcular hash del código (sin abrir BD todavía)
            String hash = HashUtil.sha256(CODIGO_DEMO);
            System.out.println("[HASH] SHA-256: " + hash.substring(0, 16) + "...");

            // 2. Ejecutar auditoría con Ollama (sin abrir BD todavía)
            System.out.println("\n[ANÁLISIS] Procesando código con IA... (puede tardar)");
            InformeAuditoria informe = client.auditarCodigo(CODIGO_DEMO);

            // 3. Mostrar informe en consola
            System.out.println("\n[INFORME DE AUDITORÍA]");
            System.out.println("Puntuación: " + informe.puntuacion() + "/100");
            System.out.println("Resumen: " + informe.resumen());
            System.out.println("\n[HALLAZGOS] (" + informe.hallazgos().size() + ")");
            for (Hallazgo h : informe.hallazgos()) {
                System.out.println("  - [" + h.severidad() + "] Línea ~" + h.linea());
                System.out.println("    Problema: " + h.descripcion());
                System.out.println("    Solución: " + h.recomendacion());
                System.out.println();
            }

            // 4. AHORA SÍ abrimos la conexión SQLite (solo para guardar)
            Path dbFile = Path.of(DB_PATH);
            Files.createDirectories(dbFile.getParent());

            try (DatabaseConnection db = new DatabaseConnection(DB_PATH)) {
                db.inicializarEsquema();
                System.out.println("[PERSISTENCIA] BD conectada: " + DB_PATH);

                InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());
                int id = dao.guardarInforme(informe, hash, MODELO_USADO, VERSION_PROMPT);
                System.out.println("[PERSISTENCIA] Informe guardado con ID=" + id);

                // 5. Verificar recuperación completa con metadatos
                InformeAuditoriaDAO.InformeDetalle recuperado = dao.buscarDetallePorId(id);
                System.out.println("\n[VERIFICACIÓN] Informe recuperado:");
                System.out.println("  Modelo: " + recuperado.modelo());
                System.out.println("  Prompt: " + recuperado.versionPrompt());
                System.out.println("  Fecha:  " + recuperado.fechaCreacion());
                System.out.println("  Hallazgos: " + recuperado.hallazgos().size());

                // 6. Historial completo
                System.out.println("\n[HISTORIAL] Informes en BD:");
                List<InformeAuditoriaDAO.InformeResumen> historial = dao.listarInformes();
                for (InformeAuditoriaDAO.InformeResumen r : historial) {
                    System.out.println("  ID=" + r.id() 
                            + " | Pts=" + r.puntuacion() 
                            + " | Modelo=" + r.modelo()
                            + " | Hash=" + r.hashCodigo().substring(0, 8) + "..."
                            + " | Fecha=" + r.fechaCreacion());
                }
            }

            System.out.println("\n================================");
            System.out.println("   AUDITORÍA FINALIZADA");
            System.out.println("================================");

        } catch (IOException e) {
            System.err.println("\n[ERROR DE SISTEMA] Fallo en el motor de auditoría:");
            System.err.println(e.getMessage());
        } catch (SQLException e) {
            System.err.println("\n[ERROR DE BASE DE DATOS]:");
            System.err.println(e.getMessage());
        } catch (InterruptedException e) {
            System.err.println("\n[ERROR] Auditoría interrumpida.");
            Thread.currentThread().interrupt();
        }
    }
}