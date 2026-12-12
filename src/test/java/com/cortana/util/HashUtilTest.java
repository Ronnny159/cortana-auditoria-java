package com.cortana.util;

import org.junit.Test;
import static org.junit.Assert.*;

public class HashUtilTest {

    @Test
    public void testMismoCodigoMismoHash() {
        String codigo = "public class Hola { }";
        assertEquals(HashUtil.sha256(codigo), HashUtil.sha256(codigo));
    }

    @Test
    public void testCodigoDiferenteHashDiferente() {
        assertNotEquals(
            HashUtil.sha256("public class A { }"),
            HashUtil.sha256("public class B { }")
        );
    }

    @Test
    public void testCambioMinimoCambiaHash() {
        assertNotEquals(
            HashUtil.sha256("int x = 1;"),
            HashUtil.sha256("int x = 2;")
        );
    }

    @Test
    public void testLongitudHashEs64Caracteres() {
        assertEquals(64, HashUtil.sha256("test").length());
    }

    @Test
    public void testHashEsHexadecimal() {
        assertTrue(HashUtil.sha256("test").matches("[0-9a-f]+"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testTextoNuloLanzaExcepcion() {
        HashUtil.sha256(null);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testTextoVacioLanzaExcepcion() {
        HashUtil.sha256("");
    }

    @Test
    public void testCaracteresUTF8() {
        assertNotEquals(
            HashUtil.sha256("Código con ñ"),
            HashUtil.sha256("Codigo con n")
        );
    }

    @Test
    public void testEsHashSha256ValidoAceptaHashCorrecto() {
        assertTrue(HashUtil.esHashSha256Valido(HashUtil.sha256("test")));
    }

    @Test
    public void testEsHashSha256ValidoRechazaHashCorto() {
        assertFalse(HashUtil.esHashSha256Valido("abc123"));
    }

    @Test
    public void testEsHashSha256ValidoRechazaNull() {
        assertFalse(HashUtil.esHashSha256Valido(null));
    }

    @Test
    public void testEsHashSha256ValidoRechazaCaracteresInvalidos() {
        assertFalse(HashUtil.esHashSha256Valido("g".repeat(64)));
    }
}