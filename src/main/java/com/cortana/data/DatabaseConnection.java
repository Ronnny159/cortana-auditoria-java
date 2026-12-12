package com.cortana.data;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

public class DatabaseConnection implements AutoCloseable {

    private final String jdbcUrl;
    private Connection connection;

    public DatabaseConnection(String rutaBaseDatos) throws SQLException {
        this.jdbcUrl = "jdbc:sqlite:" + rutaBaseDatos;
        this.connection = DriverManager.getConnection(jdbcUrl);
        this.connection.setAutoCommit(true);
        try (Statement stmt = connection.createStatement()) {
            stmt.execute("PRAGMA foreign_keys = ON;");
        }
    }

    public void inicializarEsquema() throws SQLException {
        try (Statement stmt = connection.createStatement()) {
            // Tabla de informes con restricciones completas
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS informes_auditoria (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    hash_codigo TEXT NOT NULL 
                    CHECK(length(hash_codigo) = 64 AND hash_codigo NOT GLOB '*[^0-9a-f]*'),
                    puntuacion INTEGER NOT NULL CHECK(puntuacion BETWEEN 0 AND 100),
                    resumen TEXT NOT NULL CHECK(length(resumen) > 0),
                    modelo TEXT NOT NULL,
                    version_prompt TEXT,
                    fecha_creacion TEXT NOT NULL
                );
            """);

            // Tabla de hallazgos con CHECK de severidad
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS hallazgos (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    informe_id INTEGER NOT NULL,
                    severidad TEXT NOT NULL 
                        CHECK(severidad IN ('CRÍTICO','CRITICO','ALTO','MEDIO','BAJO')),
                    linea INTEGER NOT NULL CHECK(linea >= 0),
                    descripcion TEXT NOT NULL CHECK(length(descripcion) > 0),
                    recomendacion TEXT NOT NULL CHECK(length(recomendacion) > 0),
                    FOREIGN KEY (informe_id) 
                        REFERENCES informes_auditoria(id) 
                        ON DELETE CASCADE
                );
            """);

            // Índices para búsquedas frecuentes
            stmt.execute("""
                CREATE INDEX IF NOT EXISTS idx_informes_hash 
                ON informes_auditoria(hash_codigo);
            """);
            stmt.execute("""
                CREATE INDEX IF NOT EXISTS idx_informes_fecha 
                ON informes_auditoria(fecha_creacion);
            """);
            stmt.execute("""
                CREATE INDEX IF NOT EXISTS idx_hallazgos_informe 
                ON hallazgos(informe_id);
            """);
            stmt.execute("""
                CREATE INDEX IF NOT EXISTS idx_hallazgos_severidad 
                ON hallazgos(severidad);
            """);
        }
    }

    public Connection getConnection() {
        return connection;
    }

    public String getJdbcUrl() {
        return jdbcUrl;
    }

    @Override
    public void close() throws SQLException {
        if (connection != null && !connection.isClosed()) {
            connection.close();
        }
    }
}