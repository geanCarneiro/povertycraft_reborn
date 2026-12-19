package povertycraft.economy;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.component.ItemContainerContents;
import povertycraft.PovertyCraft;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/** Checks hardening of cache files, wallets and the sale of stacks that carry items. */
public final class SecurityTest {
    private static final Gson JSON = new Gson();

    private SecurityTest() {}

    public static void verify(MinecraftServer server, Path world) {
        Path directory = null;
        try {
            directory = Files.createTempDirectory(world, "povertycraft-security-test-");
            verifyDerivedCache(directory.resolve("derived_prices.json"));
            verifyRawCache(server, directory.resolve("raw_prices.json"));
            verifyWallets();
            verifyContainers(server);
        } catch (IOException exception) {
            throw new AssertionError(exception);
        } finally {
            if (directory != null) {
                try (var paths = Files.walk(directory)) {
                    for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
                } catch (IOException exception) {
                    throw new AssertionError(exception);
                }
            }
        }
    }

    private static void verifyDerivedCache(Path file) throws IOException {
        var bases = Map.of("test:ore", 1000L);
        var recipes = List.of(new PriceCatalog.Recipe("test:smelting", "test:ingot", 1,
                List.of(new PriceCatalog.Ingredient(List.of("test:ore"), 2)), 5, true));
        var expected = DerivedPriceCache.load(file, bases, recipes, Map.of(), Map.of());

        // Control: an untouched file is a normal cache hit, so the cases below are not rejected by accident.
        var sentinel = FileTime.fromMillis(1_000_000);
        Files.setLastModifiedTime(file, sentinel);
        assertSame(expected, DerivedPriceCache.load(file, bases, recipes, Map.of(), Map.of()));
        if (!Files.getLastModifiedTime(file).equals(sentinel)) {
            throw new AssertionError("A valid signed derived cache was not reused");
        }

        // Plausible values with a recomputed checksum but without this installation's key: only the signature can reject this.
        verifyRejected(file, bases, recipes, expected, "a forged signature", false,
                payload -> {
                    var entry = firstEntry(payload, "purchases");
                    entry.setValue(new JsonPrimitive(entry.getValue().getAsLong() + 1));
                });
        // Signed with the real key (as if the key leaked): the value checks must still reject implausible prices.
        verifyRejected(file, bases, recipes, expected, "absurd purchase price", true,
                payload -> firstEntry(payload, "purchases").setValue(new JsonPrimitive(Long.MAX_VALUE)));
        verifyRejected(file, bases, recipes, expected, "negative estimate", true,
                payload -> firstEntry(payload, "nominal").getValue().getAsJsonObject().addProperty("cents", -5));
        verifyRejected(file, bases, recipes, expected, "negative cost", true,
                payload -> firstEntry(payload, "costs").setValue(new JsonPrimitive(new BigDecimal(-1))));
        verifyRejected(file, bases, recipes, expected, "zero purchase price", true,
                payload -> firstEntry(payload, "purchases").setValue(new JsonPrimitive(0)));
    }

    private static void verifyRawCache(MinecraftServer server, Path file) throws IOException {
        var results = new java.util.LinkedHashSet<>(List.of("minecraft:oak_planks", "minecraft:stick"));
        var expected = RawPriceCache.load(server.getResourceManager(), file, results);
        var root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        var prices = root.getAsJsonObject("prices");
        var first = prices.entrySet().iterator().next();
        long price = first.getValue().getAsLong();
        first.setValue(new JsonPrimitive(price > 1 ? price - 1 : price + 1));
        var parsedPrices = new java.util.TreeMap<String, Long>();
        prices.entrySet().forEach(entry -> parsedPrices.put(entry.getKey(), entry.getValue().getAsLong()));
        var origins = new java.util.TreeMap<String, String>();
        root.getAsJsonObject("origins").entrySet().forEach(entry -> origins.put(entry.getKey(), entry.getValue().getAsString()));
        // A plausible price with a checksum recomputed by the attacker, but without the installation's key.
        root.addProperty("prices_sha256", RawPriceCache.priceHash(parsedPrices, origins));
        Files.writeString(file, JSON.toJson(root));
        String tampered = Files.readString(file);
        if (!expected.equals(RawPriceCache.load(server.getResourceManager(), file, results))) {
            throw new AssertionError("A raw price cache with a forged signature was trusted");
        }
        if (tampered.equals(Files.readString(file))) {
            throw new AssertionError("A raw price cache with a forged signature was kept instead of rebuilt");
        }
    }

    private static void verifyRejected(Path file, Map<String, Long> bases, List<PriceCatalog.Recipe> recipes,
                                       PriceCatalog expected, String description, boolean sign,
                                       Consumer<JsonObject> tamper) throws IOException {
        resign(file, tamper, sign);
        String tampered = Files.readString(file);
        assertSame(expected, DerivedPriceCache.load(file, bases, recipes, Map.of(), Map.of()));
        if (tampered.equals(Files.readString(file))) {
            throw new AssertionError("A derived cache with " + description + " was kept instead of rebuilt");
        }
    }

    /** Applies a change to the cached payload and writes a matching checksum, as an attacker could; the signature is kept stale unless asked. */
    private static void resign(Path file, Consumer<JsonObject> change, boolean sign) throws IOException {
        var root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        var payload = root.getAsJsonObject("payload");
        change.accept(payload);
        root.addProperty("sha256", sha256(JSON.toJson(payload)));
        if (sign) root.addProperty("signature", CacheSigner.sign(JSON.toJson(payload)));
        Files.writeString(file, JSON.toJson(root));
    }

    private static Map.Entry<String, com.google.gson.JsonElement> firstEntry(JsonObject payload, String stage) {
        var entries = payload.getAsJsonObject("state").getAsJsonObject(stage).entrySet();
        return entries.iterator().next();
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static void assertSame(PriceCatalog expected, PriceCatalog actual) {
        if (!expected.items().equals(actual.items())) throw new AssertionError("Catalog item sets differ");
        for (String item : expected.items()) {
            if (!expected.quote(item).equals(actual.quote(item))) {
                throw new AssertionError("Different quotes for " + item + ": " + expected.quote(item) + " / " + actual.quote(item));
            }
        }
    }

    private static void verifyWallets() {
        var damaged = UUID.randomUUID();
        var healthy = UUID.randomUUID();
        var wallets = Wallets.fromData(Map.of(damaged.toString(), -5L, healthy.toString(), 7L));
        if (wallets.balance(damaged) != 0 || wallets.balance(healthy) != 7) {
            throw new AssertionError("A negative stored balance was not reset to zero, or a valid one was changed");
        }
    }

    private static void verifyContainers(MinecraftServer server) {
        var owner = UUID.randomUUID();
        var wallets = Wallets.get(server);

        var shulker = new ItemStack(Items.SHULKER_BOX);
        var bundle = new ItemStack(Items.BUNDLE);
        var crossbow = new ItemStack(Items.CROSSBOW);
        if (PovertyCraft.salePrice(shulker) <= 0 || PovertyCraft.salePrice(bundle) <= 0
                || PovertyCraft.salePrice(crossbow) <= 0) {
            throw new AssertionError("Empty containers and an unloaded crossbow must remain sellable");
        }

        var filledShulker = shulker.copy();
        filledShulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIAMOND, 3))));
        var filledBundle = bundle.copy();
        filledBundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStackTemplate(Items.DIAMOND, 3))));
        var loadedCrossbow = crossbow.copy();
        loadedCrossbow.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(new ItemStackTemplate(Items.ARROW)));

        for (var stack : List.of(filledShulker, filledBundle, loadedCrossbow)) {
            if (!PovertyCraft.hasContents(stack) || PovertyCraft.salePrice(stack) != 0) {
                throw new AssertionError(stack.getItem() + " with contents must not be sellable");
            }
            var container = new SimpleContainer(1);
            container.setItem(0, stack.copy());
            PovertyCraft.sellOne(server, container, owner);
            if (!ItemStack.isSameItemSameComponents(container.getItem(0), stack) || container.getItem(0).getCount() != 1
                    || wallets.balance(owner) != 0) {
                throw new AssertionError("The automatic sale destroyed or paid for " + stack.getItem() + " with contents");
            }
        }

        for (var stack : List.of(shulker, bundle, crossbow)) {
            long before = wallets.balance(owner);
            var container = new SimpleContainer(1);
            container.setItem(0, stack.copy());
            PovertyCraft.sellOne(server, container, owner);
            if (!container.getItem(0).isEmpty() || wallets.balance(owner) != before + PovertyCraft.salePrice(stack)) {
                throw new AssertionError("An empty " + stack.getItem() + " was not sold at its price");
            }
        }
    }
}
