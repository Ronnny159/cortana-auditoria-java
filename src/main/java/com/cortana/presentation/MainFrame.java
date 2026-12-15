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
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Ventana principal de Cortana.
 * 
 * Fase 4.2: Selector de directorios con validación.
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
        btnIniciarAuditoria.setEnabled(false); // Deshabilitado hasta que haya ruta válida
        barraInferior.add(btnIniciarAuditoria);
        
        add(barraInferior, BorderLayout.SOUTH);
    }

    /**
     * Fase 4.2: Conecta los eventos del selector de directorios.
     */
    private void initEventos() {
        // Evento del botón "Examinar..."
        btnExaminar.addActionListener(e -> seleccionarDirectorio());

        // Evento al cambiar el texto manualmente (validación en tiempo real)
        txtRutaProyecto.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { validarRutaManual(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { validarRutaManual(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { validarRutaManual(); }
        });

        // Evento al seleccionar una fila de la tabla (muestra detalles)
        tablaHallazgos.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                mostrarDetallesFilaSeleccionada();
            }
        });
    }

    /**
     * Abre el JFileChooser para seleccionar un directorio.
     */
    private void seleccionarDirectorio() {
        JFileChooser chooser = new JFileChooser();
        
        // CAMBIO CLAVE: permitir ver archivos y directorios
        chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        chooser.setDialogTitle("Seleccionar proyecto Java");
        chooser.setAcceptAllFileFilterUsed(false);
        
        // Filtro personalizado: muestra carpetas y archivos .java
        chooser.addChoosableFileFilter(new javax.swing.filechooser.FileFilter() {
            @Override
            public boolean accept(File f) {
                return f.isDirectory() || f.getName().toLowerCase().endsWith(".java");
            }
            
            @Override
            public String getDescription() {
                return "Archivos Java (*.java) y carpetas";
            }
        });
        
        // Si ya hay una ruta válida, abrir desde ahí
        if (rutaProyectoSeleccionada != null) {
            chooser.setCurrentDirectory(rutaProyectoSeleccionada.toFile());
        }

        int resultado = chooser.showOpenDialog(this);
        if (resultado == JFileChooser.APPROVE_OPTION) {
            File seleccionado = chooser.getSelectedFile();
            procesarDirectorioSeleccionado(seleccionado.toPath());
        }
    }

    /**
     * Valida el directorio seleccionado y actualiza la UI.
     */
    private void procesarDirectorioSeleccionado(Path directorio) {
        // Validación 1: existe
        if (!Files.exists(directorio)) {
            mostrarError("La ruta seleccionada no existe:\n" + directorio);
            return;
        }

        // Validación 2: es un directorio
        if (!Files.isDirectory(directorio)) {
            mostrarError("La ruta seleccionada no es un directorio:\n" + directorio);
            return;
        }

        // Validación 3: contiene archivos Java
        List<Path> archivosJava;
        try (Stream<Path> stream = Files.walk(directorio)) {
            archivosJava = stream
                    .filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .collect(Collectors.toList());
        } catch (IOException e) {
            mostrarError("No se pudo leer el directorio:\n" + e.getMessage());
            return;
        }

        if (archivosJava.isEmpty()) {
            mostrarError("El directorio no contiene archivos Java:\n" + directorio);
            return;
        }

        // TODO OK: ruta válida
        rutaProyectoSeleccionada = directorio;
        txtRutaProyecto.setText(directorio.toString());
        btnIniciarAuditoria.setEnabled(true);
        lblEstado.setText("Estado: Proyecto válido (" + archivosJava.size() + " archivos Java detectados)");
        
        // Limpiar tabla y detalles de auditorías anteriores
        modeloTabla.setRowCount(0);
        txtDetalles.setText("");
    }

    /**
     * Valida la ruta cuando el usuario la escribe manualmente.
     */
    private void validarRutaManual() {
        String texto = txtRutaProyecto.getText().trim();
        if (texto.isEmpty()) {
            rutaProyectoSeleccionada = null;
            btnIniciarAuditoria.setEnabled(false);
            lblEstado.setText("Estado: Esperando proyecto...");
            return;
        }

        Path ruta = Path.of(texto);
        if (Files.exists(ruta) && Files.isDirectory(ruta)) {
            try (Stream<Path> stream = Files.walk(ruta)) {
                long count = stream
                        .filter(Files::isRegularFile)
                        .filter(p -> p.toString().endsWith(".java"))
                        .count();
                if (count > 0) {
                    rutaProyectoSeleccionada = ruta;
                    btnIniciarAuditoria.setEnabled(true);
                    lblEstado.setText("Estado: Proyecto válido (" + count + " archivos Java detectados)");
                    return;
                }
            } catch (IOException ignored) {
            }
        }

        // Ruta inválida
        rutaProyectoSeleccionada = null;
        btnIniciarAuditoria.setEnabled(false);
        lblEstado.setText("Estado: Ruta inválida o sin archivos Java");
    }

    /**
     * Muestra los detalles del hallazgo seleccionado en el panel inferior.
     * Fase 4.2: preparada para cuando tengamos datos reales.
     */
    private void mostrarDetallesFilaSeleccionada() {
        int fila = tablaHallazgos.getSelectedRow();
        if (fila == -1) {
            txtDetalles.setText("");
            return;
        }

        // Por ahora solo mostramos la descripción.
        // En Fase 4.5 conectaremos con el modelo de dominio completo.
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