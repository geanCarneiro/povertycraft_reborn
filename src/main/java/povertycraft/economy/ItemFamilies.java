package povertycraft.economy;

import com.google.gson.JsonParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import povertycraft.PovertyCraft;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Economic equivalences. Catalog presentation is determined separately. */
public final class ItemFamilies {
    private final Map<String, String> prices;

    private ItemFamilies(Map<String, String> prices) {
        this.prices = Map.copyOf(prices);
    }

    static ItemFamilies load(ResourceManager resources) {
        var prices = new TreeMap<String, String>();
        try (var reader = resources.getResourceOrThrow(PovertyCraft.id("item_families.json")).openAsReader()) {
            var root = JsonParser.parseReader(reader).getAsJsonObject();
            var sets = root.getAsJsonObject("sets");
            for (var element : root.getAsJsonArray("families")) {
                var rule = element.getAsJsonObject();
                if (rule.has("same_price") && !rule.get("same_price").getAsBoolean()) continue;
                var members = new ArrayList<String>();
                if (rule.has("items")) rule.getAsJsonArray("items").forEach(item -> members.add(item.getAsString()));
                if (rule.has("set") && rule.has("patterns")) {
                    for (var variant : sets.getAsJsonArray(rule.get("set").getAsString())) {
                        for (var pattern : rule.getAsJsonArray("patterns")) {
                            members.add(pattern.getAsString().replace("{variant}", variant.getAsString()));
                        }
                    }
                }
                List<String> registered = members.stream().map(Identifier::parse)
                        .filter(BuiltInRegistries.ITEM::containsKey).map(Identifier::toString).distinct().sorted().toList();
                for (String item : registered) {
                    if (prices.putIfAbsent(item, registered.getFirst()) != null) {
                        throw new IllegalStateException("Item belongs to multiple price groups: " + item);
                    }
                }
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot load item families", exception);
        }
        return new ItemFamilies(prices);
    }

    String priceKey(String item) { return prices.getOrDefault(item, item); }

    Map<String, String> priceKeys() { return prices; }

    void shareScores(Map<String, Double> scores, Map<String, String> origins) {
        var best = new TreeMap<String, String>();
        prices.forEach((item, key) -> {
            if (!scores.containsKey(item)) return;
            String previous = best.get(key);
            if (previous == null || scores.get(item) > scores.get(previous)
                    || (scores.get(item).equals(scores.get(previous)) && item.compareTo(previous) < 0)) {
                best.put(key, item);
            }
        });
        var shared = new TreeMap<String, Double>();
        var sharedOrigins = new TreeMap<String, String>();
        prices.forEach((item, key) -> {
            String source = best.get(key);
            if (source != null) {
                shared.put(item, scores.get(source));
                sharedOrigins.put(item, "family:" + key + ":" + origins.getOrDefault(source, source));
            }
        });
        scores.putAll(shared);
        origins.putAll(sharedOrigins);
    }

    List<PriceCatalog.Recipe> normalize(List<PriceCatalog.Recipe> recipes) {
        return recipes.stream().map(recipe -> {
            var ingredients = recipe.ingredients().stream().map(ingredient ->
                    new PriceCatalog.Ingredient(ingredient.items().stream().map(this::priceKey).toList(), ingredient.count())).toList();
            var fuels = new TreeMap<String, java.math.BigDecimal>();
            recipe.fuelUnits().forEach((item, units) -> fuels.merge(priceKey(item), units, java.math.BigDecimal::min));
            var remainders = new TreeMap<String, String>();
            recipe.fuelRemainders().forEach((item, remainder) -> remainders.put(priceKey(item), priceKey(remainder)));
            var byproducts = new TreeMap<String, java.math.BigDecimal>();
            recipe.byproducts().forEach((item, count) -> byproducts.merge(priceKey(item), count, java.math.BigDecimal::add));
            var wear = new TreeMap<String, java.math.BigDecimal>();
            recipe.toolWear().forEach((item, count) -> wear.merge(priceKey(item), count, java.math.BigDecimal::add));
            return new PriceCatalog.Recipe(recipe.id(), priceKey(recipe.result()), recipe.count(), ingredients,
                    recipe.bonusPercent(), recipe.availableInSurvival(), fuels, remainders, byproducts, wear);
        }).toList();
    }
}
