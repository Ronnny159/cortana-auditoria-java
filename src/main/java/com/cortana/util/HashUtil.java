package com.cortana.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public final class HashUtil {

    private HashUtil() {
        // Clase utilitaria, no instanciable
    }

    public static String sha256(String texto) {
        if (texto == null || texto.isEmpty()) {
            throw new IllegalArgumentException("El texto no puede ser nulo ni vacío");
        }

        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(texto.getBytes(StandardCharsets.UTF_8));
            return bytesToHex(hashBytes);
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 está garantizado en todas las implementaciones de Java
            throw new RuntimeException("SHA-256 no disponible en esta JVM", e);
        }
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}