package povertycraft.economy;

import net.fabricmc.loader.api.FabricLoader;
import povertycraft.PovertyCraft;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Signs cache files with a secret that lives in the game's config folder, outside any world.
 * A world copied from someone else carries signatures made with a different key, so its caches are
 * recalculated instead of trusted. Plain checksums cannot give this guarantee: anyone can recompute them.
 */
final class CacheSigner {
    private static final int KEY_BYTES = 32;
    private static byte[] key;

    private CacheSigner() {}

    /** Hex HMAC-SHA256 of the data, or null when no key is available (callers then skip the cache). */
    static synchronized String sign(String data) {
        byte[] secret = key();
        if (secret == null) return null;
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException(exception);
        }
    }

    static boolean verify(String data, String signature) {
        String expected = sign(data);
        return expected != null && signature != null
                && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), signature.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] key() {
        if (key != null) return key;
        Path file = FabricLoader.getInstance().getConfigDir().resolve("povertycraft").resolve("cache.key");
        try {
            Files.createDirectories(file.getParent());
            try {
                byte[] created = new byte[KEY_BYTES];
                new SecureRandom().nextBytes(created);
                Files.writeString(file, HexFormat.of().formatHex(created), StandardOpenOption.CREATE_NEW);
            } catch (FileAlreadyExistsException ignored) {
                // Another start already created it.
            }
            byte[] stored = HexFormat.of().parseHex(Files.readString(file).strip());
            if (stored.length != KEY_BYTES) throw new IllegalArgumentException("Unexpected key length " + stored.length);
            key = stored;
        } catch (IOException | RuntimeException exception) {
            PovertyCraft.LOGGER.warn("Cannot use cache signing key {}; price caches are disabled: {}", file, exception.getMessage());
        }
        return key;
    }
}
