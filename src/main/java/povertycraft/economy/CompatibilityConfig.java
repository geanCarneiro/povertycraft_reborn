package povertycraft.economy;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import povertycraft.PovertyCraft;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Optional server-side files, discovered under compatibility/<pack>/. */
record CompatibilityConfig(Map<String, PriceCatalog.OverridePrice> prices, List<Transformation> transformations) {
    record Amount(String item, int count) {}
    record Tool(String item, int damage) {}
    record Transformation(String id, Amount input, Amount output, Tool tool, List<Amount> byproducts,
                          String lootTable, String lootTool) {}

    static CompatibilityConfig load(Path directory) {
        var prices = new TreeMap<String, PriceCatalog.OverridePrice>();
        var transformations = new TreeMap<String, Transformation>();
        var duplicatePrices = new HashSet<String>();
        var duplicateTransformations = new HashSet<String>();
        if (directory == null || !Files.isDirectory(directory)) return new CompatibilityConfig(Map.of(), List.of());
        try (var paths = Files.list(directory)) {
            for (Path pack : paths.filter(Files::isDirectory).sorted().toList()) {
                readFile(pack.resolve("catalog.json"), "items", (id, value) -> {
                    String item = registeredItem(id);
                    var object = value.getAsJsonObject();
                    long sell = money(object.get("sell"));
                    Long buy = object.has("buy") ? money(object.get("buy")) : null;
                    var price = new PriceCatalog.OverridePrice(sell, buy);
                    if (prices.putIfAbsent(item, price) != null) {
                        duplicatePrices.add(item);
                        throw new IllegalArgumentException("Duplicate price");
                    }
                });
                readFile(pack.resolve("transformations.json"), "transformations", (id, value) -> {
                    String key = identifier(id);
                    var object = value.getAsJsonObject();
                    var input = amount(object.getAsJsonObject("input"));
                    var output = amount(object.getAsJsonObject("output"));
                    if (input.item().equals(output.item())) throw new IllegalArgumentException("Input equals output");
                    Tool tool = null;
                    if (object.has("tool")) {
                        var t = object.getAsJsonObject("tool");
                        tool = new Tool(registeredItem(t.get("item").getAsString()), positiveInt(t.get("damage")));
                    }
                    var byproducts = new ArrayList<Amount>();
                    if (object.has("byproducts")) for (var entry : object.getAsJsonArray("byproducts")) {
                        byproducts.add(amount(entry.getAsJsonObject()));
                    }
                    String loot = object.has("loot_table") ? identifier(object.get("loot_table").getAsString()) : null;
                    String lootTool = object.has("loot_tool") ? object.get("loot_tool").getAsString() : "NORMAL";
                    LootYield.Tool.valueOf(lootTool);
                    if (loot != null && !byproducts.isEmpty()) throw new IllegalArgumentException("Use loot_table or byproducts");
                    var transformation = new Transformation(key, input, output, tool, List.copyOf(byproducts), loot, lootTool);
                    if (transformations.putIfAbsent(key, transformation) != null) {
                        duplicateTransformations.add(key);
                        throw new IllegalArgumentException("Duplicate transformation");
                    }
                });
            }
        } catch (IOException exception) {
            PovertyCraft.LOGGER.warn("Cannot list compatibility directory {}", directory, exception);
        }
        duplicatePrices.forEach(prices::remove);
        duplicateTransformations.forEach(transformations::remove);
        return new CompatibilityConfig(Map.copyOf(prices), withoutCycles(transformations));
    }

    private static List<Transformation> withoutCycles(Map<String, Transformation> transformations) {
        var dependencies = new HashMap<String, HashSet<String>>();
        transformations.values().forEach(t -> {
            var inputs = dependencies.computeIfAbsent(t.output().item(), unused -> new HashSet<>());
            inputs.add(t.input().item());
            if (t.tool() != null) inputs.add(t.tool().item());
            t.byproducts().forEach(item -> inputs.add(item.item()));
        });
        var results = dependencies.keySet();
        var consumers = new HashMap<String, List<String>>();
        var remaining = new HashMap<String, Integer>();
        dependencies.forEach((output, inputs) -> {
            inputs.retainAll(results);
            remaining.put(output, inputs.size());
            inputs.forEach(input -> consumers.computeIfAbsent(input, unused -> new ArrayList<>()).add(output));
        });
        var ready = new ArrayDeque<String>();
        remaining.forEach((item, count) -> { if (count == 0) ready.add(item); });
        while (!ready.isEmpty()) {
            String item = ready.removeFirst();
            remaining.remove(item);
            for (String consumer : consumers.getOrDefault(item, List.of())) {
                int count = remaining.computeIfPresent(consumer, (key, old) -> old - 1);
                if (count == 0) ready.addLast(consumer);
            }
        }
        if (!remaining.isEmpty()) {
            PovertyCraft.LOGGER.warn("Ignoring cyclic compatibility transformations and their dependents: {}", remaining.keySet());
        }
        return transformations.values().stream().filter(t -> !remaining.containsKey(t.output().item())).toList();
    }

    Map<String, PriceCatalog.OverridePrice> normalizedPrices(ItemFamilies families) {
        var result = new TreeMap<String, PriceCatalog.OverridePrice>();
        var conflicts = new HashSet<String>();
        prices.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            String key = families.priceKey(entry.getKey());
            var previous = result.putIfAbsent(key, entry.getValue());
            if (previous != null && !previous.equals(entry.getValue())) conflicts.add(key);
        });
        conflicts.forEach(key -> {
            result.remove(key);
            PovertyCraft.LOGGER.warn("Conflicting compatibility prices in item family {}; ignoring them", key);
        });
        return result;
    }

    private interface EntryReader { void read(String id, JsonElement value); }

    private static void readFile(Path path, String section, EntryReader reader) {
        if (!Files.isRegularFile(path)) return;
        try (var input = Files.newBufferedReader(path)) {
            var root = JsonParser.parseReader(input).getAsJsonObject();
            if (!root.has("version") || root.get("version").getAsInt() != 1) {
                throw new IllegalArgumentException("Unsupported version");
            }
            var entries = root.getAsJsonObject(section);
            for (var entry : entries.entrySet()) {
                try {
                    reader.read(entry.getKey(), entry.getValue());
                } catch (RuntimeException exception) {
                    PovertyCraft.LOGGER.warn("Ignoring {} in {}: {}", entry.getKey(), path, exception.getMessage());
                }
            }
        } catch (IOException | RuntimeException exception) {
            PovertyCraft.LOGGER.warn("Cannot read compatibility file {}: {}", path, exception.getMessage());
        }
    }

    private static String identifier(String value) {
        if (value == null || !value.contains(":")) throw new IllegalArgumentException("Expected namespace:path");
        var id = Identifier.parse(value);
        if (!id.toString().equals(value)) throw new IllegalArgumentException("Invalid identifier: " + value);
        return value;
    }

    private static String registeredItem(String value) {
        String id = identifier(value);
        if (!BuiltInRegistries.ITEM.containsKey(Identifier.parse(id))) {
            throw new IllegalArgumentException("Item is not registered: " + id);
        }
        return id;
    }

    private static Amount amount(JsonObject object) {
        return new Amount(registeredItem(object.get("item").getAsString()),
                object.has("count") ? positiveInt(object.get("count")) : 1);
    }

    private static int positiveInt(JsonElement value) {
        int result = value.getAsBigDecimal().intValueExact();
        if (result < 1) throw new IllegalArgumentException("Expected a positive integer");
        return result;
    }

    private static long money(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("Expected a monetary number");
        }
        long cents = value.getAsBigDecimal().setScale(2, RoundingMode.UNNECESSARY).movePointRight(2).longValueExact();
        if (cents < 1 || cents > 100_000_000_000L) throw new IllegalArgumentException("Price out of range");
        return cents;
    }
}
