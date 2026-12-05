package com.zyneonstudios.apex.nexapp.server.config;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * The secret of this launch for the local API. It is generated at start (256 bits), every request to {@code /api}
 * has to send it in the {@value #HEADER} header (see {@link LocalOnlyFilter}), and the page only gets it through the
 * native window bridge. It never goes into URLs, cookies, files, logs or error messages.
 */
public final class ApiSecret {

    /** The header that carries the secret. */
    public static final String HEADER = "X-NEX-Secret";

    /** The secret of this launch, Base64 without padding. */
    private static final String VALUE = generate();

    /** Not instantiable. */
    private ApiSecret() {
    }

    /**
     * @return the secret, only to be handed to the native window bridge
     */
    public static String value() {
        return VALUE;
    }

    /**
     * Compares a candidate with the secret in constant time.
     *
     * @param candidate the value of the {@value #HEADER} header, may be {@code null}
     * @return {@code true} if it is the secret
     */
    public static boolean matches(String candidate) {
        if (candidate == null) return false;
        return MessageDigest.isEqual(VALUE.getBytes(StandardCharsets.UTF_8), candidate.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @return a new random secret
     */
    private static String generate() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
