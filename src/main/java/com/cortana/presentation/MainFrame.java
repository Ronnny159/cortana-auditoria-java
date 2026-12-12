package com.cortana.presentation;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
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

/**
 * Ventana principal de Cortana.
 * 
 * Fase 4.1: Solo estructura visual.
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
            return false; // Tabla de solo lectura
        }
    };
    private final javax.swing.JTable tablaHallazgos = new javax.swing.JTable(modeloTabla);

    // --- Componentes del panel de detalles ---
    private final JTextArea txtDetalles = new JTextArea(5, 40);

    // --- Componentes de control y estado ---
    private final JButton btnIniciarAuditoria = new JButton("Iniciar auditoría");
    private final JLabel lblEstado = new JLabel("Estado: Esperando proyecto...");

    public MainFrame() {
        super("Cortana - Auditor de Código Java");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(1000, 700);
        setLocationRelativeTo(null); // Centrar en pantalla

        initComponents();
    }

    private void initComponents() {
        // Layout principal
        setLayout(new BorderLayout(8, 8));

        // === BARRA SUPERIOR: Selección de proyecto ===
        JPanel panelProyecto = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        panelProyecto.setBorder(BorderFactory.createTitledBorder("Proyecto a auditar"));
        panelProyecto.add(new JLabel("Ruta:"));
        panelProyecto.add(txtRutaProyecto);
        panelProyecto.add(btnExaminar);
        add(panelProyecto, BorderLayout.NORTH);

        // === ZONA CENTRAL: Tabla + Detalles (divididos) ===
        // Tabla de hallazgos
        tablaHallazgos.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        tablaHallazgos.setFillsViewportHeight(true);
        JScrollPane scrollTabla = new JScrollPane(tablaHallazgos);
        scrollTabla.setBorder(BorderFactory.createTitledBorder("Hallazgos"));

        // Panel de detalles
        txtDetalles.setEditable(false);
        txtDetalles.setLineWrap(true);
        txtDetalles.setWrapStyleWord(true);
        JScrollPane scrollDetalles = new JScrollPane(txtDetalles);
        scrollDetalles.setBorder(BorderFactory.createTitledBorder("Detalles del hallazgo seleccionado"));

        // Divisor vertical entre tabla y detalles
        JSplitPane splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, scrollTabla, scrollDetalles);
        splitPane.setDividerLocation(400);
        splitPane.setResizeWeight(0.7);
        add(splitPane, BorderLayout.CENTER);

        // === BARRA INFERIOR: Estado + Botón de acción ===
        JToolBar barraInferior = new JToolBar();
        barraInferior.setFloatable(false);
        barraInferior.setLayout(new FlowLayout(FlowLayout.LEFT, 16, 4));
        
        lblEstado.setPreferredSize(new Dimension(400, 24));
        barraInferior.add(lblEstado);
        
        // Espaciador para empujar el botón a la derecha
        barraInferior.add(new JLabel(""));
        
        btnIniciarAuditoria.setPreferredSize(new Dimension(200, 32));
        barraInferior.add(btnIniciarAuditoria);
        
        add(barraInferior, BorderLayout.SOUTH);
    }

    // --- Getters para que las siguientes fases puedan interactuar con la UI ---

    public JTextField getTxtRutaProyecto() {
        return txtRutaProyecto;
    }

    public JButton getBtnExaminar() {
        return btnExaminar;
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

    /**
     * Punto de entrada para lanzar la ventana desde App.
     * Garantiza que se ejecute en el Event Dispatch Thread (EDT).
     */
    public static void mostrar() {
        SwingUtilities.invokeLater(() -> {
            try {
                // Look and feel del sistema operativo (opcional, para que se vea nativo)
                javax.swing.UIManager.setLookAndFeel(
                        javax.swing.UIManager.getSystemLookAndFeelClassName());
            } catch (Exception e) {
                // Si falla, usamos el look and feel por defecto de Java
            }
            MainFrame frame = new MainFrame();
            frame.setVisible(true);
        });
    }
}