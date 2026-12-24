package com.growfin.stockpilot.movement;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

final class MovementFingerprint {

    private MovementFingerprint() {
    }

    static String of(MovementRequest request) {
        // Use typed fields in a fixed order, so JSON field order does not matter. Length prefixes
        // keep text containing separators unambiguous and distinguish an empty string from null.
        String canonical = request.itemId() + "|" + request.type().name() + "|" + request.quantity()
                + "|" + request.direction() + "|" + encode(request.reason()) + encode(request.reference());
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static String encode(String value) {
        return value == null ? "-1:" : value.length() + ":" + value;
    }
}
