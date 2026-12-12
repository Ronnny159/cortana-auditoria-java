package com.cortana.data;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

public class DatabaseConnection implements AutoCloseable {

    private final String jdbcUrl;
    private Connection connection;

    /**
     * Crea una conexión a la base de datos en la ruta especificada.
     * Si la base de datos no existe, SQLite la crea automáticamente.
     */
    public DatabaseConnection(String rutaBaseDatos) throws SQLException {
        this.jdbcUrl = "jdbc:sqlite:" + rutaBaseDatos;
        this.connection = DriverManager.getConnection(jdbcUrl);
        this.connection.setAutoCommit(true);
        // Activar claves foráneas (SQLite las tiene desactivadas por defecto)
        try (Statement stmt = connection.createStatement()) {
            stmt.execute("PRAGMA foreign_keys = ON;");
        }
    }

    /**
     * Inicializa el esquema de la base de datos (tablas).
     * Es idempotente: se puede llamar varias veces sin efecto secundario.
     */
    public void inicializarEsquema() throws SQLException {
        try (Statement stmt = connection.createStatement()) {
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS informes_auditoria (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    hash_codigo TEXT NOT NULL,
                    puntuacion INTEGER NOT NULL CHECK(puntuacion >= 0 AND puntuacion <= 100),
                    resumen TEXT NOT NULL,
                    fecha_creacion TEXT NOT NULL
                );
            """);

            stmt.execute("""
                CREATE TABLE IF NOT EXISTS hallazgos (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    informe_id INTEGER NOT NULL,
                    severidad TEXT NOT NULL,
                    linea INTEGER NOT NULL CHECK(linea >= 0),
                    descripcion TEXT NOT NULL,
                    recomendacion TEXT NOT NULL,
                    FOREIGN KEY (informe_id) 
                        REFERENCES informes_auditoria(id) 
                        ON DELETE CASCADE
                );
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