package povertycraft.economy;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Expected drops for reference tools, without using a world's random state. */
final class LootYield {
    enum Tool { NORMAL, PICK, SILK, SHEARS }

    private final Map<Identifier, JsonObject> tables;

    LootYield(Map<Identifier, JsonObject> tables) {
        this.tables = tables;
    }

    Map<String, Double> drops(Identifier table, Tool tool, JsonObject properties) {
        return drops(table, tool, properties, new HashSet<>());
    }

    private Map<String, Double> drops(Identifier id, Tool tool, JsonObject properties, HashSet<Identifier> visiting) {
        var result = new TreeMap<String, Double>();
        var table = tables.get(id);
        if (table == null || !visiting.add(id)) return result;
        if (table.has("pools")) for (var value : table.getAsJsonArray("pools")) {
            var pool = value.getAsJsonObject();
            double chance = condition(pool.get("condition"), tool, properties);
            double rolls = number(pool.get("rolls"), 1);
            if (chance <= 0 || rolls <= 0 || !pool.has("entries")) continue;
            var entries = new ArrayList<JsonObject>();
            pool.getAsJsonArray("entries").forEach(entry -> entries.add(entry.getAsJsonObject()));
            // Entry conditions determine eligibility before weighted selection.
            // Enumerate small pools exactly, including the chance of an empty pool.
            if (entries.size() <= 12) {
                poolEntries(result, entries, 0, 1, new ArrayList<>(), chance * rolls, tool, properties, visiting);
            } else {
                double total = entries.stream().mapToDouble(e -> weight(e) * condition(e.get("condition"), tool, properties)).sum();
                if (total > 0) for (var entry : entries) {
                    double p = weight(entry) * condition(entry.get("condition"), tool, properties) / total;
                    add(result, entry(entry, tool, properties, visiting), chance * rolls * p);
                }
            }
        }
        visiting.remove(id);
        return result;
    }

    private void poolEntries(Map<String, Double> out, List<JsonObject> entries, int index, double probability,
                             List<JsonObject> eligible, double multiplier, Tool tool, JsonObject properties,
                             HashSet<Identifier> visiting) {
        if (probability <= 0) return;
        if (index == entries.size()) {
            double total = eligible.stream().mapToDouble(this::weight).sum();
            if (total > 0) for (var entry : eligible) {
                add(out, entry(entry, tool, properties, visiting), multiplier * probability * weight(entry) / total);
            }
            return;
        }
        var entry = entries.get(index);
        double p = condition(entry.get("condition"), tool, properties);
        if (p < 1) poolEntries(out, entries, index + 1, probability * (1 - p), eligible, multiplier, tool, properties, visiting);
        if (p > 0) {
            eligible.add(entry);
            poolEntries(out, entries, index + 1, probability * p, eligible, multiplier, tool, properties, visiting);
            eligible.removeLast();
        }
    }

    private double weight(JsonObject entry) {
        return Math.max(0, number(entry.get("weight"), 1));
    }

    private Map<String, Double> entry(JsonObject entry, Tool tool, JsonObject properties, HashSet<Identifier> visiting) {
        var result = new TreeMap<String, Double>();
        String type = string(entry.get("type"));
        if (type.equals("minecraft:item")) {
            String item = string(entry.get("name"));
            if (!item.isEmpty()) result.put(item, 1.0);
        } else if (type.equals("minecraft:loot_table")) {
            String name = string(entry.get("value"));
            if (name.isEmpty()) name = string(entry.get("name"));
            if (!name.isEmpty()) result.putAll(drops(Identifier.parse(name), tool, properties, visiting));
        } else if (type.equals("minecraft:tag")) {
            String name = string(entry.get("items"));
            if (name.isEmpty()) name = string(entry.get("name"));
            if (name.startsWith("#")) name = name.substring(1);
            if (!name.isEmpty()) {
                var tag = TagKey.create(Registries.ITEM, Identifier.parse(name));
                var members = BuiltInRegistries.ITEM.get(tag).map(set -> set.stream().toList()).orElse(List.of());
                for (var member : members) result.put(BuiltInRegistries.ITEM.getKey(member.value()).toString(), 1.0 / members.size());
            }
        } else if (entry.has("children")) {
            double remaining = 1;
            for (var childValue : entry.getAsJsonArray("children")) {
                var child = childValue.getAsJsonObject();
                double p = condition(child.get("condition"), tool, properties);
                add(result, entry(child, tool, properties, visiting), type.equals("minecraft:alternatives") ? remaining * p : p);
                if (type.equals("minecraft:alternatives")) remaining *= 1 - p;
            }
        }
        if (entry.has("functions")) functions(result, entry.get("functions"), tool, properties);
        if (entry.has("modifier")) functions(result, entry.get("modifier"), tool, properties);
        return result;
    }

    private void functions(Map<String, Double> values, JsonElement functions, Tool tool, JsonObject properties) {
        if (functions.isJsonArray()) {
            functions.getAsJsonArray().forEach(function -> functions(values, function, tool, properties));
            return;
        }
        if (!functions.isJsonObject()) return;
        var function = functions.getAsJsonObject();
        double p = condition(function.get("condition"), tool, properties);
        if (string(function.get("type")).equals("minecraft:set_count")) {
            double count = nonnegativeCount(function.get("count"), 1);
            boolean add = function.has("add") && function.get("add").getAsBoolean();
            values.replaceAll((item, old) -> old * (1 - p) + (add ? old + count : count) * p);
        }
        // Fortune, looting, explosions and burning are absent in the reference context.
    }

    private double condition(JsonElement value, Tool tool, JsonObject properties) {
        if (value == null) return 1;
        if (value.isJsonArray()) {
            double p = 1;
            for (var term : value.getAsJsonArray()) p *= condition(term, tool, properties);
            return p;
        }
        if (value.isJsonPrimitive()) {
            return switch (value.getAsString()) {
                case "minecraft:tool/can_silk_touch" -> tool == Tool.SILK ? 1 : 0;
                case "minecraft:tool/can_shear" -> tool == Tool.SHEARS ? 1 : 0;
                default -> unknown(value.getAsString());
            };
        }
        var rule = value.getAsJsonObject();
        String type = string(rule.get("type"));
        return switch (type) {
            case "minecraft:random_chance" -> clamp(number(rule.get("chance"), 0));
            case "minecraft:random_chance_with_enchanted_bonus" -> clamp(number(rule.get("unenchanted_chance"), 0));
            case "minecraft:table_bonus" -> rule.has("chances") && !rule.getAsJsonArray("chances").isEmpty()
                    ? clamp(number(rule.getAsJsonArray("chances").get(0), 0)) : 0;
            case "minecraft:survives_explosion", "minecraft:killed_by_player" -> 1;
            case "minecraft:match_tool" -> {
                var predicate = rule.getAsJsonObject("predicate");
                if (predicate == null || tool == Tool.NORMAL) yield 0;
                var item = tool == Tool.SHEARS ? net.minecraft.world.item.Items.SHEARS : net.minecraft.world.item.Items.IRON_PICKAXE;
                var allowed = predicate.get("items");
                if (allowed == null) yield 1;
                if (allowed.isJsonArray()) {
                    double match = 0;
                    for (var id : allowed.getAsJsonArray()) if (matchesItem(id.getAsString(), item)) match = 1;
                    yield match;
                }
                yield matchesItem(string(allowed), item) ? 1 : 0;
            }
            case "minecraft:inverted" -> 1 - condition(rule.get("term"), tool, properties);
            case "minecraft:all_of" -> condition(rule.get("terms"), tool, properties);
            case "minecraft:any_of" -> {
                double no = 1;
                if (rule.has("terms")) for (var term : rule.getAsJsonArray("terms")) no *= 1 - condition(term, tool, properties);
                yield 1 - no;
            }
            case "minecraft:match_block", "minecraft:block_state_property" -> {
                var state = rule.has("state") ? rule.getAsJsonObject("state") : rule.getAsJsonObject("properties");
                double p = 1;
                if (state != null) for (var property : state.entrySet()) {
                    String actual = properties != null && properties.has(property.getKey())
                            ? string(properties.get(property.getKey())) : "1";
                    if (!actual.equals(string(property.getValue()))) p = 0;
                }
                yield p;
            }
            // Variant selection by entity components (chicken egg colour) does not limit what the mob can produce.
            case "minecraft:entity_properties" -> {
                var predicate = rule.getAsJsonObject("predicate");
                yield predicate != null && predicate.keySet().equals(java.util.Set.of("minecraft:components")) ? 1 : unknown(type);
            }
            default -> unknown(type);
        };
    }

    private static final java.util.Set<String> UNKNOWN_CONDITIONS = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Unrecognized conditions keep their old value of zero, but are reported once per type. */
    private static double unknown(String type) {
        if (UNKNOWN_CONDITIONS.add(type)) {
            povertycraft.PovertyCraft.LOGGER.warn("Loot condition '{}' is not modelled and counts as never satisfied", type);
        }
        return 0;
    }

    static double number(JsonElement value, double fallback) {
        if (value == null) return fallback;
        if (value.isJsonPrimitive()) {
            try { return value.getAsDouble(); } catch (NumberFormatException ignored) { return fallback; }
        }
        if (!value.isJsonObject()) return fallback;
        var object = value.getAsJsonObject();
        if (string(object.get("type")).equals("minecraft:binomial")) {
            return Math.max(0, number(object.get("n"), 0)) * clamp(number(object.get("p"), 0));
        }
        if (object.has("distribution") && object.get("distribution").isJsonArray()) {
            double sum = 0, weights = 0;
            for (var element : object.getAsJsonArray("distribution")) {
                var entry = element.getAsJsonObject();
                double weight = Math.max(0, number(entry.get("weight"), 1));
                sum += number(entry.get("data"), fallback) * weight;
                weights += weight;
            }
            return weights > 0 ? sum / weights : fallback;
        }
        for (var pair : List.of(List.of("min", "max"), List.of("min_inclusive", "max_inclusive"))) {
            if (object.has(pair.get(0)) && object.has(pair.get(1))) {
                return (number(object.get(pair.get(0)), fallback) + number(object.get(pair.get(1)), fallback)) / 2;
            }
        }
        return object.has("value") ? number(object.get("value"), fallback) : fallback;
    }

    private static boolean matchesItem(String value, net.minecraft.world.item.Item item) {
        if (value.startsWith("#")) return item.builtInRegistryHolder().is(
                TagKey.create(Registries.ITEM, Identifier.parse(value.substring(1))));
        return !value.isEmpty() && BuiltInRegistries.ITEM.getKey(item).toString().equals(value);
    }

    private static double nonnegativeCount(JsonElement value, double fallback) {
        if (value != null && value.isJsonObject()) {
            var object = value.getAsJsonObject();
            if (object.has("min") && object.has("max")) {
                int min = (int) number(object.get("min"), 0), max = (int) number(object.get("max"), 0);
                if (min < 0 && max >= min && (long) max - min < 10000) {
                    double sum = 0;
                    for (int n = min; n <= max; n++) sum += Math.max(0, n);
                    return sum / (max - min + 1);
                }
            }
        }
        return Math.max(0, number(value, fallback));
    }

    static String string(JsonElement value) {
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    static void add(Map<String, Double> out, Map<String, Double> values, double factor) {
        if (factor > 0) values.forEach((item, count) -> {
            double amount = count * factor;
            if (Double.isFinite(amount) && amount > 0) out.merge(item, amount, Double::sum);
        });
    }

    private static double clamp(double p) { return Math.clamp(p, 0, 1); }
}
