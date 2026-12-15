package com.cortana.service;

import com.cortana.modelo.Hallazgo;
import com.cortana.modelo.InformeAuditoria;

import java.io.IOException;
import java.nio.file.Path;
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
 * Fase 4.3: Contrato definido. Implementación parcial.
 * Fase 4.4: Se completará la integración con OllamaClient, HashUtil y DAOs.
 */
public class AuditoriaService {

    private static final String MODELO_USADO = "qwen2.5-coder:7b-instruct-q4_K_M";
    private static final String VERSION_PROMPT = "fase4-v1";
    private static final String DB_PATH = "data/cortana.db";

    /**
     * Resultado de una auditoría, para pasar de vuelta a la UI.
     */
    public record ResultadoAuditoria(
        int informeId,
        String hashCodigo,
        InformeAuditoria informe,
        List<String> archivosProcesados,
        String modelo,
        String versionPrompt
    ) {}

    /**
     * Excepción específica para errores de auditoría.
     * Permite a la UI mostrar mensajes claros sin depender del tipo de error interno.
     */
    public static class AuditoriaException extends Exception {
        public AuditoriaException(String mensaje, Throwable causa) {
            super(mensaje, causa);
        }
        public AuditoriaException(String mensaje) {
            super(mensaje);
        }
    }

    /**
     * Valida que el directorio contenga archivos Java auditables.
     * 
     * @return lista de rutas de archivos .java encontrados
     * @throws AuditoriaException si no hay archivos Java o no se puede leer
     */
    public List<Path> descubrirArchivosJava(Path directorio) throws AuditoriaException {
        // TODO Fase 4.4: implementar con Files.walk() + filtro .java
        // Por ahora lanzamos excepción para marcar que falta implementación
        throw new UnsupportedOperationException(
            "descubrirArchivosJava() se implementará en Fase 4.4 con SwingWorker"
        );
    }

    /**
     * Audita un único archivo Java y devuelve el informe.
     * 
     * @param archivoJava ruta del archivo .java
     * @return informe generado por Ollama
     * @throws AuditoriaException si falla la comunicación con Ollama o el parseo
     */
    public InformeAuditoria auditarArchivo(Path archivoJava) throws AuditoriaException {
        // TODO Fase 4.4: 
        // 1. Leer contenido del archivo
        // 2. Calcular hash con HashUtil.sha256()
        // 3. Llamar a OllamaClient.auditarCodigo()
        // 4. Devolver InformeAuditoria
        throw new UnsupportedOperationException(
            "auditarArchivo() se implementará en Fase 4.4"
        );
    }

    /**
     * Guarda un informe en la base de datos SQLite.
     * 
     * @param informe informe a persistir
     * @param hashCodigo hash SHA-256 del código auditado
     * @return ID del informe creado en la BD
     * @throws AuditoriaException si falla la persistencia
     */
    public int guardarInforme(InformeAuditoria informe, String hashCodigo) throws AuditoriaException {
        // TODO Fase 4.4:
        // 1. Abrir DatabaseConnection
        // 2. Llamar a InformeAuditoriaDAO.guardarInforme()
        // 3. Cerrar conexión
        // 4. Devolver ID
        throw new UnsupportedOperationException(
            "guardarInforme() se implementará en Fase 4.4"
        );
    }

    /**
     * Orquesta el proceso completo de auditoría de un proyecto.
     * 
     * Este es el método principal que llamará SwingWorker en la Fase 4.4.
     * Debe poder ejecutarse fuera del EDT sin bloquear la UI.
     * 
     * @param directorioProyecto ruta del proyecto Java
     * @return resultado completo de la auditoría
     * @throws AuditoriaException si falla cualquier paso del proceso
     */
    public ResultadoAuditoria auditarProyecto(Path directorioProyecto) throws AuditoriaException {
        // TODO Fase 4.4: orquestar el flujo completo
        // 1. descubrirArchivosJava(directorioProyecto)
        // 2. Para cada archivo: auditarArchivo()
        // 3. guardarInforme() por cada resultado
        // 4. Devolver ResultadoAuditoria consolidado
        throw new UnsupportedOperationException(
            "auditarProyecto() se implementará en Fase 4.4"
        );
    }

    /**
     * Getter para el modelo usado (útil para mostrar en la UI).
     */
    public String getModeloUsado() {
        return MODELO_USADO;
    }

    /**
     * Getter para la versión del prompt (útil para trazabilidad).
     */
    public String getVersionPrompt() {
        return VERSION_PROMPT;
    }
}