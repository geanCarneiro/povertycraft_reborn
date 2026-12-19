package povertycraft.economy;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.Items;
import povertycraft.PovertyCraft;

import java.io.IOException;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Estimates natural supply from loaded data, using a fixed reference world and tools. */
final class VanillaYield {
    private static final double COAL_CENTS = 62, DIAMOND_CENTS = 20_000, CEILING_CENTS = 500_000;
    private static final double INITIAL_SLOPE = 0.5;
    private final Map<Identifier, JsonObject> features, placed, tables, providers;
    private final Map<Identifier, Map<String, Double>> featureCache = new java.util.HashMap<>();
    private final Map<State, Map<String, Double>> dropCache = new java.util.HashMap<>();
    private final LootYield loot;
    private final double foliagePerTree, groundChance, trunkFactor, mobOpportunities, mobEffort;
    private final double cropOpportunities, geodeBlocks, geodeClusters, chestEffort, fishingOpportunities, instantBreakOpportunities;
    private final double foliageHarvests, geodeRegrowth, mobDropExponent;
    private final double archaeologyOpportunities, unlistedMobOpportunities, fungusStem, fungusHat;
    private final double mobReferenceHealth, mobReferenceDamage, mobDifficultyMin, mobDifficultyMax, productDays;
    /** Best supply estimate of each mob, used to value what it produces while alive. */
    private final Map<String, Double> mobSupply = new java.util.HashMap<>();

    record Estimates(Map<String, Long> prices, Map<String, String> origins) {}

    private VanillaYield(ResourceManager resources, JsonObject rules) {
        features = documents(resources, "worldgen/feature");
        placed = documents(resources, "worldgen/placed_feature");
        providers = documents(resources, "worldgen/block_state_provider");
        tables = documents(resources, "loot_table");
        loot = new LootYield(tables);
        foliagePerTree = LootYield.number(rules.get("foliage_per_tree"), 32);
        groundChance = LootYield.number(rules.get("ground_placement_chance"), 0.1);
        trunkFactor = LootYield.number(rules.get("tree_trunk_factor"), 5);
        mobOpportunities = LootYield.number(rules.get("mob_opportunities_per_chunk"), 512);
        mobEffort = LootYield.number(rules.get("mob_effort"), 0.25);
        cropOpportunities = LootYield.number(rules.get("crop_harvests"), 512);
        geodeBlocks = LootYield.number(rules.get("geode_layer_blocks"), 100);
        geodeClusters = LootYield.number(rules.get("geode_clusters"), 8);
        chestEffort = LootYield.number(rules.get("chest_effort"), 16);
        fishingOpportunities = LootYield.number(rules.get("fishing_opportunities"), 128);
        instantBreakOpportunities = LootYield.number(rules.get("instant_break_opportunities"), 256);
        foliageHarvests = LootYield.number(rules.get("foliage_harvests"), 512);
        geodeRegrowth = LootYield.number(rules.get("geode_regrowth"), 512);
        mobDropExponent = Math.clamp(LootYield.number(rules.get("mob_drop_exponent"), 0.3), 0.01, 1);
        archaeologyOpportunities = LootYield.number(rules.get("archaeology_opportunities"), 256);
        unlistedMobOpportunities = LootYield.number(rules.get("unlisted_mob_opportunities"), 64);
        fungusStem = LootYield.number(rules.get("fungus_stem_blocks"), 8);
        fungusHat = LootYield.number(rules.get("fungus_hat_blocks"), 32);
        mobReferenceHealth = Math.max(1, LootYield.number(rules.get("mob_reference_health"), 20));
        mobReferenceDamage = Math.max(0, LootYield.number(rules.get("mob_reference_damage"), 3));
        mobDifficultyMin = Math.max(0.01, LootYield.number(rules.get("mob_difficulty_min"), 0.5));
        mobDifficultyMax = Math.max(mobDifficultyMin, LootYield.number(rules.get("mob_difficulty_max"), 100));
        productDays = Math.max(0.01, LootYield.number(rules.get("mob_product_days"), 8));
    }

    static Estimates estimatePrices(ResourceManager resources, Set<String> recipeResults) {
        JsonObject rules = readRules(resources);
        var estimator = new VanillaYield(resources, rules);
        var scores = new TreeMap<String, Double>();
        var origins = new TreeMap<String, String>();
        var biomes = documents(resources, "worldgen/biome");
        for (var biomeEntry : biomes.entrySet()) {
            var biome = biomeEntry.getValue();
            var local = new TreeMap<String, Double>();
            if (biome.has("features")) for (var step : biome.getAsJsonArray("features")) {
                if (step.isJsonArray()) for (var feature : step.getAsJsonArray()) {
                    try {
                        LootYield.add(local, estimator.feature(feature, new HashSet<>()), 1);
                    } catch (RuntimeException exception) {
                        PovertyCraft.LOGGER.warn("Cannot estimate feature {}: {}", feature, exception.getMessage());
                    }
                }
            }
            // A source in several biomes must not become more common merely by duplication.
            mergeScores(scores, origins, local, "worldgen:" + biomeEntry.getKey());
            var mobs = new TreeMap<String, Double>();
            estimator.mobScores(biome, mobs);
            mergeScores(scores, origins, mobs, "biome_mobs:" + biomeEntry.getKey());
        }
        for (var structureEntry : documents(resources, "worldgen/structure").entrySet()) {
            var structure = structureEntry.getValue();
            if (structure.has("spawn_overrides")) {
                var categories = new JsonObject();
                for (var entry : structure.getAsJsonObject("spawn_overrides").entrySet()) {
                    var override = entry.getValue().getAsJsonObject();
                    if (override.has("spawns")) categories.add(entry.getKey(), override.get("spawns"));
                }
                var mobs = new TreeMap<String, Double>();
                estimator.spawnScores(categories, mobs);
                mergeScores(scores, origins, mobs, "structure_mobs:" + structureEntry.getKey());
            }
        }
        var crops = new TreeMap<String, Double>();
        estimator.cropScores(crops, rules);
        estimator.renewableScores(crops, rules);
        mergeScores(scores, origins, crops, "crop");
        // Some entities spawn in structures or by code without a biome spawn list.
        var knownSources = Set.copyOf(scores.keySet());
        var entities = java.util.stream.StreamSupport.stream(BuiltInRegistries.ENTITY_TYPE.spliterator(), false)
                .sorted(java.util.Comparator.comparing(entity -> BuiltInRegistries.ENTITY_TYPE.getKey(entity).toString())).toList();
        for (var entity : entities) {
            var table = entity.getDefaultLootTable();
            if (table.isEmpty()) continue;
            var drops = estimator.loot.drops(table.get().identifier(), LootYield.Tool.NORMAL, null);
            var unlisted = new TreeMap<String, Double>();
            drops.forEach((item, count) -> {
                if (!knownSources.contains(item)) unlisted.put(item,
                        (count < 1 ? StrictMath.pow(count, estimator.mobDropExponent) : count) * estimator.unlistedMobOpportunities
                                / estimator.difficulty(entity));
            });
            mergeScores(scores, origins, unlisted, "unlisted_mob:" + BuiltInRegistries.ENTITY_TYPE.getKey(entity));
        }
        var surface = new TreeMap<String, Double>();
        estimator.surfaceScores(resources, surface);
        double coalSupply = scores.getOrDefault("minecraft:coal", 510.0);
        surface.replaceAll((item, count) -> count * commonScore(coalSupply));
        mergeScores(scores, origins, surface, "terrain");
        PovertyCraft.LOGGER.info("Raw sources: {} biomes, {} features, {} placements, {} loot tables, {} scored items; coal={}, diamond={}, log={}, litter={}, cobble={}",
                biomes.size(), estimator.features.size(), estimator.placed.size(), estimator.tables.size(), scores.size(),
                scores.get("minecraft:coal"), scores.get("minecraft:diamond"), scores.get("minecraft:oak_log"),
                scores.get("minecraft:leaf_litter"), scores.get("minecraft:cobblestone"));

        // Chest contents are used only for items without a processing recipe or another source.
        var chestScores = new TreeMap<String, Double>();
        for (var table : estimator.tables.keySet()) {
            if (!table.getPath().startsWith("chests/")) continue;
            estimator.loot.drops(table, LootYield.Tool.NORMAL, null).forEach((item, count) -> {
                if (!recipeResults.contains(item) && !scores.containsKey(item)) {
                    double score = count / Math.max(1, estimator.chestEffort);
                    if (score > chestScores.getOrDefault(item, 0.0)) {
                        chestScores.put(item, score);
                        origins.put(item, "chest:" + table);
                    }
                }
            });
        }
        scores.putAll(chestScores);
        for (var table : estimator.tables.keySet()) {
            if (!table.getPath().startsWith("archaeology/")) continue;
            var archaeology = new TreeMap<String, Double>();
            estimator.loot.drops(table, LootYield.Tool.NORMAL, null).forEach((item, count) -> {
                if (!recipeResults.contains(item)) archaeology.put(item, count * estimator.archaeologyOpportunities);
            });
            mergeScores(scores, origins, archaeology, "archaeology:" + table);
        }
        var fishing = Identifier.withDefaultNamespace("gameplay/fishing");
        estimator.loot.drops(fishing, LootYield.Tool.NORMAL, null).forEach((item, count) -> {
            if (!recipeResults.contains(item)) mergeScores(scores, origins, Map.of(item, count * estimator.fishingOpportunities), "fishing");
        });
        // Products a mob generates while alive (eggs, scutes, sniffer digs) from declared tables.
        for (var productEntry : documents(resources, "mob_products").entrySet()) {
            var product = productEntry.getValue();
            try {
                var entityId = Identifier.parse(LootYield.string(product.get("entity")));
                var table = Identifier.parse(LootYield.string(product.get("table")));
                double perDay = LootYield.number(product.get("per_day"), 0);
                if (!BuiltInRegistries.ENTITY_TYPE.containsKey(entityId) || perDay <= 0 || !Double.isFinite(perDay)) continue;
                // A mob without natural spawn is limited by the item that brings it into the world.
                double population = product.has("supply") ? LootYield.number(product.get("supply"), 0)
                        : product.has("access_item") ? scores.getOrDefault(LootYield.string(product.get("access_item")), 0.0)
                        : estimator.mobSupply.getOrDefault(entityId.toString(), 0.0);
                if (population <= 0) continue;
                double scale = population * perDay * estimator.productDays
                        / estimator.difficulty(BuiltInRegistries.ENTITY_TYPE.getValue(entityId));
                var yields = new TreeMap<String, Double>();
                estimator.loot.drops(table, LootYield.Tool.NORMAL, null).forEach((item, count) -> yields.put(item, count * scale));
                mergeScores(scores, origins, yields, "mob_product:" + productEntry.getKey());
            } catch (RuntimeException exception) {
                PovertyCraft.LOGGER.warn("Cannot read mob product {}: {}", productEntry.getKey(), exception.getMessage());
            }
        }
        // Apply declared sources last so replacements take precedence.
        for (var sourceEntry : documents(resources, "raw_resource_sources").entrySet()) {
            var source = sourceEntry.getValue();
            String item = LootYield.string(source.get("item"));
            double score = LootYield.number(source.get("score"), 0);
            if (!item.isEmpty() && score > 0 && Double.isFinite(score)) {
                if (source.has("replace") && source.get("replace").getAsBoolean()) {
                    scores.put(item, score);
                    origins.put(item, "declared:" + sourceEntry.getKey());
                } else mergeScores(scores, origins, Map.of(item, score), "declared:" + sourceEntry.getKey());
            }
        }

        // Equivalent variants share the best observed source before applying the price curve.
        var families = ItemFamilies.load(resources);
        families.shareScores(scores, origins);
        // A plant is valued by its fruit or stem. Its seed takes the product's value instead of an own supply.
        if (rules.has("seed_products")) rules.getAsJsonObject("seed_products").entrySet().forEach(entry -> {
            // A seed that only a mob can supply still limits the plant: the best accessible supply counts.
            String seedOrigin = origins.getOrDefault(entry.getKey(), "");
            Double seedScore = scores.get(entry.getKey());
            if (seedOrigin.startsWith("mob_product:") && seedScore != null) scores.merge(entry.getValue().getAsString(), seedScore, Math::max);
            Double product = scores.get(entry.getValue().getAsString());
            if (product != null) {
                scores.put(entry.getKey(), product);
                origins.put(entry.getKey(), "seed_of:" + entry.getValue().getAsString());
            }
        });
        var familyRecipeResults = recipeResults.stream().map(families::priceKey)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());

        double coal = scores.getOrDefault("minecraft:coal", 510.0);
        double diamond = scores.getOrDefault("minecraft:diamond", 32.0);
        if (!(diamond > 0 && coal > diamond)) { coal = 510; diamond = 32; }
        double common = commonScore(coal);
        var excluded = new HashSet<String>();
        if (rules.has("excluded_items")) rules.getAsJsonArray("excluded_items").forEach(e -> excluded.add(e.getAsString()));
        var prices = new TreeMap<String, Long>();
        for (var item : BuiltInRegistries.ITEM) {
            String id = BuiltInRegistries.ITEM.getKey(item).toString();
            if (item == Items.AIR || item instanceof net.minecraft.world.item.SpawnEggItem
                    || excluded.contains(id) || item == Items.POTION || item == Items.SPLASH_POTION
                    || item == Items.LINGERING_POTION || item == Items.ENCHANTED_BOOK
                    || VanillaCatalog.isFilledBucket(id)) continue;
            Double score = scores.get(id);
            // Unobserved items without a recipe are provisionally common. Recipe results
            // remain unseeded so their value is derived from their ingredients.
            if (score == null && familyRecipeResults.contains(families.priceKey(id))) continue;
            prices.put(id, price(score == null ? common : score, coal, diamond));
            if (score == null) origins.put(id, "fallback:common");
        }
        prices.put("minecraft:coal", (long) COAL_CENTS);
        prices.put("minecraft:diamond", (long) DIAMOND_CENTS);
        origins.put("minecraft:coal", "reference:coal");
        origins.put("minecraft:diamond", "reference:diamond");
        origins.keySet().retainAll(prices.keySet());
        long fallback = origins.values().stream().filter("fallback:common"::equals).count();
        PovertyCraft.LOGGER.info("Raw prices: {} entries, {} using the common fallback", prices.size(), fallback);
        // Audit: an item at the ceiling is either truly scarce or a source the model does not recognize.
        var atCeiling = new TreeMap<String, java.util.List<String>>();
        prices.forEach((item, price) -> {
            if (price >= (long) CEILING_CENTS) {
                String origin = origins.getOrDefault(item, "?");
                atCeiling.computeIfAbsent(origin.contains(":") ? origin.substring(0, origin.indexOf(':')) : origin,
                        key -> new java.util.ArrayList<>()).add(item);
            }
        });
        atCeiling.forEach((origin, items) -> PovertyCraft.LOGGER.info("Ceiling audit: {} items from '{}': {}", items.size(), origin, items));
        return new Estimates(prices, origins);
    }

    private static void mergeScores(Map<String, Double> scores, Map<String, String> origins, Map<String, Double> values, String origin) {
        values.forEach((item, score) -> {
            if (score > scores.getOrDefault(item, 0.0)) {
                scores.put(item, score);
                origins.put(item, origin);
            }
        });
    }

    private static JsonObject readRules(ResourceManager resources) {
        try (var reader = resources.getResourceOrThrow(PovertyCraft.id("raw_rules.json")).openAsReader()) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read raw resource rules", exception);
        }
    }

    static Map<Identifier, JsonObject> documents(ResourceManager resources, String directory) {
        var result = new TreeMap<Identifier, JsonObject>();
        resources.listResources(directory, id -> id.getPath().endsWith(".json")).entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).forEach(entry -> {
                    String path = entry.getKey().getPath();
                    String name = path.substring(directory.length() + 1, path.length() - 5);
                    try (var reader = entry.getValue().openAsReader()) {
                        var json = JsonParser.parseReader(reader);
                        if (json.isJsonObject()) result.put(Identifier.fromNamespaceAndPath(entry.getKey().getNamespace(), name), json.getAsJsonObject());
                    } catch (IOException | RuntimeException exception) {
                        PovertyCraft.LOGGER.warn("Cannot read resource {}: {}", entry.getKey(), exception.getMessage());
                    }
                });
        return result;
    }

    private static long price(double score, double coal, double diamond) {
        double low = StrictMath.log(COAL_CENTS / (CEILING_CENTS - COAL_CENTS));
        double high = StrictMath.log(DIAMOND_CENTS / (CEILING_CENTS - DIAMOND_CENTS));
        double dx = StrictMath.log(coal / diamond);
        double curve = (high - low - INITIAL_SLOPE * dx) / (dx * dx);
        double x = StrictMath.log(coal / Math.max(1e-9, score));
        double positive = Math.max(0, x);
        double logit = low + INITIAL_SLOPE * x + curve * positive * positive;
        return Math.max(1, Math.min((long) CEILING_CENTS, Math.round(CEILING_CENTS / (1 + StrictMath.exp(-logit)))));
    }

    /** The common terrain reference is this many times the coal supply. */
    static final int COMMON_TERRAIN_MULTIPLE = 4;

    private static double commonScore(double coal) {
        return coal * COMMON_TERRAIN_MULTIPLE;
    }

    private Map<String, Double> feature(JsonElement value, HashSet<Identifier> visiting) {
        var out = new TreeMap<String, Double>();
        if (value == null) return out;
        if (value.isJsonPrimitive()) {
            var id = Identifier.parse(value.getAsString());
            return referenced(id, placed.containsKey(id), visiting);
        }
        if (!value.isJsonObject()) return out;
        var object = value.getAsJsonObject();
        if (object.has("feature") && object.has("placement")) {
            double count = 1;
            for (var element : object.getAsJsonArray("placement")) {
                var modifier = element.getAsJsonObject();
                String type = LootYield.string(modifier.get("type"));
                if (type.equals("minecraft:count")) count *= LootYield.number(modifier.get("count"), 1);
                if (type.equals("minecraft:rarity_filter")) count /= Math.max(1, LootYield.number(modifier.get("chance"), 1));
            }
            var target = object.get("feature");
            var content = target.isJsonPrimitive() ? referenced(Identifier.parse(target.getAsString()), false, visiting)
                    : feature(target, visiting);
            LootYield.add(out, content, count);
            return out;
        }
        String type = LootYield.string(object.get("type"));
        switch (type) {
            case "minecraft:ore", "minecraft:scattered_ore" -> {
                // Targets describe alternative host rock states, not separate veins.
                if (object.has("targets")) for (var target : object.getAsJsonArray("targets")) {
                    var states = states(target.getAsJsonObject().get("state"));
                    var drops = new TreeMap<String, Double>();
                    states.forEach((state, weight) -> LootYield.add(drops, blockDrops(state), weight));
                    drops.forEach((item, count) -> out.merge(item, count * LootYield.number(object.get("size"), 1), Math::max));
                }
            }
            case "minecraft:simple_block" -> addProvider(out, object.get("to_place"), 1);
            case "minecraft:disk" -> {
                double radius = LootYield.number(object.get("radius"), 1);
                addProvider(out, object.get("state_provider"), Math.PI * radius * radius * (1 + 2 * LootYield.number(object.get("half_height"), 0)));
            }
            case "minecraft:random_patch", "minecraft:flower", "minecraft:vegetation_patch", "minecraft:waterlogged_vegetation_patch" ->
                    LootYield.add(out, feature(object.has("feature") ? object.get("feature") : object.get("vegetation_feature"), visiting),
                            LootYield.number(object.get("tries"), 1));
            case "minecraft:tree" -> {
                var trunk = object.has("trunk_placer") ? object.getAsJsonObject("trunk_placer") : new JsonObject();
                double height = LootYield.number(trunk.get("base_height"), 4)
                        + (LootYield.number(trunk.get("height_rand_a"), 0) + LootYield.number(trunk.get("height_rand_b"), 0)) / 2;
                addProvider(out, object.get("trunk_provider"), height * trunkFactor);
                addRenewableProvider(out, object.get("foliage_provider"), foliagePerTree, foliageHarvests);
                if (object.has("decorators")) for (var element : object.getAsJsonArray("decorators")) {
                    var decorator = element.getAsJsonObject();
                    if (LootYield.string(decorator.get("type")).equals("minecraft:place_on_ground")) {
                        addProvider(out, decorator.get("block_state_provider"), LootYield.number(decorator.get("tries"), 1) * groundChance);
                    }
                }
            }
            case "minecraft:geode" -> {
                if (object.has("blocks")) {
                    var blocks = object.getAsJsonObject("blocks");
                    addProvider(out, blocks.get("inner_layer_provider"), geodeBlocks);
                    if (blocks.has("inner_placements")) for (var state : blocks.getAsJsonArray("inner_placements")) {
                        if (LootYield.string(state).endsWith("_cluster")) addRenewableProvider(out, state, geodeClusters, geodeRegrowth);
                    }
                }
            }
            case "minecraft:huge_fungus" -> {
                addProvider(out, object.get("stem_state"), fungusStem * trunkFactor);
                addProvider(out, object.get("hat_state"), fungusHat);
                addProvider(out, object.get("decor_state"), fungusHat * groundChance);
            }
            case "minecraft:random_selector" -> {
                double remaining = 1;
                if (object.has("features")) for (var element : object.getAsJsonArray("features")) {
                    var choice = element.getAsJsonObject();
                    double chance = Math.clamp(LootYield.number(choice.get("chance"), 0), 0, 1);
                    LootYield.add(out, feature(choice.get("feature"), visiting), remaining * chance);
                    remaining *= 1 - chance;
                }
                LootYield.add(out, feature(object.get("default"), visiting), remaining);
            }
            case "minecraft:simple_random_selector" -> {
                if (object.has("features")) {
                    var choices = object.getAsJsonArray("features");
                    for (var choice : choices) LootYield.add(out, feature(choice, visiting), 1.0 / Math.max(1, choices.size()));
                }
            }
            case "minecraft:random_boolean_selector" -> {
                LootYield.add(out, feature(object.get("feature_true"), visiting), 0.5);
                LootYield.add(out, feature(object.get("feature_false"), visiting), 0.5);
            }
            default -> { }
        }
        return out;
    }

    private Map<String, Double> referenced(Identifier id, boolean placement, HashSet<Identifier> visiting) {
        var key = id.withPath((placement ? "placed/" : "configured/") + id.getPath());
        var cached = featureCache.get(key);
        if (cached != null) return cached;
        if (!visiting.add(key)) return Map.of();
        var definition = (placement ? placed : features).get(id);
        var result = definition == null ? Map.<String, Double>of() : feature(definition, visiting);
        visiting.remove(key);
        featureCache.put(key, result);
        return result;
    }

    private record State(Identifier block, JsonObject properties) {}

    private Map<State, Double> states(JsonElement value) {
        return states(value, new HashSet<>());
    }

    private Map<State, Double> states(JsonElement value, Set<Identifier> visiting) {
        var result = new java.util.HashMap<State, Double>();
        if (value == null) return result;
        if (value.isJsonPrimitive()) {
            String id = value.getAsString();
            if (id.contains(":")) {
                var key = Identifier.parse(id);
                var provider = providers.get(key);
                if (provider != null && visiting.add(key)) {
                    result.putAll(states(provider, visiting));
                    visiting.remove(key);
                } else if (provider == null) result.put(new State(key, null), 1.0);
            }
            return result;
        }
        if (!value.isJsonObject()) return result;
        var object = value.getAsJsonObject();
        String id = LootYield.string(object.get("id"));
        if (id.isEmpty()) id = LootYield.string(object.get("Name"));
        if (!id.isEmpty()) {
            result.put(new State(Identifier.parse(id), object.has("properties") ? object.getAsJsonObject("properties") : null), 1.0);
        } else if (object.has("entries")) {
            double total = 0;
            for (var element : object.getAsJsonArray("entries")) total += Math.max(0, LootYield.number(element.getAsJsonObject().get("weight"), 1));
            if (total > 0) for (var element : object.getAsJsonArray("entries")) {
                var entry = element.getAsJsonObject();
                double weight = Math.max(0, LootYield.number(entry.get("weight"), 1)) / total;
                states(entry.get("data"), visiting).forEach((state, amount) -> result.merge(state, amount * weight, Double::sum));
            }
        } else if (object.has("states")) {
            var choices = object.getAsJsonArray("states");
            for (var choice : choices) states(choice, visiting).forEach((state, weight) -> result.merge(state, weight / Math.max(1, choices.size()), Double::sum));
        } else if (object.has("default_state")) {
            // Noise providers vary spatially. Use a fixed normal-distribution approximation.
            double threshold = LootYield.number(object.get("threshold"), 0);
            double ordinary = 1 / (1 + StrictMath.exp(-1.7 * threshold));
            double high = Math.clamp(LootYield.number(object.get("high_chance"), 0.5), 0, 1);
            addStates(result, states(object.get("default_state"), visiting), ordinary);
            addStateList(result, object.get("high_states"), (1 - ordinary) * high, visiting);
            addStateList(result, object.get("low_states"), (1 - ordinary) * (1 - high), visiting);
        } else if (object.has("state")) return states(object.get("state"), visiting);
        else if (object.has("fallback")) return states(object.get("fallback"), visiting);
        return result;
    }

    private static void addStates(Map<State, Double> out, Map<State, Double> values, double weight) {
        values.forEach((state, amount) -> out.merge(state, amount * weight, Double::sum));
    }

    private void addStateList(Map<State, Double> out, JsonElement list, double weight, Set<Identifier> visiting) {
        if (list == null || !list.isJsonArray() || list.getAsJsonArray().isEmpty()) return;
        var choices = list.getAsJsonArray();
        for (var choice : choices) addStates(out, states(choice, visiting), weight / choices.size());
    }

    private void addProvider(Map<String, Double> out, JsonElement provider, double count) {
        states(provider).forEach((state, weight) -> {
            // Blocks that break instantly (flowers, grass, ferns, any modded plant) cost almost no effort per unit.
            double effort = instantBreak(state.block()) ? instantBreakOpportunities : 1;
            LootYield.add(out, blockDrops(state), count * weight * effort);
        });
    }

    private static boolean instantBreak(Identifier block) {
        return BuiltInRegistries.BLOCK.containsKey(block)
                && BuiltInRegistries.BLOCK.getValue(block).defaultBlockState()
                        .getDestroySpeed(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, net.minecraft.core.BlockPos.ZERO) == 0f;
    }

    private void addRenewableProvider(Map<String, Double> out, JsonElement provider, double count, double harvests) {
        states(provider).forEach((state, weight) -> {
            if (!BuiltInRegistries.BLOCK.containsKey(state.block())) return;
            var block = BuiltInRegistries.BLOCK.getValue(state.block());
            String blockItem = BuiltInRegistries.ITEM.getKey(block.asItem()).toString();
            calculateBlockDrops(state).forEach((item, amount) ->
                    out.merge(item, amount * count * weight * (item.equals(blockItem) ? 1 : harvests), Double::sum));
        });
    }

    private Map<String, Double> blockDrops(State state) {
        return dropCache.computeIfAbsent(state, this::calculateBlockDrops);
    }

    private Map<String, Double> calculateBlockDrops(State state) {
        var result = new TreeMap<String, Double>();
        if (!BuiltInRegistries.BLOCK.containsKey(state.block())) return result;
        var table = BuiltInRegistries.BLOCK.getValue(state.block()).getLootTable();
        if (table.isEmpty()) return result;
        for (var tool : LootYield.Tool.values()) {
            loot.drops(table.get().identifier(), tool, state.properties()).forEach((item, count) -> result.merge(item, count, Math::max));
        }
        return result;
    }

    private void mobScores(JsonObject biome, Map<String, Double> scores) {
        JsonObject spawns = null;
        if (biome.has("attributes")) {
            var attributes = biome.getAsJsonObject("attributes");
            if (attributes.has("minecraft:gameplay/natural_mob_spawns")) {
                var attribute = attributes.getAsJsonObject("minecraft:gameplay/natural_mob_spawns");
                if (attribute.has("argument")) spawns = attribute.getAsJsonObject("argument").getAsJsonObject("spawns_by_category");
            }
        }
        if (spawns == null && biome.has("spawners")) spawns = biome.getAsJsonObject("spawners");
        if (spawns == null) return;
        spawnScores(spawns, scores);
    }

    /** Effort to deal with a mob, relative to the reference mob (a zombie), from its registry attributes. */
    private double difficulty(net.minecraft.world.entity.EntityType<?> type) {
        if (!net.minecraft.world.entity.ai.attributes.DefaultAttributes.hasSupplier(type)) return 1;
        @SuppressWarnings("unchecked")
        var living = (net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.LivingEntity>) type;
        var supplier = net.minecraft.world.entity.ai.attributes.DefaultAttributes.getSupplier(living);
        double health = supplier.getBaseValue(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
        double damage = supplier.hasAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE)
                ? supplier.getBaseValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE) : 0;
        double value = health * (1 + damage / 10) / (mobReferenceHealth * (1 + mobReferenceDamage / 10));
        return Double.isFinite(value) ? Math.clamp(value, mobDifficultyMin, mobDifficultyMax) : 1;
    }

    private void spawnScores(JsonObject spawns, Map<String, Double> scores) {
        for (var category : spawns.entrySet()) {
            if (!category.getValue().isJsonArray()) continue;
            var entries = category.getValue().getAsJsonArray();
            double total = 0;
            for (var element : entries) total += LootYield.number(element.getAsJsonObject().get("weight"), 1);
            if (total <= 0) continue;
            var local = new TreeMap<String, Double>();
            for (var element : entries) {
                var entry = element.getAsJsonObject();
                String type = LootYield.string(entry.get("type"));
                if (type.isEmpty()) continue;
                var id = Identifier.parse(type);
                if (!BuiltInRegistries.ENTITY_TYPE.containsKey(id)) continue;
                var table = BuiltInRegistries.ENTITY_TYPE.getValue(id).getDefaultLootTable();
                if (table.isEmpty()) continue;
                double count = LootYield.number(entry.get("count"), 1);
                double probability = LootYield.number(entry.get("weight"), 1) / total;
                double factor = mobOpportunities * probability * count / (1 + mobEffort * count)
                        / difficulty(BuiltInRegistries.ENTITY_TYPE.getValue(id));
                mobSupply.merge(id.toString(), factor, Math::max);
                var drops = loot.drops(table.get().identifier(), LootYield.Tool.NORMAL, null);
                // Smooth rare secondary drops before applying the steep price curve.
                drops.replaceAll((item, amount) -> amount < 1 ? StrictMath.pow(amount, mobDropExponent) : amount);
                LootYield.add(local, drops, factor);
            }
            local.forEach((item, count) -> scores.merge(item, count, Math::max));
        }
    }

    private void cropScores(Map<String, Double> scores, JsonObject rules) {
        for (var block : BuiltInRegistries.BLOCK) {
            if (!(block instanceof net.minecraft.world.level.block.CropBlock)
                    && !(block instanceof net.minecraft.world.level.block.NetherWartBlock)) continue;
            var table = block.getLootTable();
            if (table.isEmpty()) continue;
            var properties = new JsonObject();
            int age = block instanceof net.minecraft.world.level.block.CropBlock crop ? crop.getMaxAge()
                    : net.minecraft.world.level.block.NetherWartBlock.MAX_AGE;
            properties.addProperty("age", Integer.toString(age));
            // One mature crop per reference harvest, including its expected seed return.
            var drops = loot.drops(table.get().identifier(), LootYield.Tool.NORMAL, properties);
            String blockId = BuiltInRegistries.BLOCK.getKey(block).toString();
            var replants = rules.getAsJsonObject("crop_replant");
            if (replants != null && replants.has(blockId)) {
                String seed = replants.get(blockId).getAsString();
                drops.computeIfPresent(seed, (item, count) -> Math.max(0, count - 1));
            }
            drops.forEach((item, count) -> {
                if (count > 0) scores.merge(item, count * cropOpportunities, Math::max);
            });
        }
    }

    private void renewableScores(Map<String, Double> scores, JsonObject rules) {
        if (!rules.has("renewable_sources")) return;
        for (var element : rules.getAsJsonArray("renewable_sources")) {
            try {
                var source = element.getAsJsonObject();
                var blockId = Identifier.parse(source.get("block").getAsString());
                if (!BuiltInRegistries.BLOCK.containsKey(blockId)) continue;
                var harvestId = source.has("harvest") ? Identifier.parse(source.get("harvest").getAsString()) : blockId;
                if (!BuiltInRegistries.BLOCK.containsKey(harvestId)) continue;
                var table = BuiltInRegistries.BLOCK.getValue(harvestId).getLootTable();
                if (table.isEmpty()) continue;
                var properties = source.has("state") ? source.getAsJsonObject("state") : null;
                double opportunities = cropOpportunities * LootYield.number(source.get("factor"), 1);
                if (!(opportunities > 0 && Double.isFinite(opportunities))) continue;
                var tool = source.has("tool") ? LootYield.Tool.valueOf(source.get("tool").getAsString()) : LootYield.Tool.NORMAL;
                var drops = loot.drops(table.get().identifier(), tool, properties);
                if (source.has("replant")) {
                    String seed = source.get("replant").getAsString();
                    drops.computeIfPresent(seed, (item, count) -> Math.max(0, count - 1));
                }
                drops.forEach((item, count) -> {
                    if (count > 0) scores.merge(item, count * opportunities, Math::max);
                });
            } catch (RuntimeException exception) {
                PovertyCraft.LOGGER.warn("Cannot estimate renewable source {}: {}", element, exception.getMessage());
            }
        }
    }

    private void surfaceScores(ResourceManager resources, Map<String, Double> scores) {
        // Surface rules describe terrain outside placed features. All such blocks use
        // the same common-terrain reference unless a more productive source exists.
        var blocks = new HashSet<String>();
        for (var setting : documents(resources, "worldgen/noise_settings").values()) {
            var base = setting.get("default_block");
            if (base != null && base.isJsonObject()) {
                String id = LootYield.string(base.getAsJsonObject().get("Name"));
                if (id.isEmpty()) id = LootYield.string(base.getAsJsonObject().get("id"));
                if (!id.isEmpty()) blocks.add(id);
            }
            collectSurface(setting.get("surface_rule"), blocks);
        }
        // Current world generation stores material rules in a separate registry.
        documents(resources, "worldgen/material_rule").forEach((id, rule) -> {
            if (!id.getPath().contains("ore_vein")) collectSurface(rule, blocks);
        });
        for (String block : blocks) blockDrops(new State(Identifier.parse(block), null))
                .forEach((item, count) -> scores.merge(item, count, Math::max));
    }

    private static void collectSurface(JsonElement value, Set<String> blocks) {
        if (value == null || !value.isJsonObject()) return;
        var object = value.getAsJsonObject();
        if (object.has("result_state")) {
            var state = object.get("result_state");
            String id = state.isJsonPrimitive() ? state.getAsString() : LootYield.string(state.getAsJsonObject().get("Name"));
            if (id.isEmpty() && state.isJsonObject()) id = LootYield.string(state.getAsJsonObject().get("id"));
            if (!id.isEmpty()) blocks.add(id);
        }
        if (object.has("id") && object.has("properties")) blocks.add(LootYield.string(object.get("id")));
        for (var entry : object.entrySet()) {
            if (entry.getKey().equals("result_state") || entry.getKey().equals("default_block")) {
                var state = entry.getValue();
                String id = state.isJsonPrimitive() ? state.getAsString() : LootYield.string(state.getAsJsonObject().get("Name"));
                if (id.isEmpty() && state.isJsonObject()) id = LootYield.string(state.getAsJsonObject().get("id"));
                if (!id.isEmpty()) blocks.add(id);
            } else if (entry.getValue().isJsonObject()) collectSurface(entry.getValue(), blocks);
            else if (entry.getValue().isJsonArray()) for (var child : entry.getValue().getAsJsonArray()) collectSurface(child, blocks);
        }
    }
}
