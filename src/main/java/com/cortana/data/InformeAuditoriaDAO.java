package com.cortana.data;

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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class InformeAuditoriaDAO {

    private final Connection connection;
    private final HallazgoDAO hallazgoDAO;

    public InformeAuditoriaDAO(Connection connection) {
        this.connection = connection;
        this.hallazgoDAO = new HallazgoDAO(connection);
    }

    /**
     * Guarda un informe completo (informe + hallazgos) en una transacciÃ³n atÃ³mica.
     *
     * CORRECCIÃ“N P1: Captura cualquier Exception (no solo SQLException) para garantizar
     * rollback incluso ante RuntimeException. AdemÃ¡s, protege el rollback mismo.
     */
    public int guardarInforme(InformeAuditoria informe, String hashCodigo,
                              String modelo, String versionPrompt) throws SQLException {
        // ValidaciÃ³n previa del hash (P2)
        if (!HashUtil.esHashSha256Valido(hashCodigo)) {
            throw new SQLException("El hash proporcionado no es un SHA-256 hexadecimal vÃ¡lido: " + hashCodigo);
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
            try {
                connection.rollback();
            } catch (SQLException rollbackError) {
                rollbackFallo = true;
                SQLException errorFinal;
                if (e instanceof SQLException sqle) {
                    sqle.addSuppressed(rollbackError);
                    errorFinal = sqle;
                } else {
                    errorFinal = new SQLException(
                        "TransacciÃ³n fallÃ³ y el rollback tambiÃ©n. La conexiÃ³n puede estar en estado inconsistente.", e);
                    errorFinal.addSuppressed(rollbackError);
                }
                throw errorFinal;
            }

            if (e instanceof SQLException sqle) throw sqle;
            if (e instanceof RuntimeException re) throw re;
            if (e instanceof Error err) throw err;
            throw new RuntimeException(e);

        } finally {
            if (!rollbackFallo) {
                try {
                    connection.setAutoCommit(autoCommitOriginal);
                } catch (SQLException restoreError) {
                    // No podemos hacer nada mÃ¡s; la conexiÃ³n estÃ¡ comprometida
                }
            }
        }
    }

    /**
     * FASE 5.4: Recupera un informe con JOIN (1 sola consulta en lugar de 2).
     * Antes hacÃ­a N+1: 1 para el informe + 1 para hallazgos.
     * Ahora: 1 consulta con LEFT JOIN.
     */
    public InformeDetalle buscarDetallePorId(int id) throws SQLException {
        String sql = """
            SELECT i.id, i.hash_codigo, i.puntuacion, i.resumen, i.modelo,
                   i.version_prompt, i.fecha_creacion,
                   h.severidad, h.linea, h.descripcion, h.recomendacion
            FROM informes_auditoria i
            LEFT JOIN hallazgos h ON h.informe_id = i.id
            WHERE i.id = ?
            ORDER BY h.id
            """;

        List<InformeDetalle> resultados = ejecutarConsultaConJoin(sql, stmt -> stmt.setInt(1, id));
        return resultados.isEmpty() ? null : resultados.get(0);
    }

    /**
     * VersiÃ³n simplificada que devuelve solo el InformeAuditoria (sin metadatos extra).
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

    public boolean eliminarInforme(int informeId) throws SQLException {
        String sqlHallazgos = "DELETE FROM hallazgos WHERE informe_id = ?";
        try (PreparedStatement ps = connection.prepareStatement(sqlHallazgos)) {
            ps.setInt(1, informeId);
            ps.executeUpdate();
        }

        String sqlInforme = "DELETE FROM informes_auditoria WHERE id = ?";
        try (PreparedStatement ps = connection.prepareStatement(sqlInforme)) {
            ps.setInt(1, informeId);
            return ps.executeUpdate() > 0;
        }
    }

    /**
     * FASE 5.4: Busca informe por hash con JOIN (1 sola consulta).
     */
    public InformeDetalle buscarPorHashYModelo(String hashCodigo, String modelo, String versionPrompt) throws SQLException {
        String sql = """
            SELECT i.id, i.hash_codigo, i.puntuacion, i.resumen, i.modelo,
                   i.version_prompt, i.fecha_creacion,
                   h.severidad, h.linea, h.descripcion, h.recomendacion
            FROM informes_auditoria i
            LEFT JOIN hallazgos h ON h.informe_id = i.id
            WHERE i.hash_codigo = ? AND i.modelo = ? AND i.version_prompt = ?
            ORDER BY i.id DESC, h.id
            """;

        List<InformeDetalle> resultados = ejecutarConsultaConJoin(sql, stmt -> {
            stmt.setString(1, hashCodigo);
            stmt.setString(2, modelo);
            stmt.setString(3, versionPrompt);
        });
        return resultados.isEmpty() ? null : resultados.get(0);
    }

    /**
     * FASE 5.4: Lista informes con JOIN (1 sola consulta en lugar de N+1).
     *
     * Antes: 1 consulta para listar + N consultas para hallazgos = N+1
     * Ahora: 1 consulta con LEFT JOIN
     */
    public List<InformeDetalle> listarInformes(int puntuacionMinima) throws SQLException {
        String sql = """
            SELECT i.id, i.hash_codigo, i.puntuacion, i.resumen, i.modelo,
                   i.version_prompt, i.fecha_creacion,
                   h.severidad, h.linea, h.descripcion, h.recomendacion
            FROM informes_auditoria i
            LEFT JOIN hallazgos h ON h.informe_id = i.id
            WHERE i.puntuacion >= ?
            ORDER BY i.fecha_creacion DESC, i.id DESC, h.id
            """;

        return ejecutarConsultaConJoin(sql, stmt -> stmt.setInt(1, puntuacionMinima));
    }

    /**
     * FASE 5.4: MÃ©todo helper que ejecuta un JOIN y agrupa los resultados por informe.
     *
     * PatrÃ³n: usa LinkedHashMap para mantener el orden de inserciÃ³n y agrupar
     * los hallazgos de cada informe en una sola pasada del ResultSet.
     *
     * @param sql consulta con JOIN
     * @param configurador lambda para setear los parÃ¡metros del PreparedStatement
     * @return lista de InformeDetalle con hallazgos ya agrupados
     */
    private List<InformeDetalle> ejecutarConsultaConJoin(String sql, ParamConfigurator configurador) throws SQLException {
        // LinkedHashMap mantiene el orden de inserciÃ³n (importante para ORDER BY)
        Map<Integer, InformeDetalleBuilder> mapa = new LinkedHashMap<>();

        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            configurador.configurar(ps);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int id = rs.getInt("id");

                    // Si es la primera fila de este informe, crear el builder
                    InformeDetalleBuilder builder = mapa.get(id);
                    if (builder == null) {
                        builder = new InformeDetalleBuilder(
                            id,
                            rs.getString("hash_codigo"),
                            rs.getInt("puntuacion"),
                            rs.getString("resumen"),
                            rs.getString("modelo"),
                            rs.getString("version_prompt"),
                            rs.getString("fecha_creacion")
                        );
                        mapa.put(id, builder);
                    }

                    // LEFT JOIN: si no hay hallazgos, severidad serÃ¡ null
                    String severidad = rs.getString("severidad");
                    if (severidad != null) {
                        builder.agregarHallazgo(new Hallazgo(
                            severidad,
                            rs.getInt("linea"),
                            rs.getString("descripcion"),
                            rs.getString("recomendacion")
                        ));
                    }
                }
            }
        }

        // Convertir builders a records inmutables
        return mapa.values().stream()
                .map(InformeDetalleBuilder::construir)
                .toList();
    }

    /**
     * Interfaz funcional para configurar parÃ¡metros del PreparedStatement.
     * Permite reutilizar ejecutarConsultaConJoin() con diferentes consultas.
     */
    @FunctionalInterface
    private interface ParamConfigurator {
        void configurar(PreparedStatement ps) throws SQLException;
    }

    /**
     * Builder mutable temporal para acumular hallazgos antes de crear el record inmutable.
     * Solo se usa internamente durante la ejecuciÃ³n del JOIN.
     */
    private static class InformeDetalleBuilder {
        private final int id;
        private final String hashCodigo;
        private final int puntuacion;
        private final String resumen;
        private final String modelo;
        private final String versionPrompt;
        private final String fechaCreacion;
        private final List<Hallazgo> hallazgos = new ArrayList<>();

        InformeDetalleBuilder(int id, String hashCodigo, int puntuacion, String resumen,
                              String modelo, String versionPrompt, String fechaCreacion) {
            this.id = id;
            this.hashCodigo = hashCodigo;
            this.puntuacion = puntuacion;
            this.resumen = resumen;
            this.modelo = modelo;
            this.versionPrompt = versionPrompt;
            this.fechaCreacion = fechaCreacion;
        }

        void agregarHallazgo(Hallazgo hallazgo) {
            hallazgos.add(hallazgo);
        }

        InformeDetalle construir() {
            return new InformeDetalle(
                id, hashCodigo, puntuacion, resumen, modelo, versionPrompt,
                fechaCreacion, List.copyOf(hallazgos)  // Lista inmutable
            );
        }
    }

    // ============================================================
    // RECORDS
    // ============================================================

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
