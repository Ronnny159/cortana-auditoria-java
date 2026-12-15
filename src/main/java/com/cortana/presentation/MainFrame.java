package com.cortana.presentation;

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
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.stream.Stream;

/**
 * Ventana principal de Cortana.
 * 
 * Fase 4.2 (corregida): Selector de directorios con validación robusta.
 * Aún no conecta con Ollama, SQLite ni AuditoriaService.
 */
public class MainFrame extends JFrame {

    // --- Componentes de la sección "Proyecto" ---
    private final JTextField txtRutaProyecto = new JTextField(30);
    private final JButton btnExaminar = new JButton("Examinar...");

    // --- Componentes de la tabla de hallazgos ---
    private final DefaultTableModel modeloTabla = new DefaultTableModel(
            new Object[]{"Severidad", "Línea", "Descripción"}, 0) {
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
        barraInferior.add(new JLabel(""));
        
        btnIniciarAuditoria.setPreferredSize(new Dimension(200, 32));
        btnIniciarAuditoria.setEnabled(false);
        barraInferior.add(btnIniciarAuditoria);
        
        add(barraInferior, BorderLayout.SOUTH);
    }

    private void initEventos() {
        btnExaminar.addActionListener(e -> seleccionarDirectorio());

        // P1 (CORREGIDO): ya no hace Files.walk() en cada cambio de texto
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
    }

    /**
     * Abre el JFileChooser para seleccionar un directorio.
     * P3 (CORREGIDO): vuelve a DIRECTORIES_ONLY para ser coherente con la validación.
     */
    private void seleccionarDirectorio() {
        JFileChooser chooser = new JFileChooser();
        
        // P3: DIRECTORIES_ONLY - solo se pueden elegir carpetas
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

    /**
     * Valida el directorio seleccionado desde el JFileChooser.
     * P4 (CORREGIDO): captura también UncheckedIOException.
     */
    private void procesarDirectorioSeleccionado(Path directorio) {
        if (!Files.exists(directorio)) {
            mostrarError("La ruta seleccionada no existe:\n" + directorio);
            return;
        }

        if (!Files.isDirectory(directorio)) {
            mostrarError("La ruta seleccionada no es un directorio:\n" + directorio);
            return;
        }

        // P4: capturamos tanto IOException como UncheckedIOException
        long cantidadJava;
        try (Stream<Path> stream = Files.walk(directorio)) {
            cantidadJava = stream
                    .filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .count();
        } catch (IOException | UncheckedIOException e) {
            mostrarError("No se pudo leer el directorio (posibles problemas de permisos):\n" + e.getMessage());
            return;
        }

        if (cantidadJava == 0) {
            mostrarError("El directorio no contiene archivos Java:\n" + directorio);
            return;
        }

        // TODO OK
        rutaProyectoSeleccionada = directorio;
        txtRutaProyecto.setText(directorio.toString());
        btnIniciarAuditoria.setEnabled(true);
        lblEstado.setText("Estado: Proyecto válido (" + cantidadJava + " archivos Java detectados)");
        
        modeloTabla.setRowCount(0);
        txtDetalles.setText("");
    }

    /**
     * P1 (CORREGIDO): validación LIGERA en el EDT.
     * Solo comprueba existencia y tipo de directorio, SIN recorrer archivos.
     * 
     * P2 (CORREGIDO): captura InvalidPathException para rutas con caracteres inválidos.
     */
    private void validarRutaManual() {
        String texto = txtRutaProyecto.getText().trim();
        if (texto.isEmpty()) {
            rutaProyectoSeleccionada = null;
            btnIniciarAuditoria.setEnabled(false);
            lblEstado.setText("Estado: Esperando proyecto...");
            return;
        }

        // P2: proteger contra rutas con caracteres inválidos (ej: "C:\a<>" en Windows)
        Path ruta;
        try {
            ruta = Path.of(texto);
        } catch (InvalidPathException e) {
            rutaProyectoSeleccionada = null;
            btnIniciarAuditoria.setEnabled(false);
            lblEstado.setText("Estado: Ruta con formato inválido");
            return;
        }

        // P1: validación ligera - solo existencia y tipo, sin Files.walk()
        if (Files.exists(ruta) && Files.isDirectory(ruta)) {
            rutaProyectoSeleccionada = ruta;
            btnIniciarAuditoria.setEnabled(true);
            lblEstado.setText("Estado: Directorio válido (conteo de archivos se hará al auditar)");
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

    private void mostrarDetallesFilaSeleccionada() {
        int fila = tablaHallazgos.getSelectedRow();
        if (fila == -1) {
            txtDetalles.setText("");
            return;
        }
        String descripcion = (String) modeloTabla.getValueAt(fila, 2);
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

    // --- Getters para fases posteriores ---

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