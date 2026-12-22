package com.cortana.presentation;

import com.cortana.business.OllamaClient;
import com.cortana.data.DatabaseConnection;
import com.cortana.modelo.Hallazgo;
import com.cortana.service.AuditoriaService;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

public class MainFrame extends JFrame {

    private static final String DB_PATH = "data/cortana.db";
    private static final String MODELO_USADO = "qwen2.5-coder:7b-instruct-q4_K_M";
    private static final String VERSION_PROMPT = "fase4-v1";

    private final JTextField txtRutaProyecto = new JTextField(30);
    private final JButton btnExaminar = new JButton("Examinar...");

    private final DefaultTableModel modeloTabla = new DefaultTableModel(
            new Object[]{"Archivo", "Severidad", "Línea", "Descripción"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) { return false; }
    };
    private final javax.swing.JTable tablaHallazgos = new javax.swing.JTable(modeloTabla);

    private final JTextArea txtDetalles = new JTextArea(5, 40);
    private final JButton btnIniciarAuditoria = new JButton("Iniciar auditoría");
    private final JButton btnCancelar = new JButton("Cancelar");
    private final JButton btnVerHistorial = new JButton("Ver historial");
    private final JLabel lblEstado = new JLabel("Estado: Esperando proyecto...");
    private final JLabel lblContadorHallazgos = new JLabel("Hallazgos: 0");

    private Path rutaProyectoSeleccionada;
    private SwingWorker<?, ?> workerActual;
    private final java.util.List<HallazgoConArchivo> hallazgosMostrados = new java.util.ArrayList<>();

    public MainFrame() {
        super("Cortana - Auditor de Código Java");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(1000, 700);
        setLocationRelativeTo(null);

        initComponents();
        initEventos();

        btnVerHistorial.setEnabled(hayInformesEnBD());
        if (btnVerHistorial.isEnabled()) {
            lblEstado.setText("Estado: Auditorías previas disponibles en el historial");
        }
    }

    private boolean hayInformesEnBD() {
        try (DatabaseConnection db = new DatabaseConnection(DB_PATH)) {
            db.inicializarEsquema();
            try (Statement stmt = db.getConnection().createStatement();
                 ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM informes_auditoria")) {
                if (rs.next()) {
                    return rs.getInt(1) > 0;
                }
            }
        } catch (SQLException | RuntimeException e) {
            System.err.println("[AVISO] No se pudo consultar el historial al iniciar: " + e.getMessage());
        }
        return false;
    }

    private void initComponents() {
        setLayout(new BorderLayout(8, 8));

        JPanel panelProyecto = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        panelProyecto.setBorder(BorderFactory.createTitledBorder("Proyecto a auditar"));
        panelProyecto.add(new JLabel("Ruta:"));
        panelProyecto.add(txtRutaProyecto);
        panelProyecto.add(btnExaminar);
        add(panelProyecto, BorderLayout.NORTH);

        tablaHallazgos.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        tablaHallazgos.setFillsViewportHeight(true);
        JScrollPane scrollTabla = new JScrollPane(tablaHallazgos);
        scrollTabla.setBorder(BorderFactory.createTitledBorder("Hallazgos"));

        txtDetalles.setEditable(false);
        txtDetalles.setLineWrap(true);
        txtDetalles.setWrapStyleWord(true);
        JScrollPane scrollDetalles = new JScrollPane(txtDetalles);
        scrollDetalles.setBorder(BorderFactory.createTitledBorder("Detalles del hallazgo seleccionado"));

        JSplitPane splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, scrollTabla, scrollDetalles);
        splitPane.setDividerLocation(400);
        splitPane.setResizeWeight(0.7);
        add(splitPane, BorderLayout.CENTER);

        JToolBar barraInferior = new JToolBar();
        barraInferior.setFloatable(false);
        barraInferior.setLayout(new FlowLayout(FlowLayout.LEFT, 16, 4));

        lblEstado.setPreferredSize(new Dimension(350, 24));
        barraInferior.add(lblEstado);

        lblContadorHallazgos.setPreferredSize(new Dimension(120, 24));
        barraInferior.add(lblContadorHallazgos);

        btnIniciarAuditoria.setPreferredSize(new Dimension(160, 32));
        btnIniciarAuditoria.setEnabled(false);
        barraInferior.add(btnIniciarAuditoria);

        btnCancelar.setPreferredSize(new Dimension(120, 32));
        btnCancelar.setVisible(false);
        barraInferior.add(btnCancelar);

        btnVerHistorial.setPreferredSize(new Dimension(140, 32));
        barraInferior.add(btnVerHistorial);

        add(barraInferior, BorderLayout.SOUTH);
    }

    private void initEventos() {
        btnExaminar.addActionListener(e -> seleccionarDirectorio());

        txtRutaProyecto.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { validarRutaManual(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { validarRutaManual(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { validarRutaManual(); }
        });

        tablaHallazgos.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) mostrarDetallesFilaSeleccionada();
        });

        btnIniciarAuditoria.addActionListener(e -> iniciarAuditoria());
        btnCancelar.addActionListener(e -> cancelarAuditoria());
        btnVerHistorial.addActionListener(e -> HistorialFrame.mostrar(DB_PATH));
    }

    private void seleccionarDirectorio() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle("Seleccionar proyecto Java");
        chooser.setAcceptAllFileFilterUsed(false);

        if (rutaProyectoSeleccionada != null) {
            chooser.setCurrentDirectory(rutaProyectoSeleccionada.toFile());
        }

        int resultado = chooser.showOpenDialog(this);
        if (resultado == JFileChooser.APPROVE_OPTION) {
            File directorio = chooser.getSelectedFile();
            procesarDirectorioSeleccionado(directorio.toPath());
        }
    }

    private void procesarDirectorioSeleccionado(Path directorio) {
        if (!Files.exists(directorio)) {
            mostrarError("La ruta seleccionada no existe:\n" + directorio);
            return;
        }
        if (!Files.isDirectory(directorio)) {
            mostrarError("La ruta seleccionada no es un directorio:\n" + directorio);
            return;
        }

        rutaProyectoSeleccionada = directorio;
        txtRutaProyecto.setText(directorio.toString());
        btnIniciarAuditoria.setEnabled(true);
        lblEstado.setText("Estado: Directorio seleccionado");
        modeloTabla.setRowCount(0);
        hallazgosMostrados.clear();
        txtDetalles.setText("");
        lblContadorHallazgos.setText("Hallazgos: 0");
    }

    private void validarRutaManual() {
        String texto = txtRutaProyecto.getText().trim();
        if (texto.isEmpty()) {
            rutaProyectoSeleccionada = null;
            btnIniciarAuditoria.setEnabled(false);
            lblEstado.setText("Estado: Esperando proyecto...");
            return;
        }

        Path ruta;
        try {
            ruta = Path.of(texto);
        } catch (InvalidPathException e) {
            rutaProyectoSeleccionada = null;
            btnIniciarAuditoria.setEnabled(false);
            lblEstado.setText("Estado: Ruta con formato inválido");
            return;
        }

        if (Files.exists(ruta) && Files.isDirectory(ruta)) {
            rutaProyectoSeleccionada = ruta;
            btnIniciarAuditoria.setEnabled(true);
            lblEstado.setText("Estado: Directorio seleccionado");
        } else {
            rutaProyectoSeleccionada = null;
            btnIniciarAuditoria.setEnabled(false);
            lblEstado.setText(Files.exists(ruta)
                    ? "Estado: La ruta existe pero no es un directorio"
                    : "Estado: El directorio no existe");
        }
    }

    /**
     * FASE 5.3: Streaming de resultados en tiempo real.
     * 
     * El SwingWorker publica dos tipos de objetos:
     * - String: mensajes de progreso ("Auditando archivo 5/25: X.java")
     * - HallazgoConArchivo: hallazgos individuales para añadir a la tabla
     */
    private void iniciarAuditoria() {
        if (rutaProyectoSeleccionada == null) {
            mostrarError("Selecciona un directorio válido antes de auditar.");
            return;
        }

        entrarModoAuditoria();

        OllamaClient cliente = new OllamaClient("http://localhost:11434", MODELO_USADO);
        final AuditoriaService servicio = new AuditoriaService(cliente, DB_PATH, MODELO_USADO, VERSION_PROMPT);
        final Path ruta = rutaProyectoSeleccionada;

        SwingWorker<AuditoriaService.ResultadoProyecto, Object> worker =
            new SwingWorker<>() {
                private AuditoriaService.AuditoriaException errorFatal;

                @Override
                protected AuditoriaService.ResultadoProyecto doInBackground() throws Exception {
                    try {
                        return servicio.auditarProyecto(ruta, new AuditoriaService.ProgresoAuditoria() {
                            @Override
                            public void onArchivo(int actual, int total, String nombreArchivo) {
                                publish(String.format("Estado: Auditando archivo %d/%d: %s",
                                        actual, total, nombreArchivo));
                            }

                            @Override
                            public void onHallazgo(String nombreArchivo, Hallazgo hallazgo) {
                                publish(new HallazgoConArchivo(nombreArchivo, hallazgo));
                            }
                        });
                    } catch (AuditoriaService.AuditoriaException e) {
                        if (e.getTipo() == AuditoriaService.AuditoriaException.Tipo.INTERRUPCION) {
                            return null;
                        }
                        errorFatal = e;
                        return null;
                    }
                }

                /**
                 * FASE 5.3: Se ejecuta en el EDT cada vez que hay chunks publicados.
                 * Procesa tanto Strings (progreso) como HallazgoConArchivo (hallazgos).
                 */
                @Override
                protected void process(List<Object> chunks) {
                    for (Object chunk : chunks) {
                        if (chunk instanceof String mensaje) {
                            lblEstado.setText(mensaje);
                        } else if (chunk instanceof HallazgoConArchivo hca) {
                            Hallazgo h = hca.hallazgo();
                            modeloTabla.addRow(new Object[]{
                                    hca.nombreArchivo(), h.severidad(), h.linea(), h.descripcion()
                            });
                            hallazgosMostrados.add(hca);
                            lblContadorHallazgos.setText("Hallazgos: " + hallazgosMostrados.size());
                        }
                    }
                }

                @Override
                protected void done() {
                    salirModoAuditoria();
                    workerActual = null;

                    if (isCancelled()) {
                        lblEstado.setText("Estado: Auditoría cancelada por el usuario");
                        return;
                    }

                    if (errorFatal != null) {
                        lblEstado.setText("Estado: Error fatal en la auditoría");
                        JOptionPane.showMessageDialog(
                            MainFrame.this,
                            "La auditoría se detuvo por un error:\n\n" + errorFatal.getMessage(),
                            "Error de auditoría",
                            JOptionPane.ERROR_MESSAGE
                        );
                        return;
                    }

                    try {
                        AuditoriaService.ResultadoProyecto resultado = get();
                        if (resultado != null) {
                            // Los hallazgos ya están en la tabla gracias al streaming.
                            // Solo actualizamos el estado final y mostramos errores.
                            lblEstado.setText(String.format(
                                "Estado: Auditoría completada - %d archivos, %d hallazgos, %d errores",
                                resultado.totalArchivosProcesados(),
                                hallazgosMostrados.size(),
                                resultado.totalArchivosFallidos()
                            ));

                            if (resultado.tieneErrores()) {
                                mostrarErroresClasificados(resultado.errores());
                            }
                        }
                    } catch (Exception e) {
                        lblEstado.setText("Estado: Error inesperado");
                        JOptionPane.showMessageDialog(
                            MainFrame.this,
                            "Error inesperado: " + e.getMessage(),
                            "Error",
                            JOptionPane.ERROR_MESSAGE
                        );
                    }
                }
            };

        workerActual = worker;
        worker.execute();
    }

    private void cancelarAuditoria() {
        if (workerActual != null && !workerActual.isDone()) {
            workerActual.cancel(true);
            lblEstado.setText("Estado: Cancelando auditoría...");
        }
    }

    private void entrarModoAuditoria() {
        btnIniciarAuditoria.setEnabled(false);
        btnExaminar.setEnabled(false);
        txtRutaProyecto.setEditable(false);
        btnCancelar.setVisible(true);
        btnVerHistorial.setEnabled(false);
        modeloTabla.setRowCount(0);
        hallazgosMostrados.clear();
        txtDetalles.setText("");
        lblContadorHallazgos.setText("Hallazgos: 0");
        lblEstado.setText("Estado: Iniciando auditoría...");
    }

    private void salirModoAuditoria() {
        btnIniciarAuditoria.setEnabled(rutaProyectoSeleccionada != null);
        btnExaminar.setEnabled(true);
        txtRutaProyecto.setEditable(true);
        btnCancelar.setVisible(false);
        btnVerHistorial.setEnabled(true);
    }

    private void mostrarErroresClasificados(List<AuditoriaService.ErrorArchivo> errores) {
        StringBuilder sbComunicacion = new StringBuilder();
        StringBuilder sbValidacion = new StringBuilder();
        StringBuilder sbPersistencia = new StringBuilder();
        StringBuilder sbOtros = new StringBuilder();

        for (AuditoriaService.ErrorArchivo ea : errores) {
            String linea = "• " + ea.archivo().getFileName() + ": " + ea.mensaje() + "\n";
            switch (ea.tipo()) {
                case COMUNICACION -> sbComunicacion.append(linea);
                case VALIDACION -> sbValidacion.append(linea);
                case PERSISTENCIA -> sbPersistencia.append(linea);
                default -> sbOtros.append(linea);
            }
        }

        StringBuilder resumen = new StringBuilder();
        if (sbComunicacion.length() > 0) {
            resumen.append("FALLOS DE COMUNICACIÓN CON OLLAMA\n");
            resumen.append("El servidor no respondió o no estaba disponible:\n");
            resumen.append(sbComunicacion).append("\n");
        }
        if (sbValidacion.length() > 0) {
            resumen.append("RESPUESTAS QUE NO CUMPLEN EL CONTRATO\n");
            resumen.append("Ollama respondió, pero su salida no es válida:\n");
            resumen.append(sbValidacion).append("\n");
        }
        if (sbPersistencia.length() > 0) {
            resumen.append("FALLOS DE PERSISTENCIA\n");
            resumen.append("No se pudo guardar el informe en SQLite:\n");
            resumen.append(sbPersistencia).append("\n");
        }
        if (sbOtros.length() > 0) {
            resumen.append("OTROS ERRORES\n");
            resumen.append(sbOtros);
        }

        JOptionPane.showMessageDialog(this, resumen.toString().trim(),
                "Errores en la auditoría", JOptionPane.WARNING_MESSAGE);
    }

    private void mostrarDetallesFilaSeleccionada() {
        int fila = tablaHallazgos.getSelectedRow();
        if (fila == -1 || fila >= hallazgosMostrados.size()) {
            txtDetalles.setText("");
            return;
        }
        HallazgoConArchivo hca = hallazgosMostrados.get(fila);
        Hallazgo h = hca.hallazgo();
        txtDetalles.setText(
            "Archivo: " + hca.nombreArchivo() + "\n" +
            "Severidad: " + h.severidad() + " | Línea: " + h.linea() + "\n\n" +
            "PROBLEMA:\n" + h.descripcion() + "\n\n" +
            "SOLUCIÓN RECOMENDADA:\n" + h.recomendacion()
        );
    }

    private void mostrarError(String mensaje) {
        JOptionPane.showMessageDialog(this, mensaje, "Ruta inválida", JOptionPane.WARNING_MESSAGE);
    }

    private record HallazgoConArchivo(String nombreArchivo, Hallazgo hallazgo) {}

    public static void mostrar() {
        SwingUtilities.invokeLater(() -> {
            try {
                javax.swing.UIManager.setLookAndFeel(
                        javax.swing.UIManager.getSystemLookAndFeelClassName());
            } catch (Exception e) { /* fallback */ }
            MainFrame frame = new MainFrame();
            frame.setVisible(true);
        });
    }
}