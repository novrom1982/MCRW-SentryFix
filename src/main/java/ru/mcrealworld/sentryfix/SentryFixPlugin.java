package ru.mcrealworld.sentryfix;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemAttributeModifiers;
import io.papermc.paper.datacomponent.item.ItemEnchantments;
import io.papermc.paper.datacomponent.item.PotionContents;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionType;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class SentryFixPlugin extends JavaPlugin implements Listener {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final String BYPASS_PERM = "sentry.bypass.item-control";
    private static final int OFFHAND_RAW_SLOT = 45;
    private static final int OFFHAND_INV_SLOT = 40;

    private boolean enabledModule = true;
    private boolean blockInvalidEnchants = true;
    private boolean allowIncompatibleEnchants = false;
    private boolean blockCustomAttributes = true;
    private double maxAttributeAmount = 5.0;
    private boolean blockNonVanillaPotions = true;
    private final Set<Material> whitelistedMaterials = EnumSet.noneOf(Material.class);

    @Override
    public void onEnable() {
        reloadSentryRules();
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("MCRW-SentryFix активен: защита левой руки (OFF_HAND) включена!");
    }

    public void reloadSentryRules() {
        whitelistedMaterials.clear();
        File sentryFile = new File(getDataFolder().getParentFile(), "Sentry/modules/item-control.yml");
        if (!sentryFile.exists()) {
            getLogger().warning("Файл Sentry/modules/item-control.yml не найден! Используются стандартные строгие правила.");
            whitelistedMaterials.add(Material.BARRIER);
            return;
        }

        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(sentryFile);
        this.enabledModule = cfg.getBoolean("enabled", true);

        ConfigurationSection ench = cfg.getConfigurationSection("enchantments");
        if (ench != null) {
            this.blockInvalidEnchants = ench.getBoolean("enabled", true);
            this.allowIncompatibleEnchants = ench.getBoolean("allow-incompatible", false);
        }

        ConfigurationSection attr = cfg.getConfigurationSection("attributes");
        if (attr != null) {
            this.blockCustomAttributes = attr.getBoolean("enabled", true);
            this.maxAttributeAmount = attr.getDouble("max-amount", 5.0);
        }

        ConfigurationSection potions = cfg.getConfigurationSection("potions");
        if (potions != null) {
            this.blockNonVanillaPotions = potions.getBoolean("block-non-vanilla", true);
        }

        for (String matName : cfg.getStringList("whitelist")) {
            Material mat = Material.matchMaterial(matName.toUpperCase(Locale.ROOT));
            if (mat != null) {
                whitelistedMaterials.add(mat);
            }
        }
        getLogger().info("Правила загружены из Sentry/modules/item-control.yml (whitelist: " + whitelistedMaterials + ")");
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission("sentryfix.admin")) {
            sender.sendMessage(MM.deserialize("<red>У вас нет прав на эту команду."));
            return true;
        }
        reloadSentryRules();
        sender.sendMessage(MM.deserialize("<green>[MCRW-SentryFix] <gray>Правила из <white>Sentry/modules/item-control.yml <gray>перезагружены!"));
        return true;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        if (!enabledModule) return;
        Player player = event.getPlayer();
        if (player.hasPermission(BYPASS_PERM)) return;

        ItemStack goingToOffhand = event.getOffHandItem();
        if (isIllegalItem(goingToOffhand)) {
            event.setOffHandItem(createPoopItem());
            if (isIllegalItem(event.getMainHandItem())) {
                event.setMainHandItem(createPoopItem());
            }
            notifyPunishment(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!enabledModule) return;
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (player.hasPermission(BYPASS_PERM)) return;

        boolean touchedOffhand = event.getSlot() == OFFHAND_INV_SLOT
                || event.getRawSlot() == OFFHAND_RAW_SLOT
                || event.getClick() == ClickType.SWAP_OFFHAND;

        if (touchedOffhand) {
            if (isIllegalItem(event.getCursor())) {
                event.setCursor(createPoopItem());
                notifyPunishment(player);
            }
            if (isIllegalItem(event.getCurrentItem())) {
                event.setCurrentItem(createPoopItem());
                notifyPunishment(player);
            }
        }

        Bukkit.getScheduler().runTask(this, () -> sanitizeOffhand(player));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryCreative(InventoryCreativeEvent event) {
        if (!enabledModule) return;
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (player.hasPermission(BYPASS_PERM)) return;

        if (event.getSlot() == OFFHAND_INV_SLOT || event.getRawSlot() == OFFHAND_RAW_SLOT) {
            if (isIllegalItem(event.getCursor()) || isIllegalItem(event.getCurrentItem())) {
                event.setCursor(createPoopItem());
                event.setCurrentItem(createPoopItem());
                notifyPunishment(player);
            }
        }
        Bukkit.getScheduler().runTask(this, () -> sanitizeOffhand(player));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (!enabledModule) return;
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (player.hasPermission(BYPASS_PERM)) return;

        if (event.getRawSlots().contains(OFFHAND_RAW_SLOT) || event.getInventorySlots().contains(OFFHAND_INV_SLOT)) {
            if (isIllegalItem(event.getOldCursor())) {
                event.setCancelled(true);
                player.getInventory().setItemInOffHand(createPoopItem());
                notifyPunishment(player);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractOffhand(PlayerInteractEvent event) {
        if (!enabledModule) return;
        Player player = event.getPlayer();
        if (player.hasPermission(BYPASS_PERM)) return;

        if (event.getHand() == EquipmentSlot.OFF_HAND && isIllegalItem(event.getItem())) {
            event.setCancelled(true);
            player.getInventory().setItemInOffHand(createPoopItem());
            notifyPunishment(player);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!enabledModule) return;
        Player player = event.getPlayer();
        if (!player.hasPermission(BYPASS_PERM)) {
            sanitizeOffhand(player);
        }
    }
    private void sanitizeOffhand(Player player) {
        if (!player.isOnline()) return;
        PlayerInventory inv = player.getInventory();
        ItemStack offHand = inv.getItemInOffHand();
        if (isIllegalItem(offHand)) {
            inv.setItemInOffHand(createPoopItem());
            notifyPunishment(player);
        }
    }

    private boolean isIllegalItem(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return false;
        }
        if (whitelistedMaterials.contains(item.getType())) {
            return false;
        }

        // 1. Проверка запрещённых для креатива технических блоков (командные блоки, структурные, спавнеры и т.д.)
        Material type = item.getType();
        if (type == Material.COMMAND_BLOCK
                || type == Material.CHAIN_COMMAND_BLOCK
                || type == Material.REPEATING_COMMAND_BLOCK
                || type == Material.COMMAND_BLOCK_MINECART
                || type == Material.STRUCTURE_BLOCK
                || type == Material.STRUCTURE_VOID
                || type == Material.JIGSAW
                || type == Material.DEBUG_STICK
                || type == Material.LIGHT
                || type == Material.SPAWNER
                || type == Material.TRIAL_SPAWNER) {
            return true;
        }

        // 2. Проверка зачарований (уровень выше ванильного или несовместимые чары)
        if (blockInvalidEnchants) {
            ItemEnchantments enchantments = item.getData(DataComponentTypes.ENCHANTMENTS);
            if (enchantments != null && !enchantments.enchantments().isEmpty()) {
                Map<Enchantment, Integer> map = enchantments.enchantments();
                for (Map.Entry<Enchantment, Integer> entry : map.entrySet()) {
                    Enchantment ench = entry.getKey();
                    int level = entry.getValue();
                    if (level < 1 || level > ench.getMaxLevel()) {
                        return true;
                    }
                    if (!allowIncompatibleEnchants) {
                        for (Enchantment other : map.keySet()) {
                            if (!ench.equals(other) && ench.conflictsWith(other)) {
                                return true;
                            }
                        }
                    }
                }
            }
        }

        // 3. Проверка модификаторов атрибутов (урон +1000, скорость, здоровье и т.д.)
        if (blockCustomAttributes) {
            ItemAttributeModifiers modifiers = item.getData(DataComponentTypes.ATTRIBUTE_MODIFIERS);
            if (modifiers != null && !modifiers.modifiers().isEmpty()) {
                for (ItemAttributeModifiers.Entry entry : modifiers.modifiers()) {
                    double amount = Math.abs(entry.modifier().getAmount());
                    if (amount > maxAttributeAmount) {
                        return true;
                    }
                }
            }
        }

        // 4. Проверка неванильных зелий (кастомные эффекты, уровни выше 2 или длительность > 10 мин)
        if (blockNonVanillaPotions) {
            PotionContents potion = item.getData(DataComponentTypes.POTION_CONTENTS);
            if (potion != null) {
                if (!potion.customEffects().isEmpty()) {
                    return true;
                }
                PotionType baseType = potion.potion();
                if (baseType != null) {
                    for (PotionEffect effect : baseType.getPotionEffects()) {
                        if (effect.getAmplifier() > 3 || effect.getDuration() > 20 * 600) {
                            return true;
                        }
                    }
                }
            }
        }

        return false;
    }

    private ItemStack createPoopItem() {
        ItemStack poop = new ItemStack(Material.BROWN_DYE, 1);
        ItemMeta meta = poop.getItemMeta();
        if (meta != null) {
            Component displayName = MM.deserialize("<#6E472B><bold>💩 Какашка</bold>")
                    .decoration(TextDecoration.ITALIC, false);
            meta.displayName(displayName);
            meta.lore(List.of(
                    MM.deserialize("<gray>Ваш читерский предмет был конфискован!")
                            .decoration(TextDecoration.ITALIC, false),
                    MM.deserialize("<dark_gray>Защита MC Real World")
                            .decoration(TextDecoration.ITALIC, false)
            ));
            poop.setItemMeta(meta);
        }
        return poop;
    }

    private void notifyPunishment(Player player) {
        player.sendMessage(MM.deserialize("<#6E472B><bold>[MCRW]</bold> <red>Читерские предметы запрещены даже в левой руке! Держите <bold>Какашку</bold>."));
        player.playSound(player.getLocation(), Sound.ENTITY_SLIME_SQUISH, 1.0f, 0.6f);
    }
}
