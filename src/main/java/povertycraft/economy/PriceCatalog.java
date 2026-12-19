package povertycraft.economy;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;

public final class PriceCatalog {
    private static final MathContext PRECISION = MathContext.DECIMAL128;
    private static final MathContext CONSERVATIVE_COST = new MathContext(34, RoundingMode.DOWN);
    private static final BigDecimal PURCHASE_MULTIPLIER = new BigDecimal("1.25");
    private final Map<String, Quote> quotes;

    private PriceCatalog(Map<String, Quote> quotes) {
        this.quotes = Map.copyOf(quotes);
    }

    PriceCatalog withAliases(Map<String, String> aliases) {
        var expanded = new TreeMap<>(quotes);
        aliases.forEach((item, key) -> {
            var quote = quotes.get(key);
            if (quote != null) expanded.put(item, quote);
        });
        return new PriceCatalog(expanded);
    }

    public record Ingredient(List<String> items, int count) {
        public Ingredient {
            items = items.stream().distinct().sorted().toList();
            if (items.isEmpty() || count < 1) {
                throw new IllegalArgumentException("An ingredient needs at least one item and a positive count");
            }
        }
    }

    public record Recipe(String id, String result, int count, List<Ingredient> ingredients,
                         int bonusPercent, boolean availableInSurvival, Map<String, BigDecimal> fuelUnits,
                         Map<String, String> fuelRemainders, Map<String, BigDecimal> byproducts,
                         Map<String, BigDecimal> toolWear) {
        public Recipe(String id, String result, int count, List<Ingredient> ingredients,
                      int bonusPercent, boolean availableInSurvival) {
            this(id, result, count, ingredients, bonusPercent, availableInSurvival, Map.of(), Map.of(), Map.of(), Map.of());
        }

        public Recipe(String id, String result, int count, List<Ingredient> ingredients,
                      int bonusPercent, boolean availableInSurvival, Map<String, BigDecimal> fuelUnits,
                      Map<String, String> fuelRemainders) {
            this(id, result, count, ingredients, bonusPercent, availableInSurvival, fuelUnits, fuelRemainders, Map.of(), Map.of());
        }

        public Recipe {
            ingredients = List.copyOf(ingredients);
            fuelUnits = Map.copyOf(fuelUnits);
            fuelRemainders = Map.copyOf(fuelRemainders);
            byproducts = Map.copyOf(byproducts);
            toolWear = Map.copyOf(toolWear);
            if (byproducts.values().stream().anyMatch(value -> value.signum() <= 0)
                    || toolWear.values().stream().anyMatch(value -> value.signum() <= 0)) {
                throw new IllegalArgumentException("Byproducts and tool wear must be positive for " + id);
            }
            if (ingredients.isEmpty() || count < 1) {
                throw new IllegalArgumentException("A recipe needs ingredients and a positive output count");
            }
            if (bonusPercent < 0) {
                throw new IllegalArgumentException("Negative recipe bonus for " + id);
            }
        }
    }

    public record Quote(long sell, long buy, String source, boolean limitedByPurchaseCost) {}

    record Estimate(BigDecimal cents, String source, Set<String> path) {}

    /** A configured reference price. A null buy price uses the usual shop markup. */
    record OverridePrice(long sell, Long buy) {
        OverridePrice {
            if (sell < 1 || (buy != null && buy <= sell)) {
                throw new IllegalArgumentException("Buy price must exceed a positive sell price");
            }
        }
    }

    /** Intermediate values allow an unchanged recipe graph to be recalculated by dependency. */
    record State(Map<String, Estimate> nominal, Map<String, Long> purchases,
                 Map<String, BigDecimal> costs, Map<String, Estimate> balanced) {}

    private record Conversion(String from, String to, long input, long output) {
        static Conversion normalized(String from, String to, long input, long output) {
            long a = input;
            long b = output;
            while (b != 0) {
                long remainder = a % b;
                a = b;
                b = remainder;
            }
            return new Conversion(from, to, input / a, output / a);
        }

        Conversion reverse() {
            return new Conversion(to, from, output, input);
        }
    }

    public static PriceCatalog calculate(Map<String, Long> basePrices, List<Recipe> recipes) {
        return calculate(basePrices, recipes, Map.of());
    }

    public static PriceCatalog calculate(Map<String, Long> basePrices, List<Recipe> recipes,
                                         Map<String, Long> minimumPurchasePrices) {
        return fromState(calculateState(basePrices, recipes, minimumPurchasePrices, Map.of(), null, Set.of()));
    }

    static State calculateState(Map<String, Long> basePrices, List<Recipe> recipes,
                                Map<String, Long> minimumPurchasePrices, Map<String, OverridePrice> overrides,
                                State previous, Set<String> changedItems) {
        var ordered = recipes.stream().sorted(Comparator.comparing(Recipe::id)).toList();
        var index = new RecipeIndex(ordered);
        Set<String> affected = previous == null ? null : index.dependentsOf(changedItems);
        var reversible = reversibleRecipes(ordered);
        var minimumNominal = new TreeMap<String, BigDecimal>();
        minimumPurchasePrices.forEach((item, price) -> minimumNominal.put(item,
                BigDecimal.valueOf(price).divide(PURCHASE_MULTIPLIER, PRECISION)));
        int itemCount = (int) java.util.stream.Stream.concat(basePrices.keySet().stream(),
                java.util.stream.Stream.concat(overrides.keySet().stream(), ordered.stream().map(Recipe::result)))
                .distinct().count();

        var nominal = estimatePrices(basePrices, index, reversible, Map.of(), minimumNominal, overrides,
                itemCount, affected, previous == null ? Map.of() : previous.nominal());
        var purchasePrices = new TreeMap<String, Long>();
        nominal.forEach((item, estimate) -> {
            long markedUp = estimate.cents().multiply(PURCHASE_MULTIPLIER)
                    .setScale(0, RoundingMode.UP).longValueExact();
            var override = overrides.get(item);
            purchasePrices.put(item, override != null && override.buy() != null ? override.buy()
                    : Math.max(Math.addExact(saleCents(estimate.cents()), 1), markedUp));
        });
        // Keep shop prices fixed while limiting resale. Repricing shop inputs after a cap
        // could make a production route cheaper than the cap was calculated for.
        var costs = acquisitionCosts(purchasePrices, index, itemCount, affected,
                previous == null ? Map.of() : previous.costs());
        var balanced = estimatePrices(basePrices, index, reversible, costs, minimumNominal, overrides,
                itemCount, affected, previous == null ? Map.of() : previous.balanced());
        return new State(nominal, purchasePrices, costs, balanced);
    }

    static PriceCatalog fromState(State state) {
        var quotes = new TreeMap<String, Quote>();
        state.balanced().forEach((item, estimate) -> {
            long sell = Math.min(saleCents(estimate.cents()), floorCents(state.costs().get(item)));
            boolean limited = sell < saleCents(state.nominal().get(item).cents());
            quotes.put(item, new Quote(sell, state.purchases().get(item), estimate.source(), limited));
        });
        return new PriceCatalog(quotes);
    }

    private static long floorCents(BigDecimal cents) {
        return cents.setScale(0, RoundingMode.DOWN).longValueExact();
    }

    private static long saleCents(BigDecimal cents) {
        return Math.max(1, floorCents(cents));
    }

    /** Index every possible input, including alternatives, fuel, tools and returned items. */
    private static final class RecipeIndex {
        private final List<Recipe> recipes;
        private final Map<String, List<Integer>> consumers = new HashMap<>();
        private final Set<String> configuredResults = new HashSet<>();

        RecipeIndex(List<Recipe> recipes) {
            this.recipes = recipes;
            for (int i = 0; i < recipes.size(); i++) {
                var recipe = recipes.get(i);
                if (recipe.id().startsWith("povertycraft:compat/")) configuredResults.add(recipe.result());
                var inputs = new HashSet<String>();
                recipe.ingredients().forEach(ingredient -> inputs.addAll(ingredient.items()));
                inputs.addAll(recipe.fuelUnits().keySet());
                inputs.addAll(recipe.fuelRemainders().values());
                inputs.addAll(recipe.byproducts().keySet());
                inputs.addAll(recipe.toolWear().keySet());
                for (String input : inputs) consumers.computeIfAbsent(input, unused -> new ArrayList<>()).add(i);
            }
        }

        Set<String> dependentsOf(Set<String> roots) {
            var found = new HashSet<>(roots);
            var pending = new ArrayDeque<>(roots);
            while (!pending.isEmpty()) {
                for (int index : consumers.getOrDefault(pending.removeFirst(), List.of())) {
                    String result = recipes.get(index).result();
                    if (found.add(result)) pending.addLast(result);
                }
            }
            return found;
        }

        // Only revisit recipes whose inputs changed. Stable ordering keeps results reproducible.
        boolean run(Set<String> affected, boolean survivalOnly, int maxPasses, Predicate<Recipe> update) {
            var pending = new TreeSet<Integer>();
            for (int i = 0; i < recipes.size(); i++) {
                if (eligible(recipes.get(i), affected, survivalOnly)) pending.add(i);
            }
            for (int pass = 0; pass < maxPasses && !pending.isEmpty(); pass++) {
                var next = new TreeSet<Integer>();
                for (int index : pending) {
                    var recipe = recipes.get(index);
                    if (!update.test(recipe)) continue;
                    for (int consumer : consumers.getOrDefault(recipe.result(), List.of())) {
                        if (eligible(recipes.get(consumer), affected, survivalOnly)) next.add(consumer);
                    }
                }
                pending = next;
            }
            return !pending.isEmpty();
        }

        private boolean eligible(Recipe recipe, Set<String> affected, boolean survivalOnly) {
            return (!survivalOnly || recipe.availableInSurvival()) && (affected == null || affected.contains(recipe.result()));
        }
    }

    private static Map<String, Estimate> estimatePrices(Map<String, Long> basePrices, RecipeIndex index,
                                                        Set<String> reversible, Map<String, BigDecimal> costs,
                                                        Map<String, BigDecimal> minimumNominal,
                                                        Map<String, OverridePrice> overrides, int itemCount,
                                                        Set<String> affected, Map<String, Estimate> previous) {
        var estimates = new TreeMap<String, Estimate>();
        if (affected != null) previous.forEach((item, estimate) -> {
            if (!affected.contains(item)) estimates.put(item, estimate);
        });
        basePrices.forEach((item, cents) -> {
            if ((affected != null && !affected.contains(item)) || overrides.containsKey(item)
                    || index.configuredResults.contains(item)) return;
            if (cents < 1) {
                throw new IllegalArgumentException("Base price must be positive for " + item);
            }
            estimates.put(item, new Estimate(limit(BigDecimal.valueOf(cents), costs.get(item)), item, Set.of(item)));
        });
        overrides.forEach((item, price) -> {
            if (affected == null || affected.contains(item)) estimates.put(item,
                    new Estimate(limit(BigDecimal.valueOf(price.sell()), costs.get(item)), "config:" + item, Set.of(item)));
        });
        Predicate<Recipe> update = recipe -> {
            if (overrides.containsKey(recipe.result())) return false;
            if (index.configuredResults.contains(recipe.result()) && !recipe.id().startsWith("povertycraft:compat/")) return false;
            int bonus = reversible.contains(recipe.id()) ? 0 : recipe.bonusPercent();
            Estimate estimate = estimate(recipe, estimates, bonus, costs.get(recipe.result()),
                    minimumNominal.get(recipe.result()), overrides);
            Estimate old = estimates.get(recipe.result());
            if (estimate != null && (old == null || estimate.cents().compareTo(old.cents()) < 0)) {
                estimates.put(recipe.result(), estimate);
                return true;
            }
            return false;
        };
        index.run(affected, false, itemCount, update);
        // Keep the automatic base as a fallback when a configured route cannot be resolved.
        boolean fallback = false;
        for (String item : index.configuredResults) {
            if ((affected != null && !affected.contains(item)) || estimates.containsKey(item) || !basePrices.containsKey(item)) continue;
            estimates.put(item, new Estimate(limit(BigDecimal.valueOf(basePrices.get(item)), costs.get(item)), item, Set.of(item)));
            fallback = true;
        }
        if (fallback) index.run(affected, false, itemCount, update);
        return estimates;
    }

    private static Estimate estimate(Recipe recipe, Map<String, Estimate> estimates, int bonus, BigDecimal cap,
                                     BigDecimal minimum, Map<String, OverridePrice> overrides) {
        BigDecimal total = BigDecimal.ZERO;
        var path = new HashSet<String>();
        path.add(recipe.result());
        for (Ingredient ingredient : recipe.ingredients()) {
            Estimate cheapest = null;
            for (String item : ingredient.items()) {
                Estimate candidate = estimates.get(item);
                if (candidate != null && !candidate.path().contains(recipe.result())
                        && (cheapest == null || candidate.cents().compareTo(cheapest.cents()) < 0)) {
                    cheapest = candidate;
                }
            }
            if (cheapest == null) {
                return null;
            }
            total = total.add(cheapest.cents().multiply(BigDecimal.valueOf(ingredient.count())));
            path.addAll(cheapest.path());
        }
        BigDecimal unitCost = withFuel(recipe, total, item -> {
            Estimate value = estimates.get(item);
            return value == null ? null : value.cents();
        });
        if (unitCost == null) return null;
        for (var wear : recipe.toolWear().entrySet()) {
            var value = estimates.get(wear.getKey());
            if (value == null || value.path().contains(recipe.result())) return null;
            var override = overrides.get(wear.getKey());
            BigDecimal purchase = override != null && override.buy() != null
                    ? BigDecimal.valueOf(override.buy()) : value.cents().multiply(PURCHASE_MULTIPLIER);
            unitCost = unitCost.add(purchase.multiply(wear.getValue())
                    .divide(BigDecimal.valueOf(recipe.count()), PRECISION));
            path.addAll(value.path());
        }
        for (var byproduct : recipe.byproducts().entrySet()) {
            var value = estimates.get(byproduct.getKey());
            if (value == null || value.path().contains(recipe.result())) return null;
            unitCost = unitCost.subtract(value.cents().multiply(byproduct.getValue())
                    .divide(BigDecimal.valueOf(recipe.count()), PRECISION));
            path.addAll(value.path());
        }
        unitCost = unitCost.max(BigDecimal.ZERO);
        BigDecimal adjusted = unitCost.multiply(BigDecimal.valueOf(100L + bonus, 2));
        if (minimum != null) {
            adjusted = adjusted.max(minimum);
        }
        return new Estimate(limit(adjusted, cap), recipe.id(), Set.copyOf(path));
    }

    private static BigDecimal limit(BigDecimal amount, BigDecimal cap) {
        return cap == null ? amount : amount.min(cap);
    }

    static Set<String> reversibleRecipes(List<Recipe> recipes) {
        var conversions = new HashMap<Conversion, List<String>>();
        for (Recipe recipe : recipes) {
            long inputCount = recipe.ingredients().stream().mapToLong(Ingredient::count).sum();
            for (String input : recipe.ingredients().getFirst().items()) {
                if (!input.equals(recipe.result())
                        && recipe.ingredients().stream().allMatch(ingredient -> ingredient.items().contains(input))) {
                    var conversion = Conversion.normalized(input, recipe.result(), inputCount, recipe.count());
                    conversions.computeIfAbsent(conversion, unused -> new ArrayList<>()).add(recipe.id());
                }
            }
        }
        var reversible = new HashSet<String>();
        conversions.forEach((conversion, ids) -> {
            if (conversions.containsKey(conversion.reverse())) {
                reversible.addAll(ids);
            }
        });
        return reversible;
    }

    private static Map<String, BigDecimal> acquisitionCosts(Map<String, Long> purchasePrices,
                                                            RecipeIndex index, int itemCount, Set<String> affected,
                                                            Map<String, BigDecimal> previous) {
        var costs = new TreeMap<String, BigDecimal>();
        purchasePrices.forEach((item, price) -> costs.put(item, affected != null && !affected.contains(item)
                && previous.containsKey(item) ? previous.get(item) : BigDecimal.valueOf(price)));
        while (true) {
            boolean pending = index.run(affected, true, itemCount, recipe -> {
                if (!purchasePrices.containsKey(recipe.result())) return false;
                BigDecimal candidate = acquisitionCost(recipe, costs);
                if (improves(candidate, costs.get(recipe.result()))) {
                    costs.put(recipe.result(), candidate);
                    return true;
                }
                return false;
            });
            if (!pending) return costs;

            // If costs still fall after every simple path has been considered, a repeatable
            // conversion may keep reducing them. Disable payout for that output conservatively.
            var repeatable = new HashSet<String>();
            for (Recipe recipe : index.recipes) {
                if (!index.eligible(recipe, affected, true) || !purchasePrices.containsKey(recipe.result())) continue;
                if (improves(acquisitionCost(recipe, costs), costs.get(recipe.result()))) {
                    repeatable.add(recipe.result());
                }
            }
            if (repeatable.isEmpty()) {
                return costs;
            }
            repeatable.forEach(item -> costs.put(item, BigDecimal.ZERO));
        }
    }

    private static boolean improves(BigDecimal candidate, BigDecimal previous) {
        return candidate != null && (previous == null || candidate.compareTo(previous) < 0);
    }

    private static BigDecimal acquisitionCost(Recipe recipe, Map<String, BigDecimal> costs) {
        BigDecimal total = BigDecimal.ZERO;
        for (Ingredient ingredient : recipe.ingredients()) {
            BigDecimal cheapest = null;
            for (String item : ingredient.items()) {
                BigDecimal cost = costs.get(item);
                if (improves(cost, cheapest)) {
                    cheapest = cost;
                }
            }
            if (cheapest == null) {
                return null;
            }
            total = total.add(cheapest.multiply(BigDecimal.valueOf(ingredient.count())));
        }
        BigDecimal unitCost = withFuel(recipe, total, costs::get);
        if (unitCost == null) return null;
        // Ignore tool wear for the purchase-route ceiling. Credit byproducts at
        // their acquisition cost, which is at least their possible resale value.
        for (var byproduct : recipe.byproducts().entrySet()) {
            var cost = costs.get(byproduct.getKey());
            if (cost == null) return null;
            unitCost = unitCost.subtract(cost.multiply(byproduct.getValue())
                    .divide(BigDecimal.valueOf(recipe.count()), CONSERVATIVE_COST));
        }
        return unitCost.max(BigDecimal.ZERO);
    }

    private static BigDecimal withFuel(Recipe recipe, BigDecimal inputs, Function<String, BigDecimal> prices) {
        if (recipe.fuelUnits().isEmpty()) return inputs.divide(BigDecimal.valueOf(recipe.count()), CONSERVATIVE_COST);
        BigDecimal cheapest = null;
        for (var fuel : recipe.fuelUnits().entrySet()) {
            String remainder = recipe.fuelRemainders().get(fuel.getKey());
            BigDecimal returned = remainder == null ? null : prices.apply(remainder);
            BigDecimal credit = returned == null ? BigDecimal.ZERO : returned.multiply(fuel.getValue());
            BigDecimal numerator;
            BigDecimal output = BigDecimal.valueOf(recipe.count());
            if (fuel.getKey().equals(recipe.result())) {
                // Reserve part of the output to fuel the next batch.
                output = output.subtract(fuel.getValue());
                numerator = inputs.subtract(credit);
            } else {
                BigDecimal price = prices.apply(fuel.getKey());
                if (price == null) continue;
                numerator = inputs.add(price.multiply(fuel.getValue())).subtract(credit);
            }
            if (output.signum() <= 0) continue;
            BigDecimal candidate = numerator.max(BigDecimal.ZERO).divide(output, CONSERVATIVE_COST);
            if (cheapest == null || candidate.compareTo(cheapest) < 0) cheapest = candidate;
        }
        return cheapest;
    }

    public Quote quote(String item) {
        return quotes.get(item);
    }

    public List<String> items() {
        var ids = new ArrayList<>(quotes.keySet());
        ids.sort(String::compareTo);
        return List.copyOf(ids);
    }
}
