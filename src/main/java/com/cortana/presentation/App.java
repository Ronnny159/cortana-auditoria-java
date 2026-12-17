package com.cortana.presentation;

/**
 * Punto de entrada de la aplicación Cortana.
 * 
 * Fase 4: Inicia la interfaz gráfica Swing.
 * La lógica de auditoría y persistencia se dispara desde MainFrame
 * a través de AuditoriaService (en fases posteriores).
 */
public class App {

    public static void main(String[] args) {
        MainFrame.mostrar();
    }
}