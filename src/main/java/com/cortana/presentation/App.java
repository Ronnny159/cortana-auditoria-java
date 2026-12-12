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

    public static void main(String[] args) {
        String url = "http://localhost:11434";
        String model = "qwen2.5-coder:7b-instruct-q4_K_M";

        OllamaClient client = new OllamaClient(url, model);

        String codigoParaAuditar = """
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

        try {
            System.out.println("================================");
            System.out.println("   CORTANA - INICIANDO AUDITORÍA");
            System.out.println("================================\n");

            // 1. Asegurar que existe el directorio data/
            Path dbFile = Path.of(DB_PATH);
            Files.createDirectories(dbFile.getParent());

            // 2. Conectar con la base de datos e inicializar esquema
            try (DatabaseConnection db = new DatabaseConnection(DB_PATH)) {
                db.inicializarEsquema();
                System.out.println("[PERSISTENCIA] Base de datos conectada: " + DB_PATH);

                // 3. Calcular hash del código
                String hash = HashUtil.sha256(codigoParaAuditar);
                System.out.println("[HASH] SHA-256 del código: " + hash.substring(0, 16) + "...");

                // 4. Ejecutar auditoría con Ollama
                System.out.println("\n[ANÁLISIS] Procesando código con IA... (puede tardar)");
                InformeAuditoria informe = client.auditarCodigo(codigoParaAuditar);

                // 5. Mostrar informe en consola
                System.out.println("\n[INFORME DE AUDITORÍA]");
                System.out.println("Puntuación general: " + informe.puntuacion() + "/100");
                System.out.println("Resumen: " + informe.resumen());
                System.out.println("\n[HALLAZGOS] (" + informe.hallazgos().size() + " encontrados)");

                for (Hallazgo h : informe.hallazgos()) {
                    System.out.println("  - [" + h.severidad() + "] Línea ~" + h.linea());
                    System.out.println("    Problema: " + h.descripcion());
                    System.out.println("    Solución: " + h.recomendacion());
                    System.out.println();
                }

                // 6. Persistir en SQLite
                InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());
                int id = dao.guardarInforme(informe, hash);
                System.out.println("[PERSISTENCIA] Informe guardado con ID=" + id);

                // 7. Verificar que se guardó correctamente
                InformeAuditoria recuperado = dao.buscarPorId(id);
                System.out.println("[PERSISTENCIA] Verificación: informe recuperado con " 
                        + recuperado.hallazgos().size() + " hallazgos");

                // 8. Listar todos los informes guardados
                System.out.println("\n[HISTORIAL] Informes en base de datos:");
                List<InformeAuditoriaDAO.InformeResumen> historial = dao.listarInformes();
                for (InformeAuditoriaDAO.InformeResumen r : historial) {
                    System.out.println("  ID=" + r.id() + " | Puntuación=" + r.puntuacion() 
                            + " | Hash=" + r.hashCodigo().substring(0, 16) + "..." 
                            + " | Fecha=" + r.fechaCreacion());
                }
            }

            System.out.println("\n================================");
            System.out.println("   AUDITORÍA FINALIZADA");
            System.out.println("================================");

        } catch (IOException e) {
            System.err.println("\n[ERROR DE SISTEMA] Fallo en el motor de auditoría:");
            System.err.println(e.getMessage());
            if (e.getCause() != null) {
                System.err.println("Causa raíz: " + e.getCause().getMessage());
            }
        } catch (SQLException e) {
            System.err.println("\n[ERROR DE BASE DE DATOS]:");
            System.err.println(e.getMessage());
        } catch (InterruptedException e) {
            System.err.println("\n[ERROR] La auditoría fue interrumpida.");
            Thread.currentThread().interrupt();
        }
    }
}