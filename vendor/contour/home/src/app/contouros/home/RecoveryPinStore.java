package app.contouros.home;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * MG2 codec, identical in system_server. Only LockSettingsService owns the record.
 * This class has no storage access, preference override or independent unlock API.
 */
final class RecoveryPinStore {
    private RecoveryPinStore() {}

    private static final int ITERATIONS = 200_000;
    private static final int BYTES = 32;
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) out.append(HEX[(b & 255) >>> 4]).append(HEX[b & 15]);
        return out.toString();
    }

    private static byte[] fromHex(String value) {
        if (value.length() != 2 * BYTES) return null;
        byte[] out = new byte[BYTES];
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            int digit = c >= '0' && c <= '9' ? c - '0'
                    : (c >= 'a' && c <= 'f' ? c - 'a' + 10 : -1);
            if (digit < 0) return null;
            out[i / 2] = (byte) ((out[i / 2] << 4) | digit);
        }
        return out;
    }

    private static String prefix(String type, int grid) {
        boolean pattern = "PATTERN".equals(type);
        if (pattern ? (grid < 3 || grid > 6)
                : (grid != 0 || !("PIN".equals(type) || "PASSWORD".equals(type)))) {
            throw new IllegalArgumentException("Invalid lock type");
        }
        return "MG2:" + type + ":" + grid + ":" + ITERATIONS + ":";
    }

    // LockscreenCredential uses one ASCII byte per allowed character. Pattern dots
    // are encoded by Android as '1' + row * gridSize + column, not decimal strings.
    private static byte[] derive(String type, int grid, byte[] raw, byte[] salt)
            throws GeneralSecurityException {
        if (salt == null || salt.length != BYTES || raw == null || raw.length == 0) {
            throw new IllegalArgumentException("Missing lock material");
        }
        char[] chars = new char[raw.length];
        PBEKeySpec spec = null;
        try {
            for (int i = 0; i < raw.length; i++) {
                int b = raw[i] & 255;
                if (b < 32 || b > 127 || ("PIN".equals(type) && (b < '0' || b > '9'))
                        || ("PATTERN".equals(type) && (b < '1' || b >= '1' + grid * grid))) {
                    throw new IllegalArgumentException("Invalid lock encoding");
                }
                chars[i] = (char) b;
            }
            spec = new PBEKeySpec(chars, salt, ITERATIONS, BYTES * 8);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
        } finally {
            Arrays.fill(chars, '\0');
            if (spec != null) spec.clearPassword();
        }
    }

    static String formatRecord(String type, int grid, byte[] raw, byte[] salt)
            throws GeneralSecurityException {
        String tag = prefix(type, grid);
        byte[] key = derive(type, grid, raw, salt);
        try {
            return tag + hex(salt) + ":" + hex(key) + "\n";
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    static String newRecord(String type, int grid, byte[] raw) throws GeneralSecurityException {
        byte[] salt = new byte[BYTES];
        new SecureRandom().nextBytes(salt);
        return formatRecord(type, grid, raw, salt);
    }

    // For checking synchronization only after Android has already authenticated the owner.
    static boolean matches(String record, String type, int grid, byte[] raw)
            throws GeneralSecurityException {
        String tag = prefix(type, grid);
        int n = tag.length();
        if (record == null || record.length() != n + 130 || !record.startsWith(tag)
                || record.charAt(n + 64) != ':' || !record.endsWith("\n")) return false;
        byte[] salt = fromHex(record.substring(n, n + 64));
        byte[] expected = fromHex(record.substring(n + 65, n + 129));
        if (salt == null || expected == null) return false;
        byte[] key = derive(type, grid, raw, salt);
        try {
            return MessageDigest.isEqual(key, expected);
        } finally {
            Arrays.fill(key, (byte) 0);
            Arrays.fill(expected, (byte) 0);
        }
    }
}
