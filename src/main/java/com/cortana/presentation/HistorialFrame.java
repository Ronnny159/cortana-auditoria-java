package com.cortana.presentation;

import com.cortana.data.DatabaseConnection;
import com.cortana.data.InformeAuditoriaDAO;
import com.cortana.data.InformeAuditoriaDAO.InformeDetalle;
import com.cortana.modelo.Hallazgo;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.sql.SQLException;
import java.util.List;

public class HistorialFrame extends JFrame {

    private final String dbPath;
    private final DefaultTableModel modeloTabla;
    private final JTable tablaInformes;
    private final JTextArea txtDetalles;
    private final JSlider sliderPuntuacion;
    private final JLabel lblPuntuacion;
    private final JButton btnEliminar;

    private List<InformeDetalle> informesCacheados;

    public HistorialFrame(String dbPath) {
        super("Cortana - Historial de Auditorías");
        this.dbPath = dbPath;
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setSize(1000, 700);
        setLocationRelativeTo(null);

        modeloTabla = new DefaultTableModel(
            new Object[]{"ID", "Fecha", "Modelo", "Prompt", "Puntuación", "Hallazgos"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        tablaInformes = new JTable(modeloTabla);
        txtDetalles = new JTextArea(10, 50);
        sliderPuntuacion = new JSlider(0, 100, 0);
        lblPuntuacion = new JLabel("Puntuación mínima: 0");
        btnEliminar = new JButton("Eliminar informe");

        initComponents();
        initEventos();
        cargarInformes(0);
    }

    private void initComponents() {
        setLayout(new BorderLayout(8, 8));

        JPanel panelFiltros = new JPanel(new FlowLayout(FlowLayout.LEFT, 16, 8));
        panelFiltros.setBorder(BorderFactory.createTitledBorder("Filtros"));

        sliderPuntuacion.setMajorTickSpacing(25);
        sliderPuntuacion.setMinorTickSpacing(5);
        sliderPuntuacion.setPaintTicks(true);
        sliderPuntuacion.setPaintLabels(true);
        sliderPuntuacion.setPreferredSize(new Dimension(200, 60));
        panelFiltros.add(new JLabel("Puntuación mínima:"));
        panelFiltros.add(sliderPuntuacion);
        panelFiltros.add(lblPuntuacion);

        btnEliminar.setPreferredSize(new Dimension(150, 32));
        btnEliminar.setEnabled(false);
        panelFiltros.add(btnEliminar);

        add(panelFiltros, BorderLayout.NORTH);

        JScrollPane scrollTabla = new JScrollPane(tablaInformes);
        scrollTabla.setBorder(BorderFactory.createTitledBorder("Informes"));

        txtDetalles.setEditable(false);
        txtDetalles.setLineWrap(true);
        txtDetalles.setWrapStyleWord(true);
        JScrollPane scrollDetalles = new JScrollPane(txtDetalles);
        scrollDetalles.setBorder(BorderFactory.createTitledBorder("Detalles del informe seleccionado"));

        JSplitPane splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, scrollTabla, scrollDetalles);
        splitPane.setDividerLocation(350);
        splitPane.setResizeWeight(0.6);
        add(splitPane, BorderLayout.CENTER);
    }

    private void initEventos() {
        sliderPuntuacion.addChangeListener(e -> {
            int valor = sliderPuntuacion.getValue();
            lblPuntuacion.setText("Puntuación mínima: " + valor);
            cargarInformes(valor);
        });

        tablaInformes.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                mostrarDetallesFilaSeleccionada();
            }
        });

        btnEliminar.addActionListener(e -> eliminarInformeSeleccionado());
    }

    private void cargarInformes(int puntuacionMinima) {
        modeloTabla.setRowCount(0);
        informesCacheados = null;
        txtDetalles.setText("");
        btnEliminar.setEnabled(false);

        try (DatabaseConnection db = new DatabaseConnection(dbPath)) {
            db.inicializarEsquema();
            InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());
            informesCacheados = dao.listarInformes(puntuacionMinima);

            for (InformeDetalle info : informesCacheados) {
                modeloTabla.addRow(new Object[]{
                    info.id(),
                    info.fechaCreacion(),
                    info.modelo(),
                    info.versionPrompt(),
                    info.puntuacion(),
                    info.hallazgos().size()
                });
            }

        } catch (SQLException e) {
            JOptionPane.showMessageDialog(this,
                "Error al cargar historial: " + e.getMessage(),
                "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void mostrarDetallesFilaSeleccionada() {
        int fila = tablaInformes.getSelectedRow();
        if (fila == -1 || informesCacheados == null || fila >= informesCacheados.size()) {
            txtDetalles.setText("");
            btnEliminar.setEnabled(false);
            return;
        }

        InformeDetalle info = informesCacheados.get(fila);
        btnEliminar.setEnabled(true);

        StringBuilder sb = new StringBuilder();
        sb.append("ID: ").append(info.id()).append("\n");
        sb.append("Fecha: ").append(info.fechaCreacion()).append("\n");
        sb.append("Modelo: ").append(info.modelo()).append("\n");
        sb.append("Prompt: ").append(info.versionPrompt()).append("\n");
        sb.append("Puntuación: ").append(info.puntuacion()).append("/100\n");
        sb.append("Hash: ").append(info.hashCodigo()).append("\n\n");
        sb.append("RESUMEN:\n").append(info.resumen()).append("\n\n");
        sb.append("HALLAZGOS (").append(info.hallazgos().size()).append("):\n");

        for (int i = 0; i < info.hallazgos().size(); i++) {
            Hallazgo h = info.hallazgos().get(i);
            sb.append("\n[").append(i + 1).append("] ").append(h.severidad())
              .append(" - Línea ").append(h.linea()).append("\n");
            sb.append("Problema: ").append(h.descripcion()).append("\n");
            sb.append("Solución: ").append(h.recomendacion()).append("\n");
        }

        txtDetalles.setText(sb.toString());
        txtDetalles.setCaretPosition(0);
    }

    private void eliminarInformeSeleccionado() {
        int fila = tablaInformes.getSelectedRow();
        if (fila == -1 || informesCacheados == null || fila >= informesCacheados.size()) {
            return;
        }

        InformeDetalle info = informesCacheados.get(fila);

        // === CORRECCIÓN REVISOR (Punto 2) ===
        // DOCUMENTACIÓN DE COMPORTAMIENTO:
        // Al eliminar un informe desde el historial, se elimina también su entrada
        // de caché (porque la caché vive en la misma tabla informes_auditoria).
        // 
        // Consecuencia: si el usuario vuelve a auditar el mismo archivo con el
        // mismo modelo y prompt, Cortana NO encontrará el informe cacheado y
        // volverá a consultar Ollama.
        // 
        // Esto es intencional: el usuario pidió borrar el informe, así que
        // Cortana respeta esa decisión y no lo "recuerda" en caché.
        // 
        // Si en el futuro se quiere separar "ocultar del historial" de "invalidar
        // caché", habría que añadir una columna `visible` en lugar de DELETE.
        // === Fin documentación ===

        int confirmacion = JOptionPane.showConfirmDialog(this,
            "¿Eliminar informe ID " + info.id() + "?\n\n" +
            "Esta acción eliminará el informe y sus " + info.hallazgos().size() + " hallazgos.\n" +
            "⚠️ También invalidará la caché: si vuelves a auditar ese archivo,\n" +
            "Cortana consultará Ollama nuevamente.\n\n" +
            "No se puede deshacer.",
            "Confirmar eliminación",
            JOptionPane.YES_NO_OPTION,
            JOptionPane.WARNING_MESSAGE);

        if (confirmacion != JOptionPane.YES_OPTION) {
            return;
        }

        try (DatabaseConnection db = new DatabaseConnection(dbPath)) {
            db.inicializarEsquema();
            InformeAuditoriaDAO dao = new InformeAuditoriaDAO(db.getConnection());
            boolean eliminado = dao.eliminarInforme(info.id());

            if (eliminado) {
                JOptionPane.showMessageDialog(this,
                    "Informe eliminado correctamente.\n" +
                    "La caché asociada a ese hash también quedó invalidada.",
                    "Éxito", JOptionPane.INFORMATION_MESSAGE);
                cargarInformes(sliderPuntuacion.getValue());
            } else {
                JOptionPane.showMessageDialog(this,
                    "No se pudo eliminar el informe.",
                    "Error", JOptionPane.ERROR_MESSAGE);
            }

        } catch (SQLException e) {
            JOptionPane.showMessageDialog(this,
                "Error al eliminar: " + e.getMessage(),
                "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    public static void mostrar(String dbPath) {
        SwingUtilities.invokeLater(() -> {
            HistorialFrame frame = new HistorialFrame(dbPath);
            frame.setVisible(true);
        });
    }
}