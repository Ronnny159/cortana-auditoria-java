package com.cortana.service;

import com.cortana.business.OllamaClient;
import com.cortana.modelo.Hallazgo;
import com.cortana.modelo.InformeAuditoria;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Intermediario entre la interfaz gráfica y las capas de negocio/persistencia.
 * 
 * Responsabilidades:
 * - Recibir la ruta de un proyecto Java.
 * - Coordinar el proceso de auditoría (descubrimiento de archivos, análisis con Ollama, persistencia).
 * - Devolver resultados estructurados a la interfaz.
 * 
 * NO depende de Swing. Puede probarse de forma independiente.
 * 
 * Fase 4.3: Contrato definido con decisiones de diseño cerradas.
 * Fase 4.4: Se implementará la lógica real y la integración con OllamaClient/DAOs.
 */
public class AuditoriaService {

    private final OllamaClient ollamaClient;
    private final String dbPath;
    private final String modeloUsado;
    private final String versionPrompt;

    /**
     * Constructor con inyección de dependencias (P3 corregido).
     * 
     * @param ollamaClient cliente para comunicarse con Ollama
     * @param dbPath ruta de la base de datos SQLite (permite tests con BD temporal)
     * @param modeloUsado nombre del modelo (para trazabilidad)
     * @param versionPrompt versión del prompt (para trazabilidad)
     */
    public AuditoriaService(OllamaClient ollamaClient, String dbPath, 
                            String modeloUsado, String versionPrompt) {
        this.ollamaClient = ollamaClient;
        this.dbPath = dbPath;
        this.modeloUsado = modeloUsado;
        this.versionPrompt = versionPrompt;
    }

    /**
     * Constructor por defecto para producción.
     */
    public AuditoriaService(OllamaClient ollamaClient) {
        this(ollamaClient, "data/cortana.db", 
             "qwen2.5-coder:7b-instruct-q4_K_M", "fase4-v1");
    }

    // ============================================================
    // MODELOS DE RESULTADO (P1 corregido: Opción A - un informe por archivo)
    // ============================================================

    /**
     * Resultado de auditar un único archivo Java.
     */
    public record ResultadoArchivo(
        Path archivo,
        String hashCodigo,
        int informeId,
        InformeAuditoria informe
    ) {}

    /**
     * Resultado consolidado de auditar un proyecto completo.
     * Contiene una lista de resultados por archivo + lista de errores.
     */
    public record ResultadoProyecto(
        Path directorio,
        List<ResultadoArchivo> resultados,
        List<ErrorArchivo> errores,
        String modelo,
        String versionPrompt
    ) {
        public int totalArchivosProcesados() {
            return resultados.size();
        }
        public int totalArchivosFallidos() {
            return errores.size();
        }
        public boolean tieneErrores() {
            return !errores.isEmpty();
        }
    }

    /**
     * Registro de un archivo que no pudo auditarse.
     */
    public record ErrorArchivo(
        Path archivo,
        String mensaje
    ) {}

    /**
     * Excepción específica para errores de auditoría.
     */
    public static class AuditoriaException extends Exception {
        public AuditoriaException(String mensaje, Throwable causa) {
            super(mensaje, causa);
        }
        public AuditoriaException(String mensaje) {
            super(mensaje);
        }
    }

    // ============================================================
    // MÉTODOS DEL CONTRATO (P2: aún sin implementación real)
    // ============================================================

    /**
     * Valida que el directorio contenga archivos Java auditables.
     * 
     * @return lista de rutas de archivos .java encontrados
     * @throws AuditoriaException si no hay archivos Java o no se puede leer
     */
    public List<Path> descubrirArchivosJava(Path directorio) throws AuditoriaException {
        // TODO Fase 4.4: implementar con Files.walk() + filtro .java
        throw new UnsupportedOperationException(
            "descubrirArchivosJava() se implementará en Fase 4.4"
        );
    }

    /**
     * Audita un único archivo Java y devuelve el resultado completo.
     * 
     * @param archivoJava ruta del archivo .java
     * @return resultado con hash, informe y (futuro) ID de BD
     * @throws AuditoriaException si falla la lectura, el análisis o el parseo
     */
    public ResultadoArchivo auditarArchivo(Path archivoJava) throws AuditoriaException {
        // TODO Fase 4.4:
        // 1. Leer contenido del archivo
        // 2. Calcular hash con HashUtil.sha256()
        // 3. Llamar a OllamaClient.auditarCodigo()
        // 4. Devolver ResultadoArchivo (sin informeId todavía, se asigna al guardar)
        throw new UnsupportedOperationException(
            "auditarArchivo() se implementará en Fase 4.4"
        );
    }

    /**
     * Guarda un informe en la base de datos SQLite y actualiza el ResultadoArchivo con el ID.
     * 
     * @param resultado resultado de auditar un archivo (se actualiza con el informeId)
     * @return ResultadoArchivo con el informeId asignado
     * @throws AuditoriaException si falla la persistencia
     */
    public ResultadoArchivo guardarInforme(ResultadoArchivo resultado) throws AuditoriaException {
        // TODO Fase 4.4:
        // 1. Abrir DatabaseConnection con this.dbPath
        // 2. Llamar a InformeAuditoriaDAO.guardarInforme()
        // 3. Cerrar conexión
        // 4. Devolver nuevo ResultadoArchivo con informeId asignado
        throw new UnsupportedOperationException(
            "guardarInforme() se implementará en Fase 4.4"
        );
    }

    /**
     * Orquesta el proceso completo de auditoría de un proyecto.
     * 
     * Política de fallos: si un archivo falla, se registra en errores y se continúa
     * con los demás. No se detiene toda la auditoría por un archivo problemático.
     * 
     * @param directorioProyecto ruta del proyecto Java
     * @return resultado consolidado con éxitos y fallos
     * @throws AuditoriaException si falla un paso crítico (ej: no se puede leer el directorio)
     */
    public ResultadoProyecto auditarProyecto(Path directorioProyecto) throws AuditoriaException {
        // TODO Fase 4.4:
        // 1. descubrirArchivosJava(directorioProyecto)
        // 2. Para cada archivo:
        //    a. auditarArchivo() → si falla, añadir a errores y continuar
        //    b. guardarInforme() → si falla, añadir a errores y continuar
        // 3. Devolver ResultadoProyecto consolidado
        throw new UnsupportedOperationException(
            "auditarProyecto() se implementará en Fase 4.4"
        );
    }

    // ============================================================
    // GETTERS DE TRAZABILIDAD
    // ============================================================

    public String getModeloUsado() {
        return modeloUsado;
    }

    public String getVersionPrompt() {
        return versionPrompt;
    }

    public String getDbPath() {
        return dbPath;
    }
}