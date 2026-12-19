package povertycraft.economy;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.packs.resources.ResourceManager;
import povertycraft.PovertyCraft;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Disposable server-side cache of raw prices only. Derived prices are never read from it. */
final class RawPriceCache {
    private static final String FORMAT = "3";
    private static final String ALGORITHM = "natural-supply-12";
    private static final com.google.gson.Gson JSON = new GsonBuilder().setPrettyPrinting().create();

    private RawPriceCache() {}

    static Map<String, Long> load(ResourceManager resources, Path path, Set<String> recipeResults) {
        if (path == null) return VanillaYield.estimatePrices(resources, recipeResults).prices();
        String hash;
        try {
            hash = fingerprint(resources, recipeResults);
        } catch (RuntimeException exception) {
            PovertyCraft.LOGGER.warn("Cannot fingerprint raw prices; calculating without cache", exception);
            return VanillaYield.estimatePrices(resources, recipeResults).prices();
        }
        var cached = read(path, hash);
        if (cached != null) {
            PovertyCraft.LOGGER.info("PovertyCraft raw price cache hit: {}", hash);
            return cached;
        }
        PovertyCraft.LOGGER.info("PovertyCraft calculating raw prices: {}", hash);
        var estimates = VanillaYield.estimatePrices(resources, recipeResults);
        write(path, hash, estimates);
        return estimates.prices();
    }

    static String fingerprint(ResourceManager resources, Set<String> recipeResults) {
        var digest = digest();
        part(digest, FORMAT);
        part(digest, ALGORITHM);
        var files = new TreeMap<net.minecraft.resources.Identifier, net.minecraft.server.packs.resources.Resource>();
        for (String directory : new String[]{"worldgen", "loot_table", "tags", "recipe", "raw_resource_sources", "market_transformations", "mob_products"}) {
            files.putAll(resources.listResources(directory, id -> id.getPath().endsWith(".json")));
        }
        resources.getResource(PovertyCraft.id("raw_rules.json")).ifPresent(resource -> files.put(PovertyCraft.id("raw_rules.json"), resource));
        resources.getResource(PovertyCraft.id("item_families.json")).ifPresent(resource -> files.put(PovertyCraft.id("item_families.json"), resource));
        files.forEach((id, resource) -> {
            part(digest, id.toString());
            try (var stream = resource.open()) {
                byte[] buffer = new byte[8192];
                var content = digest();
                int count;
                while ((count = stream.read(buffer)) != -1) content.update(buffer, 0, count);
                part(digest, content.digest());
            } catch (IOException exception) {
                throw new IllegalStateException("Cannot fingerprint " + id, exception);
            }
        });
        // These mappings and resolved tags may also be supplied by mods at runtime.
        var registry = new TreeMap<String, String>();
        for (var block : BuiltInRegistries.BLOCK) {
            String tags = block.builtInRegistryHolder().tags().map(tag -> tag.location().toString()).sorted()
                    .collect(java.util.stream.Collectors.joining(","));
            String age = block instanceof net.minecraft.world.level.block.CropBlock crop ? Integer.toString(crop.getMaxAge()) : "";
            registry.put("block/" + BuiltInRegistries.BLOCK.getKey(block),
                    block.getLootTable().map(key -> key.identifier().toString()).orElse("") + "|" + block.getClass().getName() + "|" + tags + "|" + age);
        }
        for (var entity : BuiltInRegistries.ENTITY_TYPE) {
            registry.put("entity/" + BuiltInRegistries.ENTITY_TYPE.getKey(entity),
                    entity.getDefaultLootTable().map(key -> key.identifier().toString()).orElse(""));
        }
        for (var item : BuiltInRegistries.ITEM) {
            String tags = item.builtInRegistryHolder().tags().map(tag -> tag.location().toString()).sorted()
                    .collect(java.util.stream.Collectors.joining(","));
            registry.put("item/" + BuiltInRegistries.ITEM.getKey(item), item.getClass().getName() + "|" + tags);
        }
        for (var mod : net.fabricmc.loader.api.FabricLoader.getInstance().getAllMods()) {
            var metadata = mod.getMetadata();
            registry.put("mod/" + metadata.getId(), metadata.getVersion().getFriendlyString());
        }
        registry.forEach((key, value) -> { part(digest, key); part(digest, value); });
        recipeResults.stream().sorted().forEach(result -> part(digest, result));
        return HexFormat.of().formatHex(digest.digest());
    }

    private static Map<String, Long> read(Path path, String hash) {
        if (!Files.isRegularFile(path)) return null;
        try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            var root = JsonParser.parseReader(reader).getAsJsonObject();
            if (!FORMAT.equals(root.get("format").getAsString()) || !hash.equals(root.get("inputs_sha256").getAsString())) return null;
            var prices = new TreeMap<String, Long>();
            root.getAsJsonObject("prices").entrySet().forEach(entry -> {
                long cents = entry.getValue().getAsLong();
                var id = net.minecraft.resources.Identifier.parse(entry.getKey());
                if (cents < 1 || cents > 500_000 || !BuiltInRegistries.ITEM.containsKey(id))
                    throw new IllegalArgumentException("Invalid cached price: " + entry.getKey());
                prices.put(entry.getKey(), cents);
            });
            var origins = new TreeMap<String, String>();
            root.getAsJsonObject("origins").entrySet().forEach(entry -> origins.put(entry.getKey(), entry.getValue().getAsString()));
            if (!origins.keySet().equals(prices.keySet())
                    || !root.get("prices_sha256").getAsString().equals(priceHash(prices, origins)))
                throw new IllegalArgumentException("Price checksum mismatch");
            // The checksum can be recomputed by anyone; only a signature made with this installation's key is trusted.
            var signature = root.get("signature");
            if (signature == null || !CacheSigner.verify(hash + "|" + root.get("prices_sha256").getAsString(), signature.getAsString()))
                throw new IllegalArgumentException("Price signature mismatch");
            return prices;
        } catch (IOException | RuntimeException exception) {
            PovertyCraft.LOGGER.warn("Ignoring invalid raw price cache {}: {}", path, exception.getMessage());
            return null;
        }
    }

    private static void write(Path path, String hash, VanillaYield.Estimates estimates) {
        Path temporary = null;
        try {
            String pricesHash = priceHash(estimates.prices(), estimates.origins());
            String signature = CacheSigner.sign(hash + "|" + pricesHash);
            if (signature == null) return;
            Files.createDirectories(path.toAbsolutePath().getParent());
            var root = new com.google.gson.JsonObject();
            root.addProperty("format", FORMAT);
            root.addProperty("algorithm", ALGORITHM);
            root.addProperty("inputs_sha256", hash);
            root.addProperty("prices_sha256", pricesHash);
            root.addProperty("signature", signature);
            root.add("prices", JSON.toJsonTree(new TreeMap<>(estimates.prices())));
            root.add("origins", JSON.toJsonTree(new TreeMap<>(estimates.origins())));
            temporary = Files.createTempFile(path.toAbsolutePath().getParent(), "raw-prices-", ".tmp");
            Files.writeString(temporary, JSON.toJson(root), StandardCharsets.UTF_8);
            try {
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            PovertyCraft.LOGGER.warn("Cannot persist raw price cache {}: {}", path, exception.getMessage());
        } finally {
            if (temporary != null) try { Files.deleteIfExists(temporary); } catch (IOException ignored) { }
        }
    }

    static String priceHash(Map<String, Long> prices, Map<String, String> origins) {
        var digest = digest();
        new TreeMap<>(prices).forEach((item, price) -> {
            part(digest, item);
            part(digest, price.toString());
            part(digest, origins.getOrDefault(item, ""));
        });
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException exception) { throw new IllegalStateException(exception); }
    }

    private static void part(MessageDigest digest, String value) { part(digest, value.getBytes(StandardCharsets.UTF_8)); }
    private static void part(MessageDigest digest, byte[] value) {
        digest.update(ByteBuffer.allocate(4).putInt(value.length).array());
        digest.update(value);
    }
}
