package com.cortana.data;

import com.cortana.modelo.Hallazgo;
import com.cortana.modelo.InformeAuditoria;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class InformeAuditoriaDAO {

    private final Connection connection;
    private final HallazgoDAO hallazgoDAO;

    public InformeAuditoriaDAO(Connection connection) {
        this.connection = connection;
        this.hallazgoDAO = new HallazgoDAO(connection);
    }

    /**
     * Guarda un informe completo (informe + hallazgos) en una transacción atómica.
     * Si algo falla, hace rollback y no queda nada a medias.
     * 
     * @return el ID del informe creado
     */
    public int guardarInforme(InformeAuditoria informe, String hashCodigo) throws SQLException {
        boolean autoCommitOriginal = connection.getAutoCommit();
        connection.setAutoCommit(false);

        try {
            // 1. Insertar el informe
            String sqlInforme = """
                INSERT INTO informes_auditoria (hash_codigo, puntuacion, resumen, fecha_creacion)
                VALUES (?, ?, ?, ?)
                """;

            int informeId;
            try (PreparedStatement ps = connection.prepareStatement(sqlInforme, 
                    PreparedStatement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, hashCodigo);
                ps.setInt(2, informe.puntuacion());
                ps.setString(3, informe.resumen());
                ps.setString(4, Timestamp.from(Instant.now()).toString());
                ps.executeUpdate();

                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) {
                        informeId = keys.getInt(1);
                    } else {
                        throw new SQLException("No se pudo obtener el ID del informe insertado");
                    }
                }
            }

            // 2. Insertar los hallazgos asociados
            if (!informe.hallazgos().isEmpty()) {
                hallazgoDAO.guardarHallazgos(informeId, informe.hallazgos());
            }

            // 3. Commit
            connection.commit();
            return informeId;

        } catch (SQLException e) {
            // Rollback ante cualquier error
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(autoCommitOriginal);
        }
    }

    /**
     * Busca un informe por su ID, incluyendo sus hallazgos.
     */
    public InformeAuditoria buscarPorId(int id) throws SQLException {
        String sql = "SELECT puntuacion, resumen FROM informes_auditoria WHERE id = ?";

        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    int puntuacion = rs.getInt("puntuacion");
                    String resumen = rs.getString("resumen");
                    List<Hallazgo> hallazgos = hallazgoDAO.buscarPorInformeId(id);
                    return new InformeAuditoria(puntuacion, resumen, hallazgos);
                }
            }
        }
        return null;
    }

    /**
     * Lista todos los informes (sin hallazgos, solo resumen).
     */
    public List<InformeResumen> listarInformes() throws SQLException {
        String sql = "SELECT id, hash_codigo, puntuacion, resumen, fecha_creacion FROM informes_auditoria ORDER BY id DESC";
        List<InformeResumen> informes = new ArrayList<>();

        try (PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                informes.add(new InformeResumen(
                    rs.getInt("id"),
                    rs.getString("hash_codigo"),
                    rs.getInt("puntuacion"),
                    rs.getString("resumen"),
                    rs.getString("fecha_creacion")
                ));
            }
        }
        return informes;
    }

    /**
     * Elimina un informe y sus hallazgos (gracias a ON DELETE CASCADE).
     */
    public void eliminarInforme(int id) throws SQLException {
        String sql = "DELETE FROM informes_auditoria WHERE id = ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setInt(1, id);
            int filas = ps.executeUpdate();
            if (filas == 0) {
                throw new SQLException("No existe un informe con id=" + id);
            }
        }
    }

    /**
     * Record auxiliar para listar informes sin cargar todos los hallazgos.
     */
    public record InformeResumen(
        int id,
        String hashCodigo,
        int puntuacion,
        String resumen,
        String fechaCreacion
    ) {}
}