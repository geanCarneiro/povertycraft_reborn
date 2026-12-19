package povertycraft.economy;

import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.LinkedHashSet;
import java.util.Set;

public final class RawPriceCacheTest {
    private RawPriceCacheTest() {}

    public static void verify(ResourceManager resources, Path world) {
        Path directory = null;
        Path file = null;
        try {
            var ordered = new LinkedHashSet<>(java.util.List.of("minecraft:oak_planks", "minecraft:stick"));
            var reversed = new LinkedHashSet<>(java.util.List.of("minecraft:stick", "minecraft:oak_planks"));
            String hash = RawPriceCache.fingerprint(resources, ordered);
            if (!hash.equals(RawPriceCache.fingerprint(resources, reversed))
                    || hash.equals(RawPriceCache.fingerprint(resources, Set.of("minecraft:stick")))) {
                throw new AssertionError("Raw input fingerprint is not stable or does not track changes");
            }
            directory = Files.createTempDirectory(world, "povertycraft-test-");
            file = directory.resolve("raw_prices.json");
            var calculated = RawPriceCache.load(resources, file, ordered);
            var sentinel = FileTime.fromMillis(1_000_000);
            Files.setLastModifiedTime(file, sentinel);
            if (!calculated.equals(RawPriceCache.load(resources, file, reversed))
                    || !Files.getLastModifiedTime(file).equals(sentinel)) {
                throw new AssertionError("A valid raw price cache was not reused");
            }
            Files.writeString(file, "{broken");
            if (!calculated.equals(RawPriceCache.load(resources, file, ordered))) {
                throw new AssertionError("A corrupt raw price cache was not rebuilt");
            }
            String previous = Files.readString(file);
            RawPriceCache.load(resources, file, Set.of("minecraft:stick"));
            if (previous.equals(Files.readString(file))) {
                throw new AssertionError("Changed input did not invalidate the raw price cache");
            }
        } catch (IOException exception) {
            throw new AssertionError(exception);
        } finally {
            try {
                if (file != null) Files.deleteIfExists(file);
                if (directory != null) Files.deleteIfExists(directory);
            } catch (IOException exception) {
                throw new AssertionError(exception);
            }
        }
    }
}
