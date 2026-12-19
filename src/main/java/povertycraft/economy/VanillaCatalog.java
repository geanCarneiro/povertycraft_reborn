package povertycraft.economy;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import povertycraft.PovertyCraft;
import povertycraft.MarketPackets;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

public final class VanillaCatalog {
    private static final Set<String> COOKING = Set.of(
            "minecraft:smelting", "minecraft:blasting", "minecraft:smoking", "minecraft:campfire_cooking");

    private VanillaCatalog() {}

    public static List<MarketPackets.Offer> offers(PriceCatalog catalog, ResourceManager resources, RegistryAccess registries) {
        var offers = new ArrayList<MarketPackets.Offer>();
        for (String name : catalog.items()) {
            var id = Identifier.parse(name);
            if (!BuiltInRegistries.ITEM.containsKey(id)) continue;
            var item = BuiltInRegistries.ITEM.getValue(id);
            if (item == Items.POTION || item == Items.SPLASH_POTION || item == Items.LINGERING_POTION
                    || item == Items.ENCHANTED_BOOK || isFilledBucket(name)) continue;
            var quote = catalog.quote(name);
            offers.add(new MarketPackets.Offer(new ItemStack(item), quote.buy(), quote.sell()));
        }
        var book = catalog.quote("minecraft:book");
        var enchantments = registries.lookupOrThrow(Registries.ENCHANTMENT);
        if (book != null) {
            enchantments.listElements().sorted(java.util.Comparator.comparing(holder -> holder.key().identifier().toString())).forEach(holder -> {
                for (int level = 1; level <= holder.value().getMaxLevel(); level++) {
                    var stack = EnchantmentHelper.createBook(new EnchantmentInstance(holder, level));
                    long premium = enchantmentPremium(stack, catalog);
                    offers.add(new MarketPackets.Offer(stack, Math.addExact(book.buy(), markup(premium)),
                            Math.addExact(book.sell(), premium)));
                }
            });
        }
        addBucketOffers(offers, catalog, resources);
        addPotionOffers(offers, catalog, resources, registries);
        return organizeOffers(offers, resources);
    }

    private static final List<Map.Entry<TagKey<Item>, String>> ITEM_GROUPS = List.of(
            Map.entry(ItemTags.PICKAXES, "pickaxe"), Map.entry(ItemTags.AXES, "axe"),
            Map.entry(ItemTags.SHOVELS, "shovel"), Map.entry(ItemTags.HOES, "hoe"),
            Map.entry(ItemTags.SWORDS, "sword"), Map.entry(ItemTags.SPEARS, "spear"),
            Map.entry(ItemTags.HEAD_ARMOR, "helmet"), Map.entry(ItemTags.CHEST_ARMOR, "chestplate"),
            Map.entry(ItemTags.LEG_ARMOR, "leggings"), Map.entry(ItemTags.FOOT_ARMOR, "boots"),
            Map.entry(ItemTags.WOOL_STAIRS, "wool_stairs"), Map.entry(ItemTags.WOOL_SLABS, "wool_slab"),
            Map.entry(ItemTags.CONCRETE_STAIRS, "concrete_stairs"), Map.entry(ItemTags.CONCRETE_SLABS, "concrete_slab"),
            Map.entry(ItemTags.CHEST_BOATS, "chest_boat"), Map.entry(ItemTags.BOATS, "boat"),
            Map.entry(ItemTags.RAILS, "rail"), Map.entry(ItemTags.HANGING_SIGNS, "hanging_sign"),
            Map.entry(ItemTags.SIGNS, "sign"), Map.entry(ItemTags.PLANKS, "planks"),
            Map.entry(ItemTags.LEAVES, "leaves"), Map.entry(ItemTags.SAPLINGS, "sapling"),
            Map.entry(ItemTags.WOOL, "wool"), Map.entry(ItemTags.WOOL_CARPETS, "carpet"),
            Map.entry(ItemTags.BEDS, "bed"), Map.entry(ItemTags.BANNERS, "banner"),
            Map.entry(ItemTags.CANDLES, "candle"), Map.entry(ItemTags.SHULKER_BOXES, "shulker_box"),
            Map.entry(ItemTags.DYES, "dye"), Map.entry(ItemTags.SAND, "sand"));

    private static final List<Map.Entry<TagKey<net.minecraft.world.level.block.Block>, String>> BLOCK_GROUPS = List.of(
            Map.entry(BlockTags.STAIRS, "stairs"), Map.entry(BlockTags.SLABS, "slab"),
            Map.entry(BlockTags.WALLS, "wall"), Map.entry(BlockTags.FENCE_GATES, "fence_gate"),
            Map.entry(BlockTags.FENCES, "fence"), Map.entry(BlockTags.TRAPDOORS, "trapdoor"),
            Map.entry(BlockTags.DOORS, "door"), Map.entry(BlockTags.PRESSURE_PLATES, "pressure_plate"),
            Map.entry(BlockTags.BUTTONS, "button"));

    private static final Set<String> EQUIPMENT_GROUPS = Set.of("pickaxe", "axe", "shovel", "hoe", "sword", "spear",
            "helmet", "chestplate", "leggings", "boots", "horse_armor", "nautilus_armor");

    private static final Set<String> BODY_ARMOR_GROUPS = Set.of("horse_armor", "nautilus_armor");

    private static List<MarketPackets.Offer> organizeOffers(List<MarketPackets.Offer> offers, ResourceManager resources) {
        // Discover wood names from registered planks. Longest prefixes handle names such as dark_oak.
        var woods = new TreeMap<String, Set<String>>();
        for (var item : BuiltInRegistries.ITEM) {
            if (!item.builtInRegistryHolder().is(ItemTags.PLANKS)) continue;
            var id = BuiltInRegistries.ITEM.getKey(item);
            if (id.getPath().endsWith("_planks")) {
                woods.computeIfAbsent(id.getNamespace(), ignored -> new HashSet<>())
                        .add(id.getPath().substring(0, id.getPath().length() - "_planks".length()));
            }
        }
        var candidates = new HashMap<MarketPackets.Offer, String>();
        var members = new TreeMap<String, Set<String>>();
        for (var offer : offers) {
            String group = visualGroup(offer, woods);
            candidates.put(offer, group);
            members.computeIfAbsent(group, ignored -> new HashSet<>()).add(offer.item().toString());
        }
        var preferences = variantPreferences(resources);
        var equipment = new TreeMap<String, List<MarketPackets.Offer>>();
        for (var offer : offers) {
            String group = candidates.get(offer);
            if (EQUIPMENT_GROUPS.contains(group)) equipment.computeIfAbsent(group, ignored -> new ArrayList<>()).add(offer);
        }
        var ranks = new HashMap<Identifier, Integer>();
        for (var entry : equipment.entrySet()) {
            var group = entry.getValue();
            var preferred = preferences.getOrDefault(entry.getKey(), List.of());
            boolean bodyArmor = BODY_ARMOR_GROUPS.contains(entry.getKey());
            var capabilities = new HashMap<Identifier, Integer>();
            for (var offer : group) {
                if (!offer.stack().has(DataComponents.TOOL)) continue;
                int count = 0;
                for (var block : BuiltInRegistries.BLOCK) {
                    var state = block.defaultBlockState();
                    if (state.requiresCorrectToolForDrops() && offer.stack().isCorrectToolForDrops(state)) count++;
                }
                capabilities.put(offer.item(), count);
            }
            group.sort(Comparator.comparingInt((MarketPackets.Offer o) -> {
                        int index = preferred.indexOf(o.item().toString());
                        return index < 0 ? Integer.MAX_VALUE : index;
                    }).thenComparingInt(o -> capabilities.getOrDefault(o.item(), 0))
                    .thenComparingDouble(o -> bodyArmor ? bodyProtection(o.stack(), Attributes.ARMOR) : 0)
                    .thenComparingDouble(o -> bodyArmor ? bodyProtection(o.stack(), Attributes.ARMOR_TOUGHNESS) : 0)
                    .thenComparingDouble(o -> bodyArmor ? bodyProtection(o.stack(), Attributes.KNOCKBACK_RESISTANCE) : 0)
                    .thenComparingInt(o -> o.stack().getMaxDamage()).thenComparing(o -> o.item().toString()));
            for (int i = 0; i < group.size(); i++) ranks.put(group.get(i).item(), i);
        }
        for (var offer : offers) {
            String group = candidates.get(offer);
            if (EQUIPMENT_GROUPS.contains(group)) continue;
            int index = preferences.getOrDefault(group, List.of()).indexOf(offer.item().toString());
            if (index >= 0) ranks.put(offer.item(), index);
        }
        return offers.stream().map(offer -> {
            String group = candidates.get(offer);
            if (members.get(group).size() < 2) return offer;
            String key = group.replace(':', '/');
            return new MarketPackets.Offer(offer.stack(), offer.cost(), offer.resale(), "povertycraft:" + key,
                    "povertycraft.family." + key, ranks.getOrDefault(offer.item(), -1));
        }).toList();
    }

    private static Map<String, List<String>> variantPreferences(ResourceManager resources) {
        var resource = resources.getResource(PovertyCraft.id("shop_variant_order.json"));
        if (resource.isEmpty()) return Map.of();
        try (var reader = resource.get().openAsReader()) {
            var root = JsonParser.parseReader(reader).getAsJsonObject();
            var preferences = new TreeMap<String, List<String>>();
            for (var entry : root.entrySet()) {
                var ids = new ArrayList<String>();
                for (var value : entry.getValue().getAsJsonArray()) {
                    String id = Identifier.parse(value.getAsString()).toString();
                    if (!ids.contains(id)) ids.add(id);
                }
                preferences.put(entry.getKey(), List.copyOf(ids));
            }
            return preferences;
        } catch (IOException | RuntimeException exception) {
            PovertyCraft.LOGGER.warn("Ignoring invalid shop variant order", exception);
            return Map.of();
        }
    }

    private static String visualGroup(MarketPackets.Offer offer, Map<String, Set<String>> woods) {
        var stack = offer.stack();
        var id = offer.item();
        String path = id.getPath();
        String bodyGroup = bodyArmorGroup(stack);
        if (bodyGroup != null) return bodyGroup;
        for (var entry : ITEM_GROUPS) if (stack.is(entry.getKey())) return entry.getValue();
        if (stack.is(Items.BUCKET) || isFilledBucket(id.toString())) return "bucket";
        if (stack.is(Items.POTION) || stack.is(Items.SPLASH_POTION) || stack.is(Items.LINGERING_POTION)) return "potion";
        if (path.equals("minecart") || path.endsWith("_minecart")) return "minecart";

        // Copper state and waxing are presentation variants. Prices remain governed by ItemFamilies.
        String copper = path.startsWith("waxed_") ? path.substring(6) : path;
        for (String state : List.of("exposed_", "weathered_", "oxidized_")) {
            if (copper.startsWith(state)) { copper = copper.substring(state.length()); break; }
        }
        if (copper.contains("copper") || copper.equals("lightning_rod")) {
            if (copper.equals("copper")) return "copper_block";
            if (copper.startsWith("cut_copper_")) return "copper_" + copper.substring("cut_copper_".length());
            if (copper.equals("copper_golem_statue")) return "copper_statue";
            return copper;
        }
        if (stack.getItem() instanceof BlockItem block) {
            var state = block.getBlock().defaultBlockState();
            for (var entry : BLOCK_GROUPS) if (state.is(entry.getKey())) return entry.getValue();
        }
        if (stack.is(ItemTags.LOGS)) {
            boolean stripped = path.startsWith("stripped_");
            boolean wood = path.endsWith("_wood") || path.endsWith("_hyphae");
            return (stripped ? "stripped_" : "") + (wood ? "wood" : "log");
        }
        // Recognize common suffixes with irregular material prefixes.
        for (var entry : List.of(Map.entry("_armor_trim_smithing_template", "trim"),
                Map.entry("_pottery_sherd", "sherd"), Map.entry("_banner_pattern", "banner_pattern"),
                Map.entry("_froglight", "froglight"), Map.entry("_coral_block", "coral_block"),
                Map.entry("_coral_fan", "coral_fan"), Map.entry("_coral", "coral"))) {
            if (path.endsWith(entry.getKey())) return (path.startsWith("dead_") ? "dead_" : "") + entry.getValue();
        }
        if (path.contains("red_sandstone")) return path.replace("red_sandstone", "sandstone");
        if (path.equals("mossy_stone_bricks") || path.equals("cracked_stone_bricks")
                || path.equals("chiseled_stone_bricks")) return "stone_bricks";
        String prefixPath = path.startsWith("stripped_") ? path.substring(9) : path;
        String wood = woods.getOrDefault(id.getNamespace(), Set.of()).stream()
                .filter(w -> prefixPath.startsWith(w + "_")).max(Comparator.comparingInt(String::length)).orElse("");
        String suffix = "";
        if (!wood.isEmpty()) suffix = prefixPath.substring(wood.length() + 1);
        if (suffix.isEmpty()) {
            for (var color : DyeColor.values()) {
                if (path.startsWith(color.getName() + "_")) {
                    suffix = path.substring(color.getName().length() + 1);
                    break;
                }
            }
        }
        if (suffix.isEmpty()) suffix = path;
        return id.getNamespace().equals("minecraft") ? suffix : id.getNamespace() + ":" + suffix;
    }

    private static String bodyArmorGroup(ItemStack stack) {
        var equippable = stack.get(DataComponents.EQUIPPABLE);
        if (equippable == null || equippable.slot() != EquipmentSlot.BODY || equippable.allowedEntities().isEmpty()) return null;
        var entities = equippable.allowedEntities().get();
        if (entities.size() == 0) return null;
        boolean horse = entities.stream().allMatch(entity -> entity.is(EntityTypeTags.CAN_WEAR_HORSE_ARMOR));
        boolean nautilus = entities.stream().allMatch(entity -> entity.is(EntityTypeTags.CAN_WEAR_NAUTILUS_ARMOR));
        if (horse == nautilus) return null;
        return horse ? "horse_armor" : "nautilus_armor";
    }

    private static double bodyProtection(ItemStack stack, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute) {
        return stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY)
                .compute(attribute, 0, EquipmentSlot.BODY);
    }

    public static boolean isFilledBucket(String id) {
        return id.endsWith("_bucket") && !id.equals("minecraft:bucket");
    }

    private static long markup(long cents) {
        return BigDecimal.valueOf(cents).multiply(new BigDecimal("1.25"))
                .setScale(0, RoundingMode.CEILING).longValueExact();
    }

    public static long enchantmentPremium(ItemStack stack, PriceCatalog catalog) {
        var applied = stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        var stored = stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY);
        var lapis = catalog.quote("minecraft:lapis_lazuli");
        long lapisPrice = lapis == null ? 0 : lapis.sell();
        long total = 0;
        for (var enchantments : List.of(applied, stored)) {
            for (var holder : enchantments.keySet()) {
                int level = Math.clamp(enchantments.getLevel(holder), 1, holder.value().getMaxLevel());
                // Minimum enchanting power provides a deterministic reference for
                // the unknown table slot used to obtain this enchantment.
                int power = Math.clamp(holder.value().getMinCost(level), 1, 1000);
                int spentLevels = Math.clamp((power + 9) / 10, 1, 3);
                long xp = experienceAtLevel(power) - experienceAtLevel(Math.max(0, power - spentLevels));
                total = Math.addExact(total, Math.addExact(Math.multiplyExact(lapisPrice, spentLevels), xp));
            }
        }
        return total;
    }

    private static long experienceAtLevel(int level) {
        long l = level;
        if (level <= 16) return l * l + 6 * l;
        if (level <= 31) return (5 * l * l - 81 * l + 720) / 2;
        return (9 * l * l - 325 * l + 4440) / 2;
    }

    private static void addBucketOffers(List<MarketPackets.Offer> offers, PriceCatalog catalog, ResourceManager resources) {
        var bucket = catalog.quote("minecraft:bucket");
        if (bucket == null) return;
        var content = new TreeMap<String, Long>();
        try (var reader = resources.getResourceOrThrow(PovertyCraft.id("recipe_balance.json")).openAsReader()) {
            var values = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("bucket_content_cents");
            values.entrySet().forEach(entry -> content.put(entry.getKey(), entry.getValue().getAsLong()));
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load bucket values", exception);
        }
        var fish = Map.of("cod_bucket", "cod", "salmon_bucket", "salmon", "pufferfish_bucket", "pufferfish",
                "tropical_fish_bucket", "tropical_fish");
        fish.forEach((name, fishId) -> {
            var quote = catalog.quote("minecraft:" + fishId);
            if (quote != null) content.put(name, quote.sell());
        });
        content.forEach((name, value) -> {
            var id = Identifier.withDefaultNamespace(name);
            if (value < 0 || !BuiltInRegistries.ITEM.containsKey(id)) return;
            long resale = name.equals("water_bucket") || name.equals("milk_bucket") ? bucket.sell()
                    : Math.addExact(bucket.sell(), value);
            offers.add(new MarketPackets.Offer(new ItemStack(BuiltInRegistries.ITEM.getValue(id)),
                    Math.addExact(bucket.buy(), markup(value)), resale));
        });
    }

    private static void addPotionOffers(List<MarketPackets.Offer> offers, PriceCatalog catalog,
                                        ResourceManager resources, RegistryAccess registries) {
        var bottle = catalog.quote("minecraft:glass_bottle");
        var blaze = catalog.quote("minecraft:blaze_powder");
        if (bottle == null || blaze == null) return;
        var costs = new TreeMap<String, BigDecimal>();
        costs.put("minecraft:potion|minecraft:water", BigDecimal.ZERO);
        var recipes = new ArrayList<JsonObject>();
        resources.listResources("recipe/brewing", id -> id.getPath().endsWith(".json"))
                .entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
                    try (var reader = entry.getValue().openAsReader()) {
                        var json = JsonParser.parseReader(reader).getAsJsonObject();
                        if (json.has("input") && json.has("output") && json.has("reagent")) recipes.add(json);
                    } catch (IOException | RuntimeException exception) {
                        PovertyCraft.LOGGER.warn("Skipping brewing recipe {}: {}", entry.getKey(), exception.getMessage());
                    }
                });
        var fuel = BigDecimal.valueOf(blaze.sell()).divide(BigDecimal.valueOf(60), java.math.MathContext.DECIMAL128);
        for (int pass = 0; pass < recipes.size(); pass++) {
            boolean changed = false;
            for (var recipe : recipes) {
                try {
                    var input = recipe.getAsJsonObject("input");
                    var output = recipe.getAsJsonObject("output");
                    String from = input.get("item").getAsString() + "|" + input.getAsJsonObject("potion_contents").get("potions").getAsString();
                    String to = output.get("id").getAsString() + "|" + output.getAsJsonObject("components")
                            .getAsJsonObject("minecraft:potion_contents").get("potion").getAsString();
                    String reagent = recipe.getAsJsonObject("reagent").get("item").getAsString();
                    var quote = catalog.quote(reagent);
                    var previous = costs.get(from);
                    if (quote == null || previous == null) continue;
                    var candidate = previous.add(BigDecimal.valueOf(quote.sell()).divide(BigDecimal.valueOf(3),
                            java.math.MathContext.DECIMAL128)).add(fuel);
                    if (!costs.containsKey(to) || candidate.compareTo(costs.get(to)) < 0) {
                        costs.put(to, candidate);
                        changed = true;
                    }
                } catch (RuntimeException exception) {
                    PovertyCraft.LOGGER.debug("Unsupported brewing recipe {}", recipe, exception);
                }
            }
            if (!changed) break;
        }
        var potions = registries.lookupOrThrow(Registries.POTION);
        costs.forEach((key, cost) -> {
            var parts = key.split("\\|");
            var itemId = Identifier.parse(parts[0]);
            var potionId = Identifier.parse(parts[1]);
            if (!BuiltInRegistries.ITEM.containsKey(itemId)) return;
            potions.get(net.minecraft.resources.ResourceKey.create(Registries.POTION, potionId)).ifPresent(potion -> {
                var stack = PotionContents.createItemStack(BuiltInRegistries.ITEM.getValue(itemId), potion);
                long sell = cost.setScale(0, RoundingMode.DOWN).longValueExact();
                long buy = cost.multiply(new BigDecimal("1.25")).setScale(0, RoundingMode.CEILING).longValueExact();
                offers.add(new MarketPackets.Offer(stack, Math.addExact(bottle.buy(), buy), Math.addExact(bottle.sell(), sell)));
            });
        });
    }

    private record RecipeBalance(int processingBonus, int utilityBonus, Set<String> categories, Set<String> items) {
        private RecipeBalance {
            if (processingBonus < 0 || utilityBonus < 0) {
                throw new IllegalArgumentException("Recipe bonuses must be nonnegative");
            }
        }

        private static RecipeBalance load(ResourceManager resources) throws IOException {
            try (var reader = resources.getResourceOrThrow(PovertyCraft.id("recipe_balance.json")).openAsReader()) {
                JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
                return new RecipeBalance(json.get("processing_bonus_percent").getAsInt(),
                        json.get("utility_bonus_percent").getAsInt(),
                        strings(json.getAsJsonArray("utility_categories")), strings(json.getAsJsonArray("utility_items")));
            }
        }

        private static Set<String> strings(JsonArray values) {
            return StreamSupport.stream(values.spliterator(), false)
                    .map(JsonElement::getAsString).collect(Collectors.toUnmodifiableSet());
        }

        int bonus(String item, String category) {
            return items.contains(item) || categories.contains(category) ? utilityBonus : processingBonus;
        }
    }

    public static PriceCatalog load(ResourceManager resources) {
        return load(resources, null);
    }

    public static PriceCatalog load(ResourceManager resources, Path rawCache) {
        var directory = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir()
                .resolve("povertycraft").resolve("compatibility");
        return load(resources, rawCache, directory);
    }

    public static PriceCatalog load(ResourceManager resources, Path rawCache, Path compatibilityDirectory) {
        long started = System.nanoTime();
        var compatibility = CompatibilityConfig.load(compatibilityDirectory);
        long configLoaded = System.nanoTime();
        RecipeBalance balance;
        try {
            balance = RecipeBalance.load(resources);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load PovertyCraft pricing rules", exception);
        }
        var recipes = new ArrayList<PriceCatalog.Recipe>();
        var fuelTicks = new TreeMap<String, BigDecimal>();
        var fuelRemainders = new TreeMap<String, String>();
        for (var item : BuiltInRegistries.ITEM) {
            var fuel = new ItemStack(item).get(DataComponents.COOKING_FUEL);
            if (fuel == null) continue;
            String id = BuiltInRegistries.ITEM.getKey(item).toString();
            double burn = providerValue(fuel.burnTime(), resources);
            double speed = providerValue(fuel.speedMultiplier(), resources);
            if (burn <= 0 || speed <= 0) continue;
            fuelTicks.put(id, BigDecimal.valueOf(burn).multiply(BigDecimal.valueOf(speed)));
            var remainder = item.getCraftingRemainder();
            if (remainder != null) fuelRemainders.put(id, BuiltInRegistries.ITEM.getKey(remainder.item().value()).toString());
        }
        var files = resources.listResources("recipe", id -> id.getPath().endsWith(".json"));
        for (var file : files.entrySet()) {
            try (var reader = file.getValue().openAsReader()) {
                var recipe = parse(file.getKey().toString(), JsonParser.parseReader(reader).getAsJsonObject(), balance,
                        fuelTicks, fuelRemainders);
                if (recipe != null) {
                    recipes.add(recipe);
                }
            } catch (IOException | RuntimeException exception) {
                PovertyCraft.LOGGER.warn("Skipping unsupported price recipe {}: {}", file.getKey(), exception.getMessage());
            }
        }
        // Weathering transforms copper without consuming another item.
        for (var block : BuiltInRegistries.BLOCK) {
            var next = net.minecraft.world.level.block.WeatheringCopper.getNext(block);
            if (next.isEmpty()) continue;
            var input = BuiltInRegistries.ITEM.getKey(block.asItem());
            var output = BuiltInRegistries.ITEM.getKey(next.get().asItem());
            if (input.equals(Identifier.withDefaultNamespace("air")) || output.equals(Identifier.withDefaultNamespace("air"))) continue;
            recipes.add(new PriceCatalog.Recipe("povertycraft:weathering/" + input.getNamespace() + "/" + input.getPath(),
                    output.toString(), 1, List.of(new PriceCatalog.Ingredient(List.of(input.toString()), 1)), 0, true));
        }
        // Concrete powder hardens in water. The water is reusable.
        for (var block : BuiltInRegistries.BLOCK) {
            if (!(block instanceof net.minecraft.world.level.block.ConcretePowderBlock)) continue;
            var id = BuiltInRegistries.BLOCK.getKey(block);
            if (!id.getPath().endsWith("_concrete_powder")) continue;
            var solid = id.withPath(id.getPath().substring(0, id.getPath().length() - "_powder".length()));
            if (!BuiltInRegistries.BLOCK.containsKey(solid)) continue;
            String input = BuiltInRegistries.ITEM.getKey(block.asItem()).toString();
            String output = BuiltInRegistries.ITEM.getKey(BuiltInRegistries.BLOCK.getValue(solid).asItem()).toString();
            if (input.equals("minecraft:air") || output.equals("minecraft:air")) continue;
            recipes.add(new PriceCatalog.Recipe("povertycraft:water/" + id.getNamespace() + "/" + id.getPath(),
                    output, 1, List.of(new PriceCatalog.Ingredient(List.of(input), 1)),
                    balance.bonus(output, "blocks"), true));
        }
        var budgetedInteractions = new ArrayList<PriceCatalog.Recipe>();
        addInteractionRecipes(resources, balance, recipes, budgetedInteractions);
        var results = recipes.stream().map(PriceCatalog.Recipe::result).collect(Collectors.toUnmodifiableSet());
        var families = ItemFamilies.load(resources);
        var rawPrices = RawPriceCache.load(resources, rawCache, results);
        long rawLoaded = System.nanoTime();
        var basePrices = new TreeMap<String, Long>();
        rawPrices.forEach((item, price) -> basePrices.merge(families.priceKey(item), price, Math::min));
        var overrides = compatibility.normalizedPrices(families);
        for (var recipe : budgetedInteractions) {
            String input = families.priceKey(recipe.ingredients().getFirst().items().getFirst());
            Long inputPrice = overrides.containsKey(input) ? overrides.get(input).sell() : basePrices.get(input);
            if (inputPrice == null || recipe.byproducts().isEmpty()) continue;
            // Keep the total byproduct value within the existing processing bonus.
            // This prevents seeds priced from the pumpkin from consuming its entire value.
            BigDecimal quantity = recipe.byproducts().values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal budget = BigDecimal.valueOf(inputPrice).multiply(BigDecimal.valueOf(recipe.bonusPercent()))
                    .divide(BigDecimal.valueOf(100L + recipe.bonusPercent()), java.math.MathContext.DECIMAL128);
            long ceiling = Math.max(1, budget.divide(quantity, 0, RoundingMode.DOWN).longValueExact());
            recipe.byproducts().keySet().forEach(item -> basePrices.merge(families.priceKey(item), ceiling, Math::min));
        }
        var targets = new TreeMap<String, Long>();
        var targetReferences = new TreeMap<>(rawPrices);
        overrides.forEach((item, price) -> targetReferences.put(item, price.sell()));
        toolPurchaseTargets(targetReferences).forEach((item, price) -> targets.merge(families.priceKey(item), price, Math::max));
        addConfiguredTransformations(resources, balance, compatibility.transformations(), recipes);
        long prepared = System.nanoTime();
        var derivedCache = rawCache == null ? null : rawCache.resolveSibling("derived_prices.json");
        PriceCatalog catalog = DerivedPriceCache.load(derivedCache, basePrices, families.normalize(recipes), targets, overrides)
                .withAliases(families.priceKeys());
        long derived = System.nanoTime();
        overrides.forEach((item, price) -> {
            var quote = catalog.quote(item);
            if (quote != null && quote.sell() < price.sell()) {
                PovertyCraft.LOGGER.warn("Configured resale for {} was limited to {} cents by a known purchase route", item, quote.sell());
            }
        });
        PovertyCraft.LOGGER.info("Catalog timing: config {} ms, recipes/raw {} ms, preparation {} ms, derived {} ms, configured-price validation {} ms",
                (configLoaded - started) / 1_000_000, (rawLoaded - configLoaded) / 1_000_000,
                (prepared - rawLoaded) / 1_000_000, (derived - prepared) / 1_000_000,
                (System.nanoTime() - derived) / 1_000_000);
        long limited = catalog.items().stream().filter(item -> catalog.quote(item).limitedByPurchaseCost()).count();
        PovertyCraft.LOGGER.info("PovertyCraft catalog: {} items priced from {} natural values and {} recipes ({} resale limits applied)",
                catalog.items().size(), basePrices.size(), recipes.size(), limited);
        return catalog;
    }

    private static void addConfiguredTransformations(ResourceManager resources, RecipeBalance balance,
            List<CompatibilityConfig.Transformation> transformations, List<PriceCatalog.Recipe> recipes) {
        LootYield loot = null;
        for (var transformation : transformations) {
            try {
                var byproducts = new TreeMap<String, BigDecimal>();
                for (var item : transformation.byproducts()) {
                    byproducts.merge(item.item(), BigDecimal.valueOf(item.count()), BigDecimal::add);
                }
                if (transformation.lootTable() != null) {
                    if (loot == null) loot = new LootYield(VanillaYield.documents(resources, "loot_table"));
                    var drops = loot.drops(Identifier.parse(transformation.lootTable()),
                            LootYield.Tool.valueOf(transformation.lootTool()), null);
                    if (drops.isEmpty()) throw new IllegalArgumentException("Missing or unsupported loot table");
                    drops.forEach((item, count) -> {
                        if (count > 0 && Double.isFinite(count) && BuiltInRegistries.ITEM.containsKey(Identifier.parse(item))) {
                            byproducts.put(item, BigDecimal.valueOf(count));
                        }
                    });
                }
                var wear = new TreeMap<String, BigDecimal>();
                if (transformation.tool() != null) {
                    var tool = transformation.tool();
                    int max = new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(tool.item()))).getMaxDamage();
                    if (max < tool.damage()) throw new IllegalArgumentException("Tool has insufficient durability");
                    wear.put(tool.item(), BigDecimal.valueOf(tool.damage()).divide(BigDecimal.valueOf(max), java.math.MathContext.DECIMAL128));
                }
                var input = transformation.input();
                var output = transformation.output();
                if (byproducts.containsKey(output.item())) throw new IllegalArgumentException("Output is also a byproduct");
                recipes.add(new PriceCatalog.Recipe("povertycraft:compat/" + transformation.id().replace(':', '/'),
                        output.item(), output.count(), List.of(new PriceCatalog.Ingredient(List.of(input.item()), input.count())),
                        balance.processingBonus(), true, Map.of(), Map.of(), byproducts, wear));
            } catch (RuntimeException exception) {
                PovertyCraft.LOGGER.warn("Ignoring compatibility transformation {}: {}", transformation.id(), exception.getMessage());
            }
        }
    }

    private static void addInteractionRecipes(ResourceManager resources, RecipeBalance balance,
                                              List<PriceCatalog.Recipe> recipes, List<PriceCatalog.Recipe> budgeted) {
        var rules = VanillaYield.documents(resources, "market_transformations");
        if (rules.isEmpty()) return;
        var loot = new LootYield(VanillaYield.documents(resources, "loot_table"));
        for (var entry : rules.entrySet()) {
            try {
                var rule = entry.getValue();
                String input = Identifier.parse(rule.get("input").getAsString()).toString();
                String output = Identifier.parse(rule.get("output").getAsString()).toString();
                var tool = Identifier.parse(rule.get("tool").getAsString());
                var table = Identifier.parse(rule.get("loot_table").getAsString());
                int damage = rule.get("damage").getAsInt();
                if (!BuiltInRegistries.ITEM.containsKey(Identifier.parse(input))
                        || !BuiltInRegistries.ITEM.containsKey(Identifier.parse(output))
                        || !BuiltInRegistries.ITEM.containsKey(tool) || input.equals(output)) {
                    throw new IllegalArgumentException("Unknown or identical interaction items");
                }
                int durability = new ItemStack(BuiltInRegistries.ITEM.getValue(tool)).getMaxDamage();
                if (damage <= 0 || durability < damage) throw new IllegalArgumentException("Invalid tool wear");
                var byproducts = new TreeMap<String, BigDecimal>();
                var lootTool = rule.has("loot_tool") ? LootYield.Tool.valueOf(rule.get("loot_tool").getAsString()) : LootYield.Tool.NORMAL;
                loot.drops(table, lootTool, null).forEach((item, count) -> {
                    if (count > 0 && Double.isFinite(count) && BuiltInRegistries.ITEM.containsKey(Identifier.parse(item))) {
                        byproducts.put(item, BigDecimal.valueOf(count));
                    }
                });
                if (byproducts.isEmpty() || byproducts.containsKey(output)) throw new IllegalArgumentException("Invalid interaction drops");
                var wear = BigDecimal.valueOf(damage).divide(BigDecimal.valueOf(durability), java.math.MathContext.DECIMAL128);
                var recipe = new PriceCatalog.Recipe("povertycraft:interaction/" + entry.getKey().getNamespace() + "/" + entry.getKey().getPath(),
                        output, 1, List.of(new PriceCatalog.Ingredient(List.of(input), 1)), balance.processingBonus(), true,
                        Map.of(), Map.of(), byproducts, Map.of(tool.toString(), wear));
                recipes.add(recipe);
                if (rule.has("cap_byproducts") && rule.get("cap_byproducts").getAsBoolean()) budgeted.add(recipe);
            } catch (RuntimeException exception) {
                PovertyCraft.LOGGER.warn("Skipping unsupported market transformation {}: {}", entry.getKey(), exception.getMessage());
            }
        }
    }

    private static double providerValue(Object provider, ResourceManager resources) {
        if (provider instanceof net.minecraft.world.level.storage.loot.providers.number.ints.ResolvableInt.Constant constant) return constant.value();
        if (provider instanceof net.minecraft.world.level.storage.loot.providers.number.floats.ResolvableFloat.Constant constant) return constant.value();
        try {
            if (provider instanceof net.minecraft.world.level.storage.loot.providers.number.ints.ResolvableInt.Reference ref)
                return providerValue(ref.key().identifier(), "context_int_provider", resources, 0);
            if (provider instanceof net.minecraft.world.level.storage.loot.providers.number.floats.ResolvableFloat.Reference ref)
                return providerValue(ref.key().identifier(), "context_float_provider", resources, 0);
        } catch (IOException | RuntimeException exception) {
            PovertyCraft.LOGGER.debug("Unsupported fuel provider {}", provider, exception);
        }
        return 0;
    }

    private static double providerValue(Identifier id, String directory, ResourceManager resources, int depth) throws IOException {
        if (depth > 12) throw new IllegalArgumentException("Recursive fuel provider");
        var path = id.withPath(directory + "/" + id.getPath() + ".json");
        try (var reader = resources.getResourceOrThrow(path).openAsReader()) {
            return providerValue(JsonParser.parseReader(reader), directory, resources, depth + 1);
        }
    }

    private static double providerValue(JsonElement value, String directory, ResourceManager resources, int depth) throws IOException {
        if (value.isJsonPrimitive()) {
            return value.getAsJsonPrimitive().isNumber() ? value.getAsDouble()
                    : providerValue(Identifier.parse(value.getAsString()), directory, resources, depth + 1);
        }
        var object = value.getAsJsonObject();
        return switch (object.get("type").getAsString()) {
            case "minecraft:div" -> providerValue(object.get("left"), directory, resources, depth + 1)
                    / providerValue(object.get("right"), directory, resources, depth + 1);
            // Fast cooking doubles both speed and fuel consumption in vanilla.
            case "minecraft:conditional" -> {
                if (!object.get("condition").getAsString().equals("minecraft:block/fast_cooking"))
                    throw new IllegalArgumentException("Unknown fuel condition");
                yield providerValue(object.get("on_false"), directory, resources, depth + 1);
            }
            default -> throw new IllegalArgumentException("Unknown fuel provider " + object.get("type"));
        };
    }

    private static BigDecimal pickaxeRevenuePerUse(long coal, Map<String, Long> basePrices) {
        long cobblestone = basePrices.getOrDefault("minecraft:cobblestone", coal);
        int terrain = VanillaYield.COMMON_TERRAIN_MULTIPLE;
        return BigDecimal.valueOf(coal).add(BigDecimal.valueOf(cobblestone).multiply(BigDecimal.valueOf(terrain)))
                .divide(BigDecimal.valueOf(1L + terrain), 10, RoundingMode.HALF_EVEN);
    }

    private static Map<String, Long> toolPurchaseTargets(Map<String, Long> basePrices) {
        Long coal = basePrices.get("minecraft:coal");
        if (coal == null || coal <= 0) {
            return Map.of();
        }
        var targets = new TreeMap<String, Long>();
        // The same durability-based target applies to every harvesting tool kind.
        for (String kind : List.of("pickaxe", "axe", "shovel", "hoe")) {
            for (String material : List.of("wooden", "stone", "copper", "iron", "diamond", "netherite")) {
                var id = Identifier.withDefaultNamespace(material + "_" + kind);
                if (!BuiltInRegistries.ITEM.containsKey(id)) {
                    continue;
                }
                int durability = new ItemStack(BuiltInRegistries.ITEM.getValue(id)).getMaxDamage();
                // A pickaxe digs mostly common terrain, so its revenue per use mixes coal and cobblestone
                // in the ratio of the supply estimate. Stone alone never pays for it, ores can.
                BigDecimal perUse = "pickaxe".equals(kind) ? pickaxeRevenuePerUse(coal, basePrices) : BigDecimal.valueOf(coal);
                long target = perUse.multiply(BigDecimal.valueOf(durability))
                        .divide(new BigDecimal("1.10"), 0, RoundingMode.DOWN).longValueExact();
                targets.put(id.toString(), target);
            }
            // Gold has the same mining level as wood. Keep its ingredient-based
            // price at least as high as the wooden tool, so cheap gold cannot
            // bypass the initial progression or finance itself with stone.
            var goldId = Identifier.withDefaultNamespace("golden_" + kind);
            Long woodTarget = targets.get("minecraft:wooden_" + kind);
            if (woodTarget != null && BuiltInRegistries.ITEM.containsKey(goldId)) {
                int goldDurability = new ItemStack(BuiltInRegistries.ITEM.getValue(goldId)).getMaxDamage();
                long stoneRevenue = Math.multiplyExact((long) goldDurability, basePrices.getOrDefault("minecraft:cobblestone", 0L));
                targets.put(goldId.toString(), Math.max(woodTarget, Math.addExact(stoneRevenue, 1)));
            }
        }
        return targets;
    }

    private static PriceCatalog.Recipe parse(String id, JsonObject recipe, RecipeBalance balance,
                                             Map<String, BigDecimal> fuelTicks, Map<String, String> fuelRemainders) {
        String type = recipe.get("type").getAsString();
        boolean playable = false;
        String category = recipe.has("category") ? recipe.get("category").getAsString() : "";
        List<JsonElement> inputs = new ArrayList<>();
        if (type.equals("minecraft:crafting_shaped")) {
            JsonObject key = recipe.getAsJsonObject("key");
            for (JsonElement row : recipe.getAsJsonArray("pattern")) {
                for (char symbol : row.getAsString().toCharArray()) {
                    if (symbol != ' ') {
                        inputs.add(key.get(String.valueOf(symbol)));
                    }
                }
            }
        } else if (type.equals("minecraft:crafting_shapeless")) {
            recipe.getAsJsonArray("ingredients").forEach(inputs::add);
        } else if (type.equals("minecraft:crafting_transmute")) {
            inputs.add(recipe.get("input"));
            inputs.add(recipe.get("material"));
        } else if (type.equals("minecraft:stonecutting") || COOKING.contains(type)) {
            playable = true;
            inputs.add(recipe.get("ingredient"));
        } else if (type.equals("minecraft:smithing_transform")) {
            playable = true;
            category = "equipment";
            inputs.add(recipe.get("template"));
            inputs.add(recipe.get("base"));
            inputs.add(recipe.get("addition"));
        } else {
            return null;
        }

        JsonElement output = recipe.get("result");
        // Some recipes copy components from an input and have no fixed result ID.
        if (output == null || (output.isJsonObject() && !output.getAsJsonObject().has("id"))) return null;
        String itemId = output.isJsonPrimitive() ? output.getAsString() : output.getAsJsonObject().get("id").getAsString();
        int count = output.isJsonObject() && output.getAsJsonObject().has("count")
                ? output.getAsJsonObject().get("count").getAsInt() : 1;
        var result = Identifier.parse(itemId);
        if (!BuiltInRegistries.ITEM.containsKey(result)) {
            return null;
        }
        var ingredients = new ArrayList<PriceCatalog.Ingredient>();
        for (JsonElement input : inputs) {
            List<String> items = alternatives(input);
            if (items.isEmpty()) {
                return null;
            }
            ingredients.add(new PriceCatalog.Ingredient(items, 1));
        }
        // Price only the net output of recipes that consume and duplicate an item.
        for (int i = ingredients.size() - 1; i >= 0 && count > 1; i--) {
            var ingredient = ingredients.get(i);
            if (ingredient.items().equals(List.of(result.toString()))) {
                ingredients.remove(i);
                count -= ingredient.count();
            }
        }
        if (ingredients.isEmpty() || count < 1) return null;
        var fuelUnits = new TreeMap<String, BigDecimal>();
        if (COOKING.contains(type) && !type.equals("minecraft:campfire_cooking")) {
            int time = recipe.has("cookingtime") ? recipe.get("cookingtime").getAsInt() : 200;
            fuelTicks.forEach((fuel, ticks) -> fuelUnits.put(fuel, BigDecimal.valueOf(time)
                    .divide(ticks, java.math.MathContext.DECIMAL128)));
        }
        return new PriceCatalog.Recipe(id, result.toString(), count, ingredients,
                balance.bonus(result.toString(), category), playable, fuelUnits, fuelUnits.isEmpty() ? Map.of() : fuelRemainders);
    }

    private static List<String> alternatives(JsonElement input) {
        if (input == null) {
            return List.of();
        }
        if (input instanceof JsonArray array) {
            var items = new ArrayList<String>();
            array.forEach(entry -> items.addAll(alternatives(entry)));
            return items;
        }
        if (!input.isJsonPrimitive()) {
            return List.of();
        }
        String value = input.getAsString();
        if (!value.startsWith("#")) {
            Identifier id = Identifier.parse(value);
            return BuiltInRegistries.ITEM.containsKey(id)
                    ? List.of(id.toString()) : List.of();
        }
        var tag = TagKey.create(Registries.ITEM, Identifier.parse(value.substring(1)));
        return BuiltInRegistries.ITEM.get(tag).stream().flatMap(entries -> entries.stream())
                .map(entry -> BuiltInRegistries.ITEM.getKey(entry.value()))
                .map(Identifier::toString).toList();
    }
}
