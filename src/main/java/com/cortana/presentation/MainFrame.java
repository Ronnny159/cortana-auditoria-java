package com.cortana.presentation;

import com.cortana.business.OllamaClient;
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
import java.util.List;

/**
 * Ventana principal de Cortana.
 * 
 * Fase 4.5: Integración completa con AuditoriaService y SwingWorker.
 * - El botón "Iniciar auditoría" ejecuta la auditoría en segundo plano.
 * - Los hallazgos se pintan en la JTable al terminar.
 * - Los errores se muestran en JOptionPane sin cerrar la app.
 */
public class MainFrame extends JFrame {

    private static final String DB_PATH = "data/cortana.db";
    private static final String MODELO_USADO = "qwen2.5-coder:7b-instruct-q4_K_M";
    private static final String VERSION_PROMPT = "fase4-v1";

    // --- Componentes de la sección "Proyecto" ---
    private final JTextField txtRutaProyecto = new JTextField(30);
    private final JButton btnExaminar = new JButton("Examinar...");

    // --- Componentes de la tabla de hallazgos ---
    private final DefaultTableModel modeloTabla = new DefaultTableModel(
            new Object[]{"Archivo", "Severidad", "Línea", "Descripción"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final javax.swing.JTable tablaHallazgos = new javax.swing.JTable(modeloTabla);

    // --- Componentes del panel de detalles ---
    private final JTextArea txtDetalles = new JTextArea(5, 40);

    // --- Componentes de control y estado ---
    private final JButton btnIniciarAuditoria = new JButton("Iniciar auditoría");
    private final JLabel lblEstado = new JLabel("Estado: Esperando proyecto...");

    // --- Ruta seleccionada (validada) ---
    private Path rutaProyectoSeleccionada;

    // --- Servicio de auditoría ---
    private AuditoriaService servicio;

    public MainFrame() {
        super("Cortana - Auditor de Código Java");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(1000, 700);
        setLocationRelativeTo(null);

        initComponents();
        initEventos();
    }

    private void initComponents() {
        setLayout(new BorderLayout(8, 8));

        // === BARRA SUPERIOR: Selección de proyecto ===
        JPanel panelProyecto = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        panelProyecto.setBorder(BorderFactory.createTitledBorder("Proyecto a auditar"));
        panelProyecto.add(new JLabel("Ruta:"));
        panelProyecto.add(txtRutaProyecto);
        panelProyecto.add(btnExaminar);
        add(panelProyecto, BorderLayout.NORTH);

        // === ZONA CENTRAL: Tabla + Detalles ===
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

        // === BARRA INFERIOR: Estado + Botón ===
        JToolBar barraInferior = new JToolBar();
        barraInferior.setFloatable(false);
        barraInferior.setLayout(new FlowLayout(FlowLayout.LEFT, 16, 4));
        
        lblEstado.setPreferredSize(new Dimension(400, 24));
        barraInferior.add(lblEstado);
        
        btnIniciarAuditoria.setPreferredSize(new Dimension(200, 32));
        btnIniciarAuditoria.setEnabled(false);
        barraInferior.add(btnIniciarAuditoria);
        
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
            if (!e.getValueIsAdjusting()) {
                mostrarDetallesFilaSeleccionada();
            }
        });

        // FASE 4.5: Evento del botón "Iniciar auditoría"
        btnIniciarAuditoria.addActionListener(e -> iniciarAuditoria());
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
        txtDetalles.setText("");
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
            if (Files.exists(ruta)) {
                lblEstado.setText("Estado: La ruta existe pero no es un directorio");
            } else {
                lblEstado.setText("Estado: El directorio no existe");
            }
        }
    }

    /**
     * FASE 4.5: Inicia la auditoría en segundo plano usando SwingWorker.
     */
    private void iniciarAuditoria() {
        if (rutaProyectoSeleccionada == null) {
            mostrarError("Selecciona un directorio válido antes de auditar.");
            return;
        }

        // Deshabilitar controles durante la auditoría
        btnIniciarAuditoria.setEnabled(false);
        btnExaminar.setEnabled(false);
        txtRutaProyecto.setEditable(false);
        lblEstado.setText("Estado: Auditando... (esto puede tardar varios minutos)");
        modeloTabla.setRowCount(0);
        txtDetalles.setText("");

        // Crear el servicio
        OllamaClient cliente = new OllamaClient("http://localhost:11434", MODELO_USADO);
        servicio = new AuditoriaService(cliente, DB_PATH, MODELO_USADO, VERSION_PROMPT);

        // SwingWorker para ejecutar en segundo plano
        SwingWorker<AuditoriaService.ResultadoProyecto, Void> worker = 
            new SwingWorker<>() {
                private AuditoriaService.AuditoriaException error;

                @Override
                protected AuditoriaService.ResultadoProyecto doInBackground() throws Exception {
                    try {
                        return servicio.auditarProyecto(rutaProyectoSeleccionada);
                    } catch (AuditoriaService.AuditoriaException e) {
                        error = e;
                        return null;
                    }
                }

                @Override
                protected void done() {
                    // Restaurar controles
                    btnIniciarAuditoria.setEnabled(true);
                    btnExaminar.setEnabled(true);
                    txtRutaProyecto.setEditable(true);

                    if (error != null) {
                        lblEstado.setText("Estado: Error en la auditoría");
                        JOptionPane.showMessageDialog(
                            MainFrame.this,
                            "Error durante la auditoría:\n" + error.getMessage(),
                            "Error de auditoría",
                            JOptionPane.ERROR_MESSAGE
                        );
                        return;
                    }

                    try {
                        AuditoriaService.ResultadoProyecto resultado = get();
                        mostrarResultados(resultado);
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

        worker.execute();
    }

    /**
     * FASE 4.5: Muestra los resultados en la tabla y actualiza el estado.
     */
    private void mostrarResultados(AuditoriaService.ResultadoProyecto resultado) {
        // Pintar hallazgos en la tabla
        for (AuditoriaService.ResultadoArchivo ra : resultado.resultados()) {
            for (com.cortana.modelo.Hallazgo h : ra.informe().hallazgos()) {
                modeloTabla.addRow(new Object[]{
                    ra.archivo().getFileName().toString(),
                    h.severidad(),
                    h.linea(),
                    h.descripcion()
                });
            }
        }

        // Actualizar estado
        int totalHallazgos = resultado.resultados().stream()
            .mapToInt(ra -> ra.informe().hallazgos().size())
            .sum();
        
        String mensaje = String.format(
            "Estado: Auditoría completada - %d archivos procesados, %d hallazgos, %d errores",
            resultado.totalArchivosProcesados(),
            totalHallazgos,
            resultado.totalArchivosFallidos()
        );
        lblEstado.setText(mensaje);

        // Si hubo errores, mostrar resumen
        if (resultado.tieneErrores()) {
            StringBuilder sb = new StringBuilder();
            sb.append("La auditoría terminó con errores:\n\n");
            for (AuditoriaService.ErrorArchivo ea : resultado.errores()) {
                sb.append("• ").append(ea.archivo().getFileName()).append(": ").append(ea.mensaje()).append("\n");
            }
            JOptionPane.showMessageDialog(
                this,
                sb.toString(),
                "Errores en la auditoría",
                JOptionPane.WARNING_MESSAGE
            );
        }
    }

    private void mostrarDetallesFilaSeleccionada() {
        int fila = tablaHallazgos.getSelectedRow();
        if (fila == -1) {
            txtDetalles.setText("");
            return;
        }
        String descripcion = (String) modeloTabla.getValueAt(fila, 3);
        txtDetalles.setText(descripcion != null ? descripcion : "");
    }

    private void mostrarError(String mensaje) {
        JOptionPane.showMessageDialog(
                this,
                mensaje,
                "Ruta inválida",
                JOptionPane.WARNING_MESSAGE
        );
    }

    // --- Getters para tests ---

    public Path getRutaProyectoSeleccionada() {
        return rutaProyectoSeleccionada;
    }

    public JButton getBtnIniciarAuditoria() {
        return btnIniciarAuditoria;
    }

    public JLabel getLblEstado() {
        return lblEstado;
    }

    public DefaultTableModel getModeloTabla() {
        return modeloTabla;
    }

    public javax.swing.JTable getTablaHallazgos() {
        return tablaHallazgos;
    }

    public JTextArea getTxtDetalles() {
        return txtDetalles;
    }

    public static void mostrar() {
        SwingUtilities.invokeLater(() -> {
            try {
                javax.swing.UIManager.setLookAndFeel(
                        javax.swing.UIManager.getSystemLookAndFeelClassName());
            } catch (Exception e) {
                // Fallback al look and feel por defecto
            }
            MainFrame frame = new MainFrame();
            frame.setVisible(true);
        });
    }
}