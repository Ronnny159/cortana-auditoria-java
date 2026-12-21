package com.cortana.data;

import com.cortana.data.InformeAuditoriaDAO.InformeDetalle;
import com.cortana.data.InformeAuditoriaDAO.InformeResumen;
import com.cortana.modelo.Hallazgo;
import com.cortana.modelo.InformeAuditoria;
import com.cortana.util.HashUtil;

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
    // Validación previa del hash (P2)
    if (!HashUtil.esHashSha256Valido(hashCodigo)) {
        throw new SQLException("El hash proporcionado no es un SHA-256 hexadecimal válido: " + hashCodigo);
    }

    boolean autoCommitOriginal = connection.getAutoCommit();
    connection.setAutoCommit(false);
    
    boolean commitExitoso = false;
    boolean rollbackFallo = false;

    try {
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

        if (!informe.hallazgos().isEmpty()) {
            hallazgoDAO.guardarHallazgos(informeId, informe.hallazgos());
        }

        connection.commit();
        commitExitoso = true;
        return informeId;

    } catch (Throwable e) {
        // Captura TODO: SQLException, RuntimeException Y Error (OutOfMemory, StackOverflow, etc.)
        try {
            connection.rollback();
        } catch (SQLException rollbackError) {
            // CRÍTICO: el rollback falló. La conexión está en estado inconsistente.
            rollbackFallo = true;
            
            SQLException errorFinal;
            if (e instanceof SQLException sqle) {
                sqle.addSuppressed(rollbackError);
                errorFinal = sqle;
            } else {
                errorFinal = new SQLException("Transacción falló y el rollback también. La conexión puede estar en estado inconsistente.", e);
                errorFinal.addSuppressed(rollbackError);
            }
            throw errorFinal;
            // NO restauramos autoCommit: la conexión no es confiable
        }
        
        // Rollback exitoso: re-lanzamos la causa original preservando su tipo
        if (e instanceof SQLException sqle) throw sqle;
        if (e instanceof RuntimeException re) throw re;
        if (e instanceof Error err) throw err;
        throw new RuntimeException(e);
        
    } finally {
        // SOLO restaurar autoCommit si el rollback fue exitoso (o no hubo error)
        // Si rollbackFallo=true, la conexión queda marcada como no confiable
        if (!rollbackFallo) {
            try {
                connection.setAutoCommit(autoCommitOriginal);
            } catch (SQLException restoreError) {
                // No podemos hacer nada más; la conexión está comprometida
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

    /**
     * Elimina un informe y sus hallazgos asociados (cascade manual).
     * 
     * @param informeId ID del informe a eliminar
     * @return true si se eliminó, false si no existía
     */
    public boolean eliminarInforme(int informeId) throws SQLException {
        // Primero eliminar hallazgos (clave foránea)
        String sqlHallazgos = "DELETE FROM hallazgos WHERE informe_id = ?";
        try (PreparedStatement ps = connection.prepareStatement(sqlHallazgos)) {
            ps.setInt(1, informeId);
            ps.executeUpdate();
        }

        // Luego eliminar el informe
        String sqlInforme = "DELETE FROM informes_auditoria WHERE id = ?";
        try (PreparedStatement ps = connection.prepareStatement(sqlInforme)) {
            ps.setInt(1, informeId);
            return ps.executeUpdate() > 0;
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

    /**
     * Busca un informe completo (con hallazgos) por hash, modelo y versión de prompt.
     * 
     * @param hashCodigo hash SHA-256 del archivo
     * @param modelo nombre del modelo usado
     * @param versionPrompt versión del prompt usado
     * @return InformeDetalle si existe, null si no hay caché
     */
    public InformeDetalle buscarPorHashYModelo(String hashCodigo, String modelo, String versionPrompt) throws SQLException {
        String sql = """
            SELECT id, hash_codigo, puntuacion, resumen, modelo, version_prompt, fecha_creacion
            FROM informes_auditoria 
            WHERE hash_codigo = ? AND modelo = ? AND version_prompt = ?
            LIMIT 1
            """;

        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, hashCodigo);
            ps.setString(2, modelo);
            ps.setString(3, versionPrompt);
            
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    int informeId = rs.getInt("id");
                    List<Hallazgo> hallazgos = hallazgoDAO.buscarPorInformeId(informeId);
                    
                    return new InformeDetalle(
                        informeId,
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
     * Lista todos los informes de auditoría ordenados por fecha descendente.
     * 
     * @param puntuacionMinima filtro opcional (0 = sin filtro)
     * @return lista de informes completos con sus hallazgos
     */
    public List<InformeDetalle> listarInformes(int puntuacionMinima) throws SQLException {
        String sql = """
            SELECT id, hash_codigo, puntuacion, resumen, modelo, version_prompt, fecha_creacion
            FROM informes_auditoria
            WHERE puntuacion >= ?
            ORDER BY fecha_creacion DESC
            """;

        List<InformeDetalle> informes = new ArrayList<>();

        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setInt(1, puntuacionMinima);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int informeId = rs.getInt("id");
                    List<Hallazgo> hallazgos = hallazgoDAO.buscarPorInformeId(informeId);

                    informes.add(new InformeDetalle(
                        informeId,
                        rs.getString("hash_codigo"),
                        rs.getInt("puntuacion"),
                        rs.getString("resumen"),
                        rs.getString("modelo"),
                        rs.getString("version_prompt"),
                        rs.getString("fecha_creacion"),
                        hallazgos
                    ));
                }
            }
        }

        return informes;
    }

}