package com.cortana;

import com.cortana.business.OllamaClient;
import com.cortana.modelo.InformeAuditoria;
import com.cortana.modelo.Hallazgo;

import java.io.IOException;

public class App {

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
            
            System.out.println("[ANÁLISIS] Procesando código... (esto puede tardar unos segundos)");
            
            InformeAuditoria informe = client.auditarCodigo(codigoParaAuditar);
            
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
            
            System.out.println("================================");
            System.out.println("   AUDITORÍA FINALIZADA");
            System.out.println("================================");

        } catch (IOException e) {
            System.err.println("\n[ERROR DE SISTEMA] Fallo en el motor de auditoría:");
            System.err.println(e.getMessage());
            if (e.getCause() != null) {
                System.err.println("Causa raíz: " + e.getCause().getMessage());
            }
            System.err.println("\nEste error es del sistema de interpretación, no del código auditado.");
        } catch (InterruptedException e) {
            System.err.println("\n[ERROR] La auditoría fue interrumpida.");
            Thread.currentThread().interrupt();
        }
    }
}