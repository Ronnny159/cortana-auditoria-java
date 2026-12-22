package com.cortana.business;

import com.cortana.data.DatabaseConnection;
import com.cortana.data.InformeAuditoriaDAO;
import com.cortana.modelo.Hallazgo;
import com.cortana.modelo.InformeAuditoria;
import com.cortana.service.AuditoriaService;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Cola optimizada para enviar archivos a Ollama.
 * 
 * FASE 6.1: Procesa archivos cache-miss secuencialmente.
 * 
 * CORRECCIONES FASE 6.1:
 * - Retorna ResultadoCola con resultados Y errores (trazabilidad completa)
 * - Usa pendiente.contenido() (no re-lee archivo)
 * - Errores individuales no detienen la cola
 */
public class OllamaQueue {

    private final OllamaClient cliente;
    private final String dbPath;
    private final String modelo;
    private final String versionPrompt;
    private final int maxReintentos;

    public OllamaQueue(OllamaClient cliente, String dbPath,
                       String modelo, String versionPrompt, int maxReintentos) {
        this.cliente = cliente;
        this.dbPath = dbPath;
        this.modelo = modelo;
        this.versionPrompt = versionPrompt;
        this.maxReintentos = maxReintentos;
    }

    public OllamaQueue(OllamaClient cliente, String dbPath,
                       String modelo, String versionPrompt) {
        this(cliente, dbPath, modelo, versionPrompt, 2);
    }

    /**
     * Procesa cola de archivos cache-miss.
     * 
     * CORRECCIÓN FASE 6.1: retorna ResultadoCola con resultados Y errores,
     * para que AuditoriaParalelaService pueda reportar ambos al usuario.
     */
    public ResultadoCola procesarCola(
            List<ArchivoPendiente> pendientes,
            AuditoriaService.ProgresoAuditoria progreso) 
            throws AuditoriaService.AuditoriaException {
        
        List<AuditoriaService.ResultadoArchivo> resultados = new ArrayList<>();
        List<AuditoriaService.ErrorArchivo> errores = new ArrayList<>();
        int total = pendientes.size();
        int actual = 0;

        for (ArchivoPendiente pendiente : pendientes) {
            actual++;
            
            if (Thread.currentThread().isInterrupted()) {
                Thread.currentThread().interrupt();
                throw new AuditoriaService.AuditoriaException(
                    "Cola de Ollama interrumpida", 
                    AuditoriaService.AuditoriaException.Tipo.INTERRUPCION);
            }

            if (progreso != null) {
                progreso.onArchivo(actual, total, 
                    pendiente.archivo().getFileName().toString());
            }

            try {
                AuditoriaService.ResultadoArchivo resultado = 
                    auditarConReintentos(pendiente);
                resultado = guardarInforme(resultado);
                
                if (resultado.informeId() == null || resultado.informeId() <= 0) {
                    throw new AuditoriaService.AuditoriaException(
                        "No se pudo obtener informeId para: " + 
                        pendiente.archivo().getFileName(),
                        AuditoriaService.AuditoriaException.Tipo.PERSISTENCIA);
                }
                
                resultados.add(resultado);

                if (progreso != null) {
                    String nombreArchivo = pendiente.archivo().getFileName().toString();
                    for (Hallazgo h : resultado.informe().hallazgos()) {
                        progreso.onHallazgo(nombreArchivo, h);
                    }
                }
                
            } catch (AuditoriaService.AuditoriaException e) {
                if (e.getTipo() == AuditoriaService.AuditoriaException.Tipo.INTERRUPCION) {
                    throw e;
                }
                
                // CORRECCIÓN FASE 6.1: registrar error en la lista (no solo en System.err)
                errores.add(new AuditoriaService.ErrorArchivo(
                    pendiente.archivo(), e.getMessage(), e.getTipo()));
                
                System.err.println("[OllamaQueue] Error en archivo " + 
                    pendiente.archivo().getFileName() + ": " + e.getMessage());
            }
        }

        return new ResultadoCola(resultados, errores);
    }

    private AuditoriaService.ResultadoArchivo auditarConReintentos(ArchivoPendiente pendiente) 
            throws AuditoriaService.AuditoriaException {
        
        AuditoriaService.AuditoriaException ultimoError = null;

        for (int intento = 1; intento <= maxReintentos; intento++) {
            try {
                // CORRECCIÓN FASE 6.1: usar contenido ya leído
                String contenido = pendiente.contenido();
                
                InformeAuditoria informe = cliente.auditarCodigo(contenido);
                
                return new AuditoriaService.ResultadoArchivo(
                    pendiente.archivo(),
                    pendiente.hash(),
                    null,
                    informe
                );

            } catch (OllamaConnectionException e) {
                ultimoError = new AuditoriaService.AuditoriaException(
                    e.getMessage(), 
                    AuditoriaService.AuditoriaException.Tipo.COMUNICACION, 
                    e);
                
                if (intento < maxReintentos) {
                    try {
                        Thread.sleep(2000L * intento);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new AuditoriaService.AuditoriaException(
                            "Reintento interrumpido", 
                            AuditoriaService.AuditoriaException.Tipo.INTERRUPCION, 
                            ie);
                    }
                }
            } catch (OllamaValidationException e) {
                throw new AuditoriaService.AuditoriaException(
                    e.getMessage(), 
                    AuditoriaService.AuditoriaException.Tipo.VALIDACION, 
                    e);
            } catch (IOException e) {
                throw new AuditoriaService.AuditoriaException(
                    e.getMessage(), 
                    AuditoriaService.AuditoriaException.Tipo.IO, 
                    e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AuditoriaService.AuditoriaException(
                    "Auditoría interrumpida", 
                    AuditoriaService.AuditoriaException.Tipo.INTERRUPCION, 
                    e);
            }
        }

        throw ultimoError;
    }

    private AuditoriaService.ResultadoArchivo guardarInforme(
            AuditoriaService.ResultadoArchivo resultado) 
            throws AuditoriaService.AuditoriaException {
        
        if (resultado.informeId() != null && resultado.informeId() > 0) {
            return resultado;
        }

        try (DatabaseConnection db = new DatabaseConnection(dbPath)) {
            db.inicializarEsquema();
            InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());
            
            int informeId = dao.guardarInforme(
                resultado.informe(),
                resultado.hashCodigo(),
                modelo,
                versionPrompt
            );

            if (informeId <= 0) {
                throw new AuditoriaService.AuditoriaException(
                    "DAO retornó informeId inválido: " + informeId,
                    AuditoriaService.AuditoriaException.Tipo.PERSISTENCIA);
            }

            return new AuditoriaService.ResultadoArchivo(
                resultado.archivo(),
                resultado.hashCodigo(),
                informeId,
                resultado.informe()
            );

        } catch (SQLException e) {
            throw new AuditoriaService.AuditoriaException(
                "Error al persistir informe: " + e.getMessage(),
                AuditoriaService.AuditoriaException.Tipo.PERSISTENCIA,
                e);
        }
    }

    /**
     * Archivo pendiente de auditoría (cache-miss).
     * CORRECCIÓN FASE 6.1: incluye el contenido ya leído.
     */
    public record ArchivoPendiente(
        Path archivo,
        String hash,
        String contenido
    ) {}

    /**
     * CORRECCIÓN FASE 6.1: resultado completo de la cola con resultados Y errores.
     * Permite trazabilidad completa de fallos individuales.
     */
    public record ResultadoCola(
        List<AuditoriaService.ResultadoArchivo> resultados,
        List<AuditoriaService.ErrorArchivo> errores
    ) {}
}