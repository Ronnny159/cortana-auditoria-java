package com.cortana.data;

import com.cortana.modelo.Hallazgo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public class HallazgoDAO {

    private final Connection connection;

    public HallazgoDAO(Connection connection) {
        this.connection = connection;
    }

    /**
     * Guarda una lista de hallazgos asociados a un informe.
     * Debe llamarse dentro de una transacción iniciada externamente.
     */
    public void guardarHallazgos(int informeId, List<Hallazgo> hallazgos) throws SQLException {
        String sql = """
            INSERT INTO hallazgos (informe_id, severidad, linea, descripcion, recomendacion)
            VALUES (?, ?, ?, ?, ?)
            """;

        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            for (Hallazgo h : hallazgos) {
                ps.setInt(1, informeId);
                ps.setString(2, h.severidad());
                ps.setInt(3, h.linea());
                ps.setString(4, h.descripcion());
                ps.setString(5, h.recomendacion());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    /**
     * Recupera todos los hallazgos asociados a un informe.
     */
    public List<Hallazgo> buscarPorInformeId(int informeId) throws SQLException {
        String sql = "SELECT severidad, linea, descripcion, recomendacion FROM hallazgos WHERE informe_id = ? ORDER BY id";
        List<Hallazgo> hallazgos = new ArrayList<>();

        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setInt(1, informeId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    hallazgos.add(new Hallazgo(
                        rs.getString("severidad"),
                        rs.getInt("linea"),
                        rs.getString("descripcion"),
                        rs.getString("recomendacion")
                    ));
                }
            }
        }
        return hallazgos;
    }

    /**
     * Elimina todos los hallazgos de un informe.
     * Gracias a ON DELETE CASCADE, también se puede hacer desde el informe.
     */
    public void eliminarPorInformeId(int informeId) throws SQLException {
        String sql = "DELETE FROM hallazgos WHERE informe_id = ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setInt(1, informeId);
            ps.executeUpdate();
        }
    }
}