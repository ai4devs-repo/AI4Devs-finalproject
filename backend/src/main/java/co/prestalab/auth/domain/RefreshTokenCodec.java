package co.prestalab.auth.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Generacion y resumen del refresh token (ADR 2.6.2): 32 bytes aleatorios en Base64URL; el servidor solo guarda su
 * SHA-256 (el token tiene 256 bits de entropia, por eso no hace falta BCrypt y se puede buscar por indice).
 */
public final class RefreshTokenCodec {

    private static final int TOKEN_BYTES = 32;
    /** Un token valido mide 43 caracteres; se corta cualquier valor mucho mayor antes de calcular nada. */
    private static final int MAX_RAW_LENGTH = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private RefreshTokenCodec() {}

    /** Token opaco nuevo, listo para la cookie. */
    public static String generate() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** SHA-256 de 32 bytes del token recibido, o {@code null} si el valor no puede ser un token nuestro. */
    public static byte[] hash(String raw) {
        if (raw == null || raw.isBlank() || raw.length() > MAX_RAW_LENGTH) {
            return null;
        }
        return sha256(raw);
    }

    /** Huella corta y no reversible (12 hex) para registrar un dato sensible, como un correo, sin escribirlo. */
    public static String fingerprint(String value) {
        return HexFormat.of().formatHex(sha256(value == null ? "" : value)).substring(0, 12);
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 no disponible", ex);
        }
    }
}
