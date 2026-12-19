package povertycraft.economy;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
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
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Disposable cache of derived calculation stages. Raw world generation has its own cache. */
final class DerivedPriceCache {
    private static final String VERSION = "3";
    /** Upper bound for any cached price: far above real prices, small enough to multiply by a stack without overflow. */
    static final long MAX_CACHED_CENTS = 1_000_000_000_000L;
    private static final Gson JSON = new GsonBuilder().create();
    private static final java.lang.reflect.Type OVERRIDES =
            new TypeToken<Map<String, PriceCatalog.OverridePrice>>() {}.getType();

    private record RecipeSignature(String result, String hash) {}
    private record Inputs(Map<String, Long> bases, Map<String, Long> minimum, Map<String, RecipeSignature> recipes) {}
    private record Saved(Inputs inputs, Map<String, PriceCatalog.OverridePrice> overrides, PriceCatalog.State state) {}

    private DerivedPriceCache() {}

    static PriceCatalog load(Path path, Map<String, Long> bases, List<PriceCatalog.Recipe> recipes,
                             Map<String, Long> minimum, Map<String, PriceCatalog.OverridePrice> overrides) {
        long started = System.nanoTime();
        if (path == null) return PriceCatalog.fromState(PriceCatalog.calculateState(bases, recipes, minimum, overrides, null, Set.of()));
        Inputs inputs = snapshot(bases, recipes, minimum);
        if (inputs == null) {
            PovertyCraft.LOGGER.warn("Duplicate recipe identifiers; calculating derived prices without cache");
            return PriceCatalog.fromState(PriceCatalog.calculateState(bases, recipes, minimum, overrides, null, Set.of()));
        }
        Saved saved = read(path);
        long loaded = System.nanoTime();
        if (saved != null && saved.inputs().equals(inputs) && saved.overrides().equals(overrides)) {
            PovertyCraft.LOGGER.info("Derived price cache hit ({} ms)", millis(started));
            return PriceCatalog.fromState(saved.state());
        }
        var changed = new HashSet<String>();
        if (saved != null) {
            changed.addAll(saved.overrides().keySet());
            changed.addAll(overrides.keySet());
            changed.removeIf(item -> java.util.Objects.equals(saved.overrides().get(item), overrides.get(item)));
            addChangedKeys(changed, saved.inputs().bases(), inputs.bases());
            addChangedKeys(changed, saved.inputs().minimum(), inputs.minimum());
            var changedRecipes = new HashSet<String>();
            addChangedKeys(changedRecipes, saved.inputs().recipes(), inputs.recipes());
            for (String id : changedRecipes) {
                var old = saved.inputs().recipes().get(id);
                var current = inputs.recipes().get(id);
                if (old != null) changed.add(old.result());
                if (current != null) changed.add(current.result());
            }
        }
        var state = PriceCatalog.calculateState(bases, recipes, minimum, overrides,
                saved == null ? null : saved.state(), changed);
        long calculated = System.nanoTime();
        write(path, inputs, overrides, state);
        PovertyCraft.LOGGER.info("Derived prices {} (inputs/cache {} ms, calculation {} ms, save {} ms)",
                saved == null ? "rebuilt" : "updated by dependency from " + changed.size() + " changed inputs",
                (loaded - started) / 1_000_000, (calculated - loaded) / 1_000_000, millis(calculated));
        return PriceCatalog.fromState(state);
    }

    private static Inputs snapshot(Map<String, Long> bases, List<PriceCatalog.Recipe> recipes, Map<String, Long> minimum) {
        var signatures = new TreeMap<String, RecipeSignature>();
        var reversible = PriceCatalog.reversibleRecipes(recipes);
        for (var recipe : recipes) {
            var digest = digest();
            part(digest, recipe.id());
            part(digest, recipe.result());
            part(digest, Integer.toString(recipe.count()));
            part(digest, Integer.toString(recipe.bonusPercent()));
            part(digest, Boolean.toString(recipe.availableInSurvival()));
            part(digest, Boolean.toString(reversible.contains(recipe.id())));
            part(digest, Integer.toString(recipe.ingredients().size()));
            for (var ingredient : recipe.ingredients()) {
                part(digest, Integer.toString(ingredient.count()));
                part(digest, Integer.toString(ingredient.items().size()));
                ingredient.items().forEach(item -> part(digest, item));
            }
            sortedMap(digest, recipe.fuelUnits());
            sortedMap(digest, recipe.fuelRemainders());
            sortedMap(digest, recipe.byproducts());
            sortedMap(digest, recipe.toolWear());
            var signature = new RecipeSignature(recipe.result(), HexFormat.of().formatHex(digest.digest()));
            if (signatures.putIfAbsent(recipe.id(), signature) != null) return null;
        }
        return new Inputs(new TreeMap<>(bases), new TreeMap<>(minimum), signatures);
    }

    private static <T> void addChangedKeys(Set<String> changed, Map<String, T> old, Map<String, T> current) {
        var keys = new HashSet<>(old.keySet());
        keys.addAll(current.keySet());
        for (String key : keys) if (!java.util.Objects.equals(old.get(key), current.get(key))) changed.add(key);
    }

    private static void sortedMap(MessageDigest digest, Map<String, ?> values) {
        part(digest, Integer.toString(values.size()));
        new TreeMap<>(values).forEach((key, value) -> {
            part(digest, key);
            part(digest, value.toString());
        });
    }

    private static Saved read(Path path) {
        if (!Files.isRegularFile(path)) return null;
        try (var reader = Files.newBufferedReader(path)) {
            var root = JsonParser.parseReader(reader).getAsJsonObject();
            if (!VERSION.equals(root.get("version").getAsString())) return null;
            var payload = root.getAsJsonObject("payload");
            if (!hash(JSON.toJson(payload)).equals(root.get("sha256").getAsString())) {
                throw new IllegalArgumentException("Checksum mismatch");
            }
            // The checksum can be recomputed by anyone; only a signature made with this installation's key is trusted.
            var signature = root.get("signature");
            if (signature == null || !CacheSigner.verify(JSON.toJson(payload), signature.getAsString())) {
                throw new IllegalArgumentException("Signature mismatch");
            }
            Map<String, PriceCatalog.OverridePrice> overrides = JSON.fromJson(payload.get("overrides"), OVERRIDES);
            var inputs = JSON.fromJson(payload.get("inputs"), Inputs.class);
            var state = JSON.fromJson(payload.get("state"), PriceCatalog.State.class);
            if (inputs == null || inputs.bases() == null || inputs.minimum() == null || inputs.recipes() == null
                    || overrides == null || state == null || state.nominal() == null || state.balanced() == null
                    || state.purchases() == null || state.costs() == null
                    || !state.nominal().keySet().equals(state.purchases().keySet())
                    || !state.nominal().keySet().equals(state.costs().keySet())
                    || !state.nominal().keySet().equals(state.balanced().keySet())) {
                throw new IllegalArgumentException("Invalid cached stages");
            }
            validate(state);
            return new Saved(inputs, overrides, state);
        } catch (IOException | RuntimeException exception) {
            PovertyCraft.LOGGER.warn("Ignoring invalid derived price cache {}: {}", path, exception.getMessage());
            return null;
        }
    }

    /**
     * The checksum only detects accidental damage, so a hand-edited or imported file can still carry
     * any value. Reject anything that is not a plausible price before it can reach quotes and wallets.
     */
    private static void validate(PriceCatalog.State state) {
        for (var entry : state.nominal().entrySet()) validateEstimate(entry.getKey(), entry.getValue());
        for (var entry : state.balanced().entrySet()) validateEstimate(entry.getKey(), entry.getValue());
        for (var entry : state.purchases().entrySet()) {
            if (entry.getValue() == null || entry.getValue() < 1 || entry.getValue() > MAX_CACHED_CENTS) {
                throw new IllegalArgumentException("Invalid cached purchase price: " + entry.getKey());
            }
        }
        for (var entry : state.costs().entrySet()) {
            var cost = entry.getValue();
            if (cost == null || cost.signum() < 0 || cost.compareTo(java.math.BigDecimal.valueOf(MAX_CACHED_CENTS)) > 0) {
                throw new IllegalArgumentException("Invalid cached cost: " + entry.getKey());
            }
        }
        for (var item : state.nominal().keySet()) {
            var id = net.minecraft.resources.Identifier.tryParse(item);
            if (id == null) throw new IllegalArgumentException("Invalid cached item: " + item);
        }
        // Building the quotes exercises every remaining conversion, so failures surface here and not at startup.
        var catalog = PriceCatalog.fromState(state);
        for (String item : catalog.items()) {
            var quote = catalog.quote(item);
            if (quote.sell() < 1 || quote.sell() > MAX_CACHED_CENTS || quote.buy() < quote.sell()) {
                throw new IllegalArgumentException("Invalid cached quote: " + item);
            }
        }
    }

    private static void validateEstimate(String item, PriceCatalog.Estimate estimate) {
        if (estimate == null || estimate.cents() == null || estimate.source() == null || estimate.cents().signum() < 0
                || estimate.cents().compareTo(java.math.BigDecimal.valueOf(MAX_CACHED_CENTS)) > 0) {
            throw new IllegalArgumentException("Invalid cached estimate: " + item);
        }
    }

    private static void write(Path path, Inputs inputs, Map<String, PriceCatalog.OverridePrice> overrides, PriceCatalog.State state) {
        Path temporary = null;
        try {
            Files.createDirectories(path.toAbsolutePath().getParent());
            var payload = new JsonObject();
            payload.add("inputs", JSON.toJsonTree(inputs));
            payload.add("overrides", JSON.toJsonTree(new TreeMap<>(overrides), OVERRIDES));
            payload.add("state", JSON.toJsonTree(state));
            String signature = CacheSigner.sign(JSON.toJson(payload));
            if (signature == null) return;
            var root = new JsonObject();
            root.addProperty("version", VERSION);
            root.addProperty("sha256", hash(JSON.toJson(payload)));
            root.addProperty("signature", signature);
            root.add("payload", payload);
            temporary = Files.createTempFile(path.toAbsolutePath().getParent(), "derived-prices-", ".tmp");
            Files.writeString(temporary, JSON.toJson(root));
            try {
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException exception) {
            PovertyCraft.LOGGER.warn("Cannot persist derived price cache {}: {}", path, exception.getMessage());
        } finally {
            try { if (temporary != null) Files.deleteIfExists(temporary); } catch (IOException ignored) {}
        }
    }

    private static long millis(long start) { return (System.nanoTime() - start) / 1_000_000; }
    private static String hash(String value) { return HexFormat.of().formatHex(digest().digest(value.getBytes(StandardCharsets.UTF_8))); }
    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException exception) { throw new IllegalStateException(exception); }
    }
    private static void part(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(4).putInt(bytes.length).array());
        digest.update(bytes);
    }
}
