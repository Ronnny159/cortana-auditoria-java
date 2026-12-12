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
     * 
     * CORRECCIÓN P1: Captura cualquier Exception (no solo SQLException) para garantizar
     * rollback incluso ante RuntimeException. Además, protege el rollback mismo.
     */
    public int guardarInforme(InformeAuditoria informe, String hashCodigo, 
                              String modelo, String versionPrompt) throws SQLException {
        boolean autoCommitOriginal = connection.getAutoCommit();
        connection.setAutoCommit(false);

        SQLException originalError = null;

        try {
            // 1. Insertar el informe
            String sqlInforme = """
                INSERT INTO informes_auditoria 
                (hash_codigo, puntuacion, resumen, modelo, version_prompt, fecha_creacion)
                VALUES (?, ?, ?, ?, ?, ?)
                """;

            int informeId;
            try (PreparedStatement ps = connection.prepareStatement(sqlInforme, 
                    PreparedStatement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, hashCodigo);
                ps.setInt(2, informe.puntuacion());
                ps.setString(3, informe.resumen());
                ps.setString(4, modelo);
                ps.setString(5, versionPrompt);
                ps.setString(6, Timestamp.from(Instant.now()).toString());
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

        } catch (Exception e) {
            // Capturamos cualquier excepción (SQLException, RuntimeException, etc.)
            if (e instanceof SQLException sqle) {
                originalError = sqle;
            } else {
                originalError = new SQLException("Error no-SQL durante la transacción", e);
            }
            // Rollback protegido: si el rollback mismo falla, lo añadimos como suppressed
            try {
                connection.rollback();
            } catch (SQLException rollbackError) {
                originalError.addSuppressed(rollbackError);
            }
            throw originalError;
        } finally {
            // Restaurar autoCommit protegido: no lanzar excepción si esto falla
            try {
                connection.setAutoCommit(autoCommitOriginal);
            } catch (SQLException restoreError) {
                if (originalError != null) {
                    originalError.addSuppressed(restoreError);
                }
            }
        }
    }

    /**
     * CORRECCIÓN P2: Recupera un informe con TODOS sus metadatos (hash, modelo, fecha).
     */
    public InformeDetalle buscarDetallePorId(int id) throws SQLException {
        String sql = """
            SELECT id, hash_codigo, puntuacion, resumen, modelo, version_prompt, fecha_creacion
            FROM informes_auditoria WHERE id = ?
            """;

        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    List<Hallazgo> hallazgos = hallazgoDAO.buscarPorInformeId(id);
                    return new InformeDetalle(
                        rs.getInt("id"),
                        rs.getString("hash_codigo"),
                        rs.getInt("puntuacion"),
                        rs.getString("resumen"),
                        rs.getString("modelo"),
                        rs.getString("version_prompt"),
                        rs.getString("fecha_creacion"),
                        hallazgos
                    );
                }
            }
        }
        return null;
    }

    /**
     * Versión simplificada que devuelve solo el InformeAuditoria (sin metadatos extra).
     * Útil para mantener compatibilidad con código existente.
     */
    public InformeAuditoria buscarPorId(int id) throws SQLException {
        InformeDetalle detalle = buscarDetallePorId(id);
        if (detalle == null) return null;
        return new InformeAuditoria(detalle.puntuacion(), detalle.resumen(), detalle.hallazgos());
    }

    public List<InformeResumen> listarInformes() throws SQLException {
        String sql = """
            SELECT id, hash_codigo, puntuacion, resumen, modelo, version_prompt, fecha_creacion 
            FROM informes_auditoria ORDER BY id DESC
            """;
        List<InformeResumen> informes = new ArrayList<>();

        try (PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                informes.add(new InformeResumen(
                    rs.getInt("id"),
                    rs.getString("hash_codigo"),
                    rs.getInt("puntuacion"),
                    rs.getString("resumen"),
                    rs.getString("modelo"),
                    rs.getString("version_prompt"),
                    rs.getString("fecha_creacion")
                ));
            }
        }
        return informes;
    }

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
     * CORRECCIÓN P2: Record con TODOS los metadatos de un informe.
     */
    public record InformeDetalle(
        int id,
        String hashCodigo,
        int puntuacion,
        String resumen,
        String modelo,
        String versionPrompt,
        String fechaCreacion,
        List<Hallazgo> hallazgos
    ) {}

    public record InformeResumen(
        int id,
        String hashCodigo,
        int puntuacion,
        String resumen,
        String modelo,
        String versionPrompt,
        String fechaCreacion
    ) {}
}