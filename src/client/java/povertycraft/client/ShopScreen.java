package povertycraft.client;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import povertycraft.MarketPackets;
import povertycraft.PovertyCraft;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class ShopScreen extends Screen {
    private static final String ALL = "*", OTHER = "~", MINECRAFT = "minecraft";
    private static Map<CreativeModeTab, Collection<ItemStack>> cachedTabContents = Map.of();
    private static Map<List<?>, Set<String>> cachedByStack = Map.of();
    private static Map<String, Set<String>> cachedByItem = Map.of();
    private static final int TEXT = 0xFF353535, MUTED = 0xFF555555, PRICE = 0xFF62460F;
    private static final int EDGE = 0xFF373737, LIGHT = 0xFFF1F1F1, PANEL = 0xFFC6C6C6, SHADE = 0xFF737373;
    private final List<MarketPackets.Offer> offers;
    private final List<List<MarketPackets.Offer>> sortedGroups;
    private final List<OfferButton> rows = new ArrayList<>();
    private final List<FilterButton> originButtons = new ArrayList<>(), categoryButtons = new ArrayList<>();
    private final Map<String, String> originNames = new HashMap<>(), categoryNames = new HashMap<>(), categoryOwners = new HashMap<>();
    private final Map<String, ItemStack> originIcons = new HashMap<>(), categoryIcons = new HashMap<>();
    private final Map<MarketPackets.Offer, Set<String>> offerCategories = new HashMap<>();
    private List<String> origins = List.of(), categories = List.of();
    private List<List<MarketPackets.Offer>> groups = List.of();
    private List<MarketPackets.Offer> selected;
    private Button previous, next, confirm, originUp, originDown, categoryUp, categoryDown;
    private String origin = ALL, category = ALL;
    private int firstRow, rowCount, variant, quantity = 1, originOffset, categoryOffset;
    private int panelLeft, panelTop, panelWidth, panelHeight, listTop, cellWidth, columns, originWidth, categoryWidth, filterRows;
    private boolean draggingScroll;
    private String query = "";

    public ShopScreen(List<MarketPackets.Offer> offers) {
        super(Component.translatable("povertycraft.shop"));
        this.offers = List.copyOf(offers);
        this.sortedGroups = sortedGroups(offers);
        indexCreativeCategories();
    }

    private void indexCreativeCategories() {
        Map<List<?>, Set<String>> byStack = Map.of();
        Map<String, Set<String>> byItem = Map.of();
        var client = Minecraft.getInstance();
        if (client.level != null) {
            CreativeModeTabs.tryRebuildTabContents(client.level.enabledFeatures(),
                    client.player != null && client.player.canUseGameMasterBlocks(), client.level.registryAccess());
            var tabs = CreativeModeTabs.tabs().stream()
                    .filter(tab -> tab.getType() == CreativeModeTab.Type.CATEGORY)
                    .sorted(Comparator.comparing(tab -> BuiltInRegistries.CREATIVE_MODE_TAB.getKey(tab).toString())).toList();
            boolean reuse = cachedTabContents.size() == tabs.size() && !tabs.isEmpty()
                    && tabs.stream().allMatch(tab -> cachedTabContents.get(tab) == tab.getDisplayItems());
            if (reuse) {
                byStack = cachedByStack;
                byItem = cachedByItem;
            } else {
                byStack = new HashMap<>();
                byItem = new HashMap<>();
            }
            var contents = new IdentityHashMap<CreativeModeTab, Collection<ItemStack>>();
            for (var tab : tabs) {
                var key = BuiltInRegistries.CREATIVE_MODE_TAB.getKey(tab);
                if (key == null) continue;
                String id = key.toString();
                categoryNames.put(id, tab.getDisplayName().getString());
                categoryOwners.put(id, key.getNamespace());
                var icon = tab.getIconItem();
                categoryIcons.put(id, icon.copy());
                if (!reuse) {
                    contents.put(tab, tab.getDisplayItems());
                    for (var stack : tab.getDisplayItems()) {
                        if (stack.isEmpty()) continue;
                        String item = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                        byItem.computeIfAbsent(item, ignored -> new HashSet<>()).add(id);
                        byStack.computeIfAbsent(List.of(stack.getItem(), stack.getComponentsPatch()), ignored -> new HashSet<>()).add(id);
                    }
                }
            }
            if (!reuse) {
                cachedTabContents = contents;
                cachedByStack = byStack;
                cachedByItem = byItem;
            }
        }
        originNames.put(ALL, Component.translatable("povertycraft.origins.all").getString());
        originIcons.put(ALL, new ItemStack(Items.COMPASS));
        originIcons.put(MINECRAFT, new ItemStack(Items.GRASS_BLOCK));
        categoryNames.put(ALL, Component.translatable("povertycraft.category.all").getString());
        categoryIcons.put(ALL, new ItemStack(Items.CHEST));
        categoryNames.put(OTHER, Component.translatable("povertycraft.category.other").getString());
        categoryIcons.put(OTHER, new ItemStack(Items.BUNDLE));
        for (var offer : offers.stream().sorted(Comparator.comparing(o -> o.item().toString())).toList()) {
            String namespace = offer.item().getNamespace();
            originNames.computeIfAbsent(namespace, id -> id.equals(MINECRAFT) ? "Minecraft"
                    : FabricLoader.getInstance().getModContainer(id).map(mod -> mod.getMetadata().getName()).orElse(id));
            originIcons.putIfAbsent(namespace, new ItemStack(Items.BUNDLE));
            var stack = offer.stack();
            var exact = byStack.get(List.of(stack.getItem(), stack.getComponentsPatch()));
            var matching = exact != null ? exact : byItem.get(offer.item().toString());
            offerCategories.put(offer, matching == null || matching.isEmpty() ? Set.of(OTHER) : Set.copyOf(matching));
        }
        origins = originNames.keySet().stream().sorted(Comparator
                .comparingInt((String id) -> id.equals(ALL) ? 0 : id.equals(MINECRAFT) ? 1 : 2)
                .thenComparing(id -> sortText(originNames.get(id))).thenComparing(id -> id)).toList();
        updateCategories();
    }

    static void clearCategoryCache() {
        cachedTabContents = Map.of();
        cachedByStack = Map.of();
        cachedByItem = Map.of();
    }

    private void updateCategories() {
        var available = new HashSet<String>();
        for (var offer : offers) {
            if (!origin.equals(ALL) && !offer.item().getNamespace().equals(origin)) continue;
            for (String id : offerCategories.getOrDefault(offer, Set.of(OTHER))) {
                String owner = categoryOwners.get(id);
                if (origin.equals(ALL) || owner == null || owner.equals(MINECRAFT) || owner.equals(origin)) available.add(id);
            }
        }
        available.add(ALL);
        categories = available.stream().sorted(Comparator
                .comparingInt((String id) -> id.equals(ALL) ? 0 : id.equals(OTHER) ? 2 : 1)
                .thenComparing(id -> sortText(categoryNames.get(id))).thenComparing(id -> id)).toList();
        if (!categories.contains(category)) category = ALL;
    }

    @Override
    protected void init() {
        rows.clear();
        originButtons.clear();
        categoryButtons.clear();
        previous = next = confirm = originUp = originDown = categoryUp = categoryDown = null;
        int sideSpace = Math.max(0, width - 12 - 220);
        originWidth = Math.clamp(sideSpace * 2 / 5, 30, 96);
        categoryWidth = Math.clamp(sideSpace * 3 / 5, 30, 124);
        panelWidth = selected == null ? Math.min(320, width - 18 - originWidth - categoryWidth) : Math.min(320, width - 12);
        panelLeft = selected == null ? (width - panelWidth - originWidth - categoryWidth - 6) / 2 + originWidth + 3
                : (width - panelWidth) / 2;
        if (selected != null) {
            panelHeight = 183;
            panelTop = Math.max(2, (height - panelHeight) / 2);
            buildSelection();
            return;
        }
        listTop = 51;
        rowCount = Math.clamp((height - 12 - listTop - 29) / 24, 1, 8);
        panelHeight = listTop + rowCount * 24 + 29;
        panelTop = Math.max(2, (height - panelHeight) / 2);
        columns = panelWidth >= 270 ? 2 : 1;
        cellWidth = (panelWidth - 32 - (columns - 1) * 3) / columns;

        var search = new EditBox(font, panelLeft + 9, panelTop + 27, panelWidth - 18, 18,
                Component.translatable("povertycraft.search"));
        search.setHint(Component.translatable("povertycraft.search"));
        search.setValue(query);
        search.setResponder(text -> { query = text; firstRow = 0; refresh(); });
        addRenderableWidget(search);
        filterRows = Math.max(1, (panelHeight - 51) / 22);
        int left = panelLeft - originWidth - 3, right = panelLeft + panelWidth + 3;
        for (int i = 0; i < filterRows; i++) {
            int index = i, y = panelTop + 26 + i * 22;
            originButtons.add(addRenderableWidget(new FilterButton(left + 3, y, originWidth - 6, true, index)));
            categoryButtons.add(addRenderableWidget(new FilterButton(right + 3, y, categoryWidth - 6, false, index)));
        }
        int filterFooter = panelTop + panelHeight - 22;
        originUp = addRenderableWidget(Button.builder(Component.literal("‹"), b -> scrollFilters(true, -filterRows))
                .bounds(left + 3, filterFooter, (originWidth - 7) / 2, 19).build());
        originDown = addRenderableWidget(Button.builder(Component.literal("›"), b -> scrollFilters(true, filterRows))
                .bounds(left + 4 + (originWidth - 7) / 2, filterFooter, (originWidth - 7) / 2, 19).build());
        categoryUp = addRenderableWidget(Button.builder(Component.literal("‹"), b -> scrollFilters(false, -filterRows))
                .bounds(right + 3, filterFooter, (categoryWidth - 7) / 2, 19).build());
        categoryDown = addRenderableWidget(Button.builder(Component.literal("›"), b -> scrollFilters(false, filterRows))
                .bounds(right + 4 + (categoryWidth - 7) / 2, filterFooter, (categoryWidth - 7) / 2, 19).build());
        for (int i = 0; i < rowCount * columns; i++) {
            int index = i;
            var button = new OfferButton(panelLeft + 9 + (i % columns) * (cellWidth + 3),
                    panelTop + listTop + (i / columns) * 24, cellWidth, index);
            rows.add(addRenderableWidget(button));
        }
        int footer = panelTop + listTop + rowCount * 24 + 2;
        previous = addRenderableWidget(Button.builder(Component.literal("‹"), b -> scrollRows(-rowCount))
                .bounds(panelLeft + 9, footer, 24, 20).build());
        next = addRenderableWidget(Button.builder(Component.literal("›"), b -> scrollRows(rowCount))
                .bounds(panelLeft + panelWidth - 33, footer, 24, 20).build());
        refresh();
    }

    private void buildSelection() {
        int x = panelLeft + 9, y = panelTop;
        int w = panelWidth - 18;
        var offer = selected.get(variant);
        addRenderableWidget(Button.builder(Component.literal("‹"), b -> changeVariant(-1))
                .bounds(x, y + 72, 24, 20).build()).active = selected.size() > 1;
        addRenderableWidget(Button.builder(Component.literal("›"), b -> changeVariant(1))
                .bounds(x + w - 24, y + 72, 24, 20).build()).active = selected.size() > 1;
        int cell = w / 4;
        int[] changes = {-16, -1, 1, 16};
        for (int i = 0; i < changes.length; i++) {
            int change = changes[i];
            addRenderableWidget(Button.builder(Component.literal(change > 0 ? "+" + change : Integer.toString(change)), b -> {
                quantity = Math.clamp(quantity + change, 1, Math.min(2304, 36 * offer.stack().getMaxStackSize()));
                rebuildWidgets();
            }).bounds(x + i * cell, y + 108, cell - 1, 20).build());
        }
        confirm = addRenderableWidget(Button.builder(Component.translatable("povertycraft.buy"), b ->
                ClientPlayNetworking.send(new MarketPackets.Buy(offer.stack().copyWithCount(1), quantity)))
                .bounds(x, y + 153, w / 2 - 1, 20).build());
        confirm.active = PovertyCraftClient.balance() >= Math.multiplyExact(offer.cost(), quantity);
        addRenderableWidget(Button.builder(Component.translatable("povertycraft.back"), b -> {
            selected = null;
            rebuildWidgets();
        }).bounds(x + w / 2 + 1, y + 153, w / 2 - 1, 20).build());
    }

    private void changeVariant(int change) {
        variant = Math.floorMod(variant + change, selected.size());
        quantity = 1;
        rebuildWidgets();
    }

    private void select(int index) {
        int position = firstRow * columns + index;
        if (position >= groups.size()) return;
        selected = groups.get(position);
        variant = 0;
        String search = sortText(query.strip());
        for (int i = 0; i < selected.size(); i++) {
            if (matches(selected.get(i), search)) { variant = i; break; }
        }
        quantity = 1;
        rebuildWidgets();
    }

    private static String groupKey(MarketPackets.Offer offer) {
        return offer.family().isEmpty() ? offer.item().toString() : offer.family();
    }

    private static String name(MarketPackets.Offer offer) {
        var stack = offer.stack();
        String name = stack.getHoverName().getString();
        var stored = stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY);
        for (var holder : stored.keySet().stream().sorted(Comparator.comparing(h -> h.getRegisteredName())).toList()) {
            name += " · " + Enchantment.getFullname(holder, stored.getLevel(holder)).getString();
        }
        return name;
    }

    static String sortText(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
    }

    private static String variantKey(MarketPackets.Offer offer) {
        var stack = offer.stack();
        var stored = stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY);
        String enchants = stored.keySet().stream().map(h -> h.getRegisteredName() + ":" + stored.getLevel(h))
                .sorted().collect(java.util.stream.Collectors.joining(","));
        var contents = stack.get(DataComponents.POTION_CONTENTS);
        String potion = contents == null ? "" : contents.potion().map(h -> h.getRegisteredName()).orElse("");
        return enchants + "|" + potion;
    }

    private static String groupLabel(List<MarketPackets.Offer> group) {
        var offer = group.getFirst();
        if (!offer.familyLabel().isEmpty()) {
            String key = offer.familyLabel().substring("povertycraft.family.".length());
            String fallback = key.substring(key.lastIndexOf('/') + 1).replace('_', ' ');
            if (!fallback.isEmpty()) fallback = fallback.substring(0, 1).toUpperCase(Locale.ROOT) + fallback.substring(1);
            return Component.translatableWithFallback(offer.familyLabel(), fallback).getString();
        }
        return offer.stack().is(Items.ENCHANTED_BOOK)
                ? Component.translatable("povertycraft.enchanted_books").getString() : name(offer);
    }

    static List<List<MarketPackets.Offer>> sortedGroups(List<MarketPackets.Offer> offers) {
        Comparator<MarketPackets.Offer> order = Comparator
                .comparingInt((MarketPackets.Offer o) -> o.variantOrder() < 0 ? Integer.MAX_VALUE : o.variantOrder())
                .thenComparing(o -> sortText(name(o)))
                .thenComparing(ShopScreen::name)
                .thenComparing(o -> o.item().toString())
                .thenComparing(ShopScreen::variantKey)
                .thenComparingLong(MarketPackets.Offer::cost)
                .thenComparingLong(MarketPackets.Offer::resale);
        var grouped = new LinkedHashMap<String, List<MarketPackets.Offer>>();
        offers.forEach(o -> grouped.computeIfAbsent(groupKey(o), ignored -> new ArrayList<>()).add(o));
        return grouped.values().stream().map(group -> group.stream().sorted(order).toList())
                .sorted(Comparator.comparing((List<MarketPackets.Offer> g) -> sortText(groupLabel(g)))
                        .thenComparing(ShopScreen::groupLabel).thenComparing(g -> groupKey(g.getFirst())))
                .toList();
    }

    private static boolean matches(MarketPackets.Offer offer, String search) {
        return sortText(offer.item().toString()).contains(search) || sortText(name(offer)).contains(search);
    }

    private Long baseCost(MarketPackets.Offer offer) {
        String group = groupKey(offer);
        var base = group.equals("povertycraft:bucket") && !offer.stack().is(Items.BUCKET) ? Items.BUCKET
                : group.equals("povertycraft:potion") ? Items.GLASS_BOTTLE
                : group.equals("povertycraft:minecart") && !offer.stack().is(Items.MINECART) ? Items.MINECART
                : offer.stack().is(Items.ENCHANTED_BOOK) ? Items.BOOK : null;
        return base == null ? null : offers.stream().filter(o -> o.stack().is(base))
                .mapToLong(MarketPackets.Offer::cost).findFirst().stream().boxed().findFirst().orElse(null);
    }

    private static String potionDetails(MarketPackets.Offer offer) {
        var contents = offer.stack().get(DataComponents.POTION_CONTENTS);
        if (contents == null) return "";
        var effects = new ArrayList<String>();
        for (var effect : contents.getAllEffects()) {
            String text = PotionContents.getPotionDescription(effect.getEffect(), effect.getAmplifier()).getString();
            if (effect.getDuration() > 20 || effect.isInfiniteDuration()) {
                text += " (" + MobEffectUtil.formatDuration(effect, 1.0F, 20.0F).getString() + ")";
            }
            effects.add(text);
        }
        return String.join(" · ", effects);
    }

    void refresh() {
        if (selected != null) {
            if (confirm != null) confirm.active = PovertyCraftClient.balance() >= Math.multiplyExact(selected.get(variant).cost(), quantity);
            return;
        }
        if (previous == null) return;
        String search = sortText(query.strip());
        groups = sortedGroups.stream().map(group -> group.stream().filter(offer ->
                        (origin.equals(ALL) || offer.item().getNamespace().equals(origin))
                                && (category.equals(ALL) || offerCategories.getOrDefault(offer, Set.of(OTHER)).contains(category)))
                .toList()).filter(group -> !group.isEmpty())
                .filter(group -> sortText(groupLabel(group)).contains(search) || group.stream().anyMatch(o -> matches(o, search))).toList();
        updateFilterButtons();
        updateRows();
    }

    private void selectFilter(boolean isOrigin, int index) {
        var values = isOrigin ? origins : categories;
        int position = (isOrigin ? originOffset : categoryOffset) + index;
        if (position >= values.size()) return;
        if (isOrigin) {
            origin = values.get(position);
            categoryOffset = 0;
            updateCategories();
        } else {
            category = values.get(position);
        }
        firstRow = 0;
        refresh();
    }

    private void scrollFilters(boolean isOrigin, int amount) {
        if (isOrigin) originOffset = Math.clamp(originOffset + amount, 0, Math.max(0, origins.size() - filterRows));
        else categoryOffset = Math.clamp(categoryOffset + amount, 0, Math.max(0, categories.size() - filterRows));
        updateFilterButtons();
    }

    private void updateFilterButtons() {
        if (originUp == null || categoryUp == null) return;
        originOffset = Math.clamp(originOffset, 0, Math.max(0, origins.size() - filterRows));
        categoryOffset = Math.clamp(categoryOffset, 0, Math.max(0, categories.size() - filterRows));
        for (var button : originButtons) button.update(origins, originOffset, origin, originNames, originIcons);
        for (var button : categoryButtons) button.update(categories, categoryOffset, category, categoryNames, categoryIcons);
        originUp.active = originOffset > 0;
        originDown.active = originOffset < origins.size() - filterRows;
        categoryUp.active = categoryOffset > 0;
        categoryDown.active = categoryOffset < categories.size() - filterRows;
    }

    private int totalRows() { return (groups.size() + columns - 1) / columns; }
    private int maxScroll() { return Math.max(0, totalRows() - rowCount); }

    private void updateRows() {
        firstRow = Math.clamp(firstRow, 0, maxScroll());
        previous.active = firstRow > 0;
        next.active = firstRow < maxScroll();
        String search = sortText(query.strip());
        for (int i = 0; i < rows.size(); i++) {
            var button = rows.get(i);
            int index = firstRow * columns + i;
            button.setVisible(index < groups.size());
            if (index >= groups.size()) continue;
            var group = groups.get(index);
            button.display = group.stream().filter(o -> matches(o, search)).findFirst().orElse(group.getFirst());
            button.label = groupLabel(group);
            button.price = group.stream().mapToLong(MarketPackets.Offer::cost).min().orElse(0);
            button.varies = group.stream().anyMatch(o -> o.cost() != button.price);
            button.multiple = group.size() > 1;
            button.setMessage(Component.literal(button.label + (button.multiple ? "  ›" : "")));
        }
    }

    private void scrollRows(int amount) {
        firstRow = Math.clamp(firstRow + amount, 0, maxScroll());
        updateRows();
    }

    private int scrollX() { return panelLeft + panelWidth - 17; }
    private int scrollY() { return panelTop + listTop; }
    private int scrollHeight() { return rowCount * 24 - 2; }
    private int thumbHeight() { return Math.max(12, scrollHeight() * rowCount / Math.max(rowCount, totalRows())); }
    private void scrollTo(double mouseY) {
        int travel = scrollHeight() - thumbHeight();
        if (travel <= 0) return;
        firstRow = Math.clamp((int) Math.round((mouseY - scrollY() - thumbHeight() / 2.0) * maxScroll() / travel), 0, maxScroll());
        updateRows();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (selected == null && vertical != 0 && y >= panelTop && y < panelTop + panelHeight) {
            int amount = vertical > 0 ? -1 : 1;
            if (x >= panelLeft - originWidth - 3 && x < panelLeft) { scrollFilters(true, amount); return true; }
            if (x >= panelLeft + panelWidth && x < panelLeft + panelWidth + categoryWidth + 3) {
                scrollFilters(false, amount);
                return true;
            }
            if (x >= panelLeft && x < panelLeft + panelWidth) { scrollRows(amount); return true; }
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (selected == null && event.isLeftMouse() && maxScroll() > 0 && event.x() >= scrollX()
                && event.x() < scrollX() + 9 && event.y() >= scrollY() && event.y() < scrollY() + scrollHeight()) {
            draggingScroll = true;
            scrollTo(event.y());
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (draggingScroll) { scrollTo(event.y()); return true; }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (draggingScroll) { draggingScroll = false; return true; }
        return super.mouseReleased(event);
    }

    private static void bevel(GuiGraphicsExtractor g, int x, int y, int w, int h, int color, boolean inset) {
        g.fill(x, y, x + w, y + h, EDGE);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, inset ? SHADE : LIGHT);
        g.fill(x + 2, y + 2, x + w - 2, y + h - 2, color);
        if (inset) {
            g.fill(x + 2, y + 2, x + w - 2, y + 3, 0xFF858585);
            g.fill(x + 2, y + h - 2, x + w - 1, y + h - 1, LIGHT);
        } else {
            g.fill(x + 2, y + h - 2, x + w - 1, y + h - 1, SHADE);
        }
    }

    private String fit(String text, int width) {
        if (font.width(text) <= width) return text;
        String suffix = "…";
        return font.plainSubstrByWidth(text, Math.max(0, width - font.width(suffix))) + suffix;
    }

    private final class FilterButton extends Button {
        private final boolean isOrigin;
        private final int index;
        private ItemStack icon = ItemStack.EMPTY;
        private String id = "", label = "";
        private boolean chosen;

        FilterButton(int x, int y, int width, boolean isOrigin, int index) {
            super(x, y, width, 20, Component.empty(), b -> selectFilter(isOrigin, index), DEFAULT_NARRATION);
            this.isOrigin = isOrigin;
            this.index = index;
        }

        void update(List<String> values, int offset, String selectedId, Map<String, String> names, Map<String, ItemStack> icons) {
            int position = offset + index;
            setVisible(position < values.size());
            if (position >= values.size()) return;
            id = values.get(position);
            label = names.get(id);
            icon = icons.getOrDefault(id, ItemStack.EMPTY);
            chosen = id.equals(selectedId);
            setMessage(Component.literal(label));
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g) {
            int x = getX(), y = getY(), w = getWidth();
            bevel(g, x, y, w, getHeight(), chosen ? 0xFFCFB979 : isHovered() || isFocused() ? 0xFFD3C6A8 : PANEL, chosen);
            int iconX = w >= 58 ? x + 3 : x + (w - 16) / 2;
            boolean drawn = isOrigin && !id.equals(ALL) && !id.equals(MINECRAFT) && ShopOriginIcons.draw(g, id, iconX, y + 2);
            if (!drawn && !icon.isEmpty()) g.item(icon, iconX, y + 2);
            if (w >= 58) g.text(font, fit(label, w - 23), x + 21, y + 6, TEXT, false);
            if (isHovered() || isFocused()) g.setTooltipForNextFrame(font, Component.literal(label), g.mouseX(), g.mouseY());
        }
    }

    private final class OfferButton extends Button {
        private MarketPackets.Offer display;
        private String label = "";
        private long price;
        private boolean varies, multiple;

        OfferButton(int x, int y, int w, int index) {
            super(x, y, w, 22, Component.empty(), b -> select(index), DEFAULT_NARRATION);
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g) {
            if (display == null) return;
            int x = getX(), y = getY();
            bevel(g, x, y, getWidth(), getHeight(), isHovered() || isFocused() ? 0xFFC6B995 : 0xFFAA9B7C, true);
            g.item(display.stack(), x + 3, y + 3);
            int textWidth = getWidth() - 25;
            int markerWidth = multiple ? font.width(" ›") : 0;
            g.text(font, fit(label, textWidth - markerWidth), x + 22, y + 3, TEXT, false);
            if (multiple) g.text(font, "›", x + getWidth() - 8, y + 3, TEXT, false);
            g.text(font, fit(PovertyCraft.money(price) + (varies ? "+" : ""), textWidth),
                    x + 22, y + 12, PRICE, false);
            if (isHovered()) {
                g.setTooltipForNextFrame(font, Component.literal(label), g.mouseX(), g.mouseY());
            }
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g) {
        super.extractBackground(g);
        bevel(g, panelLeft, panelTop, panelWidth, panelHeight, PANEL, false);
        if (selected == null) {
            bevel(g, panelLeft - originWidth - 3, panelTop, originWidth, panelHeight, PANEL, false);
            bevel(g, panelLeft + panelWidth + 3, panelTop, categoryWidth, panelHeight, PANEL, false);
            bevel(g, scrollX(), scrollY(), 9, scrollHeight(), 0xFF888888, true);
            int travel = scrollHeight() - thumbHeight();
            int offset = maxScroll() == 0 ? 0 : (int) Math.round((double) travel * firstRow / maxScroll());
            bevel(g, scrollX() + 1, scrollY() + offset, 7, thumbHeight(), 0xFFAAAAAA, false);
        } else {
            bevel(g, panelLeft + 9, panelTop + 27, panelWidth - 18, 40, 0xFFAA9B7C, true);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        int x = panelLeft, y = panelTop;
        g.text(font, title, x + 10, y + 10, TEXT, false);
        var balance = PovertyCraftClient.balanceText();
        g.text(font, balance, x + panelWidth - 10 - font.width(balance), y + 10, PRICE, false);
        if (selected != null) {
            var offer = selected.get(variant);
            g.item(offer.stack(), x + 15, y + 38);
            int textWidth = panelWidth - 49;
            g.text(font, fit(name(offer), textWidth), x + 36, y + 31, TEXT, false);
            Long base = baseCost(offer);
            String price = base == null ? PovertyCraft.money(offer.cost())
                    : Component.translatable("povertycraft.price_parts", PovertyCraft.money(base), PovertyCraft.money(offer.cost() - base)).getString();
            g.text(font, fit(price, textWidth), x + 36, y + 42, PRICE, false);
            g.text(font, fit(potionDetails(offer), textWidth), x + 36, y + 53, MUTED, false);
            g.centeredText(font, Component.translatable("povertycraft.variant", variant + 1, selected.size()), width / 2, y + 78, TEXT);
            g.centeredText(font, Component.translatable("povertycraft.quantity", quantity), width / 2, y + 96, TEXT);
            g.centeredText(font, Component.translatable("povertycraft.total", PovertyCraft.money(Math.multiplyExact(offer.cost(), quantity))),
                    width / 2, y + 136, PRICE);
        } else {
            int left = panelLeft - originWidth - 3, right = panelLeft + panelWidth + 3;
            g.text(font, fit(Component.translatable("povertycraft.origins").getString(), originWidth - 8), left + 4, y + 9, TEXT, false);
            g.text(font, fit(Component.translatable("povertycraft.categories").getString(), categoryWidth - 8), right + 4, y + 9, TEXT, false);
            int start = groups.isEmpty() ? 0 : firstRow * columns + 1;
            int end = Math.min(groups.size(), (firstRow + rowCount) * columns);
            g.centeredText(font, Component.translatable("povertycraft.range", start, end, groups.size()),
                    panelLeft + panelWidth / 2, y + listTop + rowCount * 24 + 8, MUTED);
            if (groups.isEmpty()) g.centeredText(font, Component.translatable("povertycraft.no_results"),
                    panelLeft + panelWidth / 2, y + listTop + 6, TEXT);
        }
        super.extractRenderState(g);
    }

    @Override
    public boolean isInGameUi() { return true; }

    @Override
    public boolean isPauseScreen() { return false; }
}
