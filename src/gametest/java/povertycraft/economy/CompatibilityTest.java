package povertycraft.economy;

import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public final class CompatibilityTest {
    private CompatibilityTest() {}

    public static void verify(ResourceManager resources, Path world) {
        Path directory = null;
        try {
            directory = Files.createTempDirectory(world, "povertycraft-compat-test-");
            verifyCalculation(directory);
            verifyDependencyUpdates();
            verifyFiles(resources, directory);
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

    private static void verifyCalculation(Path directory) throws IOException {
        var bases = Map.of("test:ore", 1000L, "test:hammer", 2000L, "test:scrap", 100L,
                "test:plate", 50L, "test:spare", 800L);
        var recipes = List.of(
                new PriceCatalog.Recipe("test:smelting", "test:ingot", 1,
                        List.of(new PriceCatalog.Ingredient(List.of("test:ore"), 2)), 5, true),
                new PriceCatalog.Recipe("povertycraft:compat/test/hammering", "test:plate", 1,
                        List.of(new PriceCatalog.Ingredient(List.of("test:ingot"), 1)), 5, true,
                        Map.of(), Map.of(), Map.of("test:scrap", BigDecimal.valueOf(2)),
                        Map.of("test:hammer", new BigDecimal("0.01"))),
                new PriceCatalog.Recipe("test:assembly", "test:machine", 1,
                        List.of(new PriceCatalog.Ingredient(List.of("test:plate"), 1),
                                new PriceCatalog.Ingredient(List.of("test:spare"), 1)), 5, true));
        var first = Map.of("test:ore", new PriceCatalog.OverridePrice(1200, 1500L),
                "test:hammer", new PriceCatalog.OverridePrice(2000, 3000L));
        var second = Map.of("test:ore", new PriceCatalog.OverridePrice(2000, 2500L),
                "test:hammer", new PriceCatalog.OverridePrice(2000, 4000L));
        var file = directory.resolve("derived_prices.json");
        var initial = DerivedPriceCache.load(file, bases, recipes, Map.of(), first);
        if (initial.quote("test:ingot").sell() != 2520 || initial.quote("test:plate").sell() != 2467
                || initial.quote("test:spare").sell() != 800) {
            throw new AssertionError("Configured prices did not propagate through ingredients, tools and byproducts");
        }
        var sentinel = FileTime.fromMillis(1_000_000);
        Files.setLastModifiedTime(file, sentinel);
        assertSame(initial, DerivedPriceCache.load(file, bases, recipes, Map.of(), first));
        if (!Files.getLastModifiedTime(file).equals(sentinel)) throw new AssertionError("Derived cache was not reused");
        var updated = DerivedPriceCache.load(file, bases, recipes, Map.of(), second);
        var fresh = PriceCatalog.fromState(PriceCatalog.calculateState(bases, recipes, Map.of(), second, null, java.util.Set.of()));
        assertSame(fresh, updated);
        var removed = DerivedPriceCache.load(file, bases, recipes, Map.of(), Map.of());
        assertSame(PriceCatalog.fromState(PriceCatalog.calculateState(bases, recipes, Map.of(), Map.of(), null, java.util.Set.of())), removed);
        var changedRecipes = new java.util.ArrayList<>(recipes);
        changedRecipes.set(1, new PriceCatalog.Recipe("povertycraft:compat/test/hammering", "test:plate", 1,
                List.of(new PriceCatalog.Ingredient(List.of("test:ingot"), 2)), 5, true));
        var changedBases = new java.util.HashMap<>(bases);
        changedBases.put("test:spare", 1600L);
        var changed = DerivedPriceCache.load(file, changedBases, changedRecipes, Map.of(), first);
        assertSame(PriceCatalog.fromState(PriceCatalog.calculateState(changedBases, changedRecipes, Map.of(), first,
                null, java.util.Set.of())), changed);
        Files.writeString(file, "{broken");
        assertSame(changed, DerivedPriceCache.load(file, changedBases, changedRecipes, Map.of(), first));
    }

    private static void assertSame(PriceCatalog expected, PriceCatalog actual) {
        if (!expected.items().equals(actual.items())) throw new AssertionError("Catalog item sets differ");
        for (String item : expected.items()) {
            if (!expected.quote(item).equals(actual.quote(item))) {
                throw new AssertionError("Different quotes for " + item + ": " + expected.quote(item) + " / " + actual.quote(item));
            }
        }
    }

    private static void verifyDependencyUpdates() {
        var random = new java.util.Random(7419);
        for (int trial = 0; trial < 40; trial++) {
            var bases = new java.util.TreeMap<String, Long>();
            var recipes = new java.util.ArrayList<PriceCatalog.Recipe>();
            for (int i = 0; i < 12; i++) {
                String item = "test:item_" + i;
                bases.put(item, 100L + random.nextInt(2000));
                if (i < 2) continue;
                for (int route = 0; route < 2; route++) {
                    String input = "test:item_" + random.nextInt(i);
                    String alternative = "test:item_" + random.nextInt(i);
                    recipes.add(new PriceCatalog.Recipe("test:route_" + i + "_" + route, item, 1 + random.nextInt(3),
                            List.of(new PriceCatalog.Ingredient(List.of(input, alternative), 1 + random.nextInt(3))),
                            5, true));
                }
            }
            var old = Map.of("test:item_0", new PriceCatalog.OverridePrice(400, 500L));
            var current = Map.of("test:item_0", new PriceCatalog.OverridePrice(1000, 1300L),
                    "test:item_1", new PriceCatalog.OverridePrice(200, null));
            var initial = PriceCatalog.calculateState(bases, recipes, Map.of(), old, null, java.util.Set.of());
            var incremental = PriceCatalog.calculateState(bases, recipes, Map.of(), current, initial,
                    java.util.Set.of("test:item_0", "test:item_1"));
            var full = PriceCatalog.calculateState(bases, recipes, Map.of(), current, null, java.util.Set.of());
            assertSame(PriceCatalog.fromState(full), PriceCatalog.fromState(incremental));
        }
    }

    private static void verifyFiles(ResourceManager resources, Path directory) throws IOException {
        Path packs = directory.resolve("compatibility");
        Path pack = Files.createDirectories(packs.resolve("example"));
        Files.writeString(pack.resolve("catalog.json"), """
                {"version":1,"items":{"minecraft:apple":{"sell":1.00,"buy":1.25},"minecraft:coal":{"sell":1.00},
                "missingmod:ore":{"sell":2.00},"minecraft:stick":{"sell":2.00,"buy":1.00}}}
                """);
        Files.writeString(pack.resolve("transformations.json"), """
                {"version":1,"transformations":{"example:carving":{
                "input":{"item":"minecraft:apple"},"output":{"item":"minecraft:carved_pumpkin"}}}}
                """);
        var config = CompatibilityConfig.load(packs);
        if (config.prices().size() != 2 || config.transformations().size() != 1) {
            throw new AssertionError("Compatibility files were not validated");
        }
        var catalog = VanillaCatalog.load(resources, directory.resolve("raw_prices.json"), packs);
        var apple = catalog.quote("minecraft:apple");
        var carved = catalog.quote("minecraft:carved_pumpkin");
        // The pickaxe target follows the configured coal price (coal 100 and cobblestone 31: 59 uses x 44,8 / 1,10).
        if (apple.sell() != 100 || apple.buy() != 125 || !carved.source().contains("compat/")
                || carved.sell() != 105 || catalog.quote("minecraft:wooden_pickaxe").buy() < 2300) {
            throw new AssertionError("Compatibility files did not affect the live catalog: " + apple + " / " + carved);
        }
        Path raw = directory.resolve("raw_prices.json");
        Path derived = directory.resolve("derived_prices.json");
        var sentinel = FileTime.fromMillis(1_000_000);
        Files.setLastModifiedTime(raw, sentinel);
        Files.setLastModifiedTime(derived, sentinel);
        var cached = VanillaCatalog.load(resources, raw, packs);
        if (!cached.quote("minecraft:carved_pumpkin").equals(carved) || !Files.getLastModifiedTime(derived).equals(sentinel)) {
            throw new AssertionError("A complete catalog did not reuse the derived cache");
        }
        Files.writeString(pack.resolve("catalog.json"), """
                {"version":1,"items":{"minecraft:apple":{"sell":2.00,"buy":2.50},"minecraft:coal":{"sell":1.00}}}
                """);
        var updated = VanillaCatalog.load(resources, raw, packs);
        if (updated.quote("minecraft:carved_pumpkin").sell() != 210 || !Files.getLastModifiedTime(raw).equals(sentinel)) {
            throw new AssertionError("A configured price failed to propagate or invalidated raw prices");
        }
        Files.writeString(pack.resolve("transformations.json"), """
                {"version":1,"transformations":{
                "example:a":{"input":{"item":"minecraft:apple"},"output":{"item":"minecraft:stick"}},
                "example:b":{"input":{"item":"minecraft:stick"},"output":{"item":"minecraft:apple"}}}}
                """);
        if (!CompatibilityConfig.load(packs).transformations().isEmpty()) throw new AssertionError("Cycle was accepted");
    }
}
