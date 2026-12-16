package ru.mcrealworld.sentryfix;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemAttributeModifiers;
import io.papermc.paper.datacomponent.item.ItemEnchantments;
import io.papermc.paper.datacomponent.item.PotionContents;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.entity.ThrownPotion;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class SentryFixPlugin extends JavaPlugin implements Listener, PluginMessageListener {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final String BYPASS_ITEM_PERM = "sentry.bypass.item-control";
    private static final String BYPASS_CLIENT_PERM = "sentryfix.bypass.client";
    private static final int OFFHAND_RAW_SLOT = 45;
    private static final int OFFHAND_INV_SLOT = 40;

    private static final Set<String> ALLOWED_BRANDS = Set.of(
            "vanilla",
            "optifine"
    );

    private static final List<String> BLOCKED_BRAND_KEYWORDS = List.of(
            "fabric", "forge", "neoforge", "quilt", "liteloader", "rift",
            "labymod", "badlion", "lunar", "feather", "meteor", "wurst",
            "aristois", "impact", "baritone", "litematica", "cheat",
            "liquidbounce", "fdp", "xray", "freecam", "worldtools", "iris",
            "seedcracker", "xenon", "replaymod", "flashback", "autoclicker"
    );

    private static final List<String> BLOCKED_CHANNEL_PREFIXES = List.of(
            "fabric:", "fml:", "forge:", "neoforge:", "quilt:",
            "litematica:", "malilib:", "worldedit:", "wdl:",
            "xaerominimap:", "xaeroworldmap:", "journeymap:", "voxelmap:",
            "appleskin:", "labymod:", "badlion:", "lunar:", "inventoryprofiles",
            "meteor", "wurst", "liquidbounce", "fdp", "xray", "freecam",
            "worldtools", "iris", "itemscroller", "autototem", "cheatutils",
            "seedcracker", "xenon", "replaymod", "flashback", "accurateblockplacement"
    );

    private boolean enabledModule = false;
    private boolean clientBlockerEnabled = true;
    private boolean blockInvalidEnchants = true;
    private boolean allowIncompatibleEnchants = false;
    private boolean blockCustomAttributes = true;
    private double maxAttributeAmount = 5.0;
    private boolean blockNonVanillaPotions = true;
    private final Set<Material> whitelistedMaterials = EnumSet.noneOf(Material.class);
    private final Map<String, String> sentryKickMessages = new HashMap<>();

    @Override
    public void onEnable() {
        reloadSentryRules();
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getMessenger().registerIncomingPluginChannel(this, "minecraft:brand", this);
        Bukkit.getMessenger().registerIncomingPluginChannel(this, "minecraft:register", this);
        getLogger().info("MCRW-SentryFix v1.3.0 активен: защита инвентаря + жёсткий фильтр клиентов и анти-спуфер включены!");
    }

    @Override
    public void onDisable() {
        Bukkit.getMessenger().unregisterIncomingPluginChannel(this);
    }
    public void reloadSentryRules() {
        whitelistedMaterials.clear();
        sentryKickMessages.clear();

        File clientFile = new File(getDataFolder().getParentFile(), "Sentry/modules/client-blocker.yml");
        if (clientFile.exists()) {
            YamlConfiguration clientCfg = YamlConfiguration.loadConfiguration(clientFile);
            this.clientBlockerEnabled = clientCfg.getBoolean("module-enabled", true);
            for (String key : clientCfg.getKeys(false)) {
                String kickText = clientCfg.getString(key + ".on-detect.kick");
                if (kickText != null && !kickText.isBlank()) {
                    sentryKickMessages.put(key.toLowerCase(Locale.ROOT), kickText);
                }
            }
        } else {
            this.clientBlockerEnabled = true;
        }

        File hackFile = new File(getDataFolder().getParentFile(), "Sentry/modules/hack-blocker.yml");
        if (hackFile.exists()) {
            YamlConfiguration hackCfg = YamlConfiguration.loadConfiguration(hackFile);
            for (String key : hackCfg.getKeys(false)) {
                String kickText = hackCfg.getString(key + ".on-detect.kick");
                if (kickText != null && !kickText.isBlank()) {
                    String masked = kickText.replace("&5&lSentry", "&5&lNC+");
                    sentryKickMessages.putIfAbsent(key.toLowerCase(Locale.ROOT), masked);
                }
            }
        }

        File sentryFile = new File(getDataFolder().getParentFile(), "Sentry/modules/item-control.yml");
        if (!sentryFile.exists()) {
            this.enabledModule = false;
            getLogger().info("Правила загружены (item-control: false [файл не найден], client-blocker: " + clientBlockerEnabled + ")");
            return;
        }

        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(sentryFile);
        this.enabledModule = cfg.contains("module-enabled")
                ? cfg.getBoolean("module-enabled", false)
                : cfg.getBoolean("enabled", false);

        if (!this.enabledModule) {
            getLogger().info("Правила загружены (item-control: false, client-blocker: " + clientBlockerEnabled + ")");
            return;
        }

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
        getLogger().info("Правила загружены (item-control: " + enabledModule + ", client-blocker: " + clientBlockerEnabled + ")");
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission("sentryfix.admin")) {
            sender.sendMessage(MM.deserialize("<red>У вас нет прав на эту команду."));
            return true;
        }
        reloadSentryRules();
        sender.sendMessage(MM.deserialize("<green>[MCRW-SentryFix] <gray>Правила перезагружены!"));
        return true;
    }

    @Override
    public void onPluginMessageReceived(@NotNull String channel, @NotNull Player player, byte @NotNull [] message) {
        if (!clientBlockerEnabled || !player.isOnline()) return;
        if (player.hasPermission(BYPASS_CLIENT_PERM)) return;

        if (channel.equalsIgnoreCase("minecraft:brand")) {
            String rawPayload = new String(message, StandardCharsets.UTF_8).trim();
            String cleaned = rawPayload.replaceAll("^[\\x00-\\x1F]+", "").trim();
            if (!cleaned.isEmpty()) {
                inspectBrandString(player, cleaned);
            }
        } else if (channel.equalsIgnoreCase("minecraft:register")) {
            String payload = new String(message, StandardCharsets.UTF_8);
            for (String regChannel : payload.split("\0")) {
                if (!regChannel.isBlank()) {
                    inspectChannelName(player, regChannel.trim());
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onChannelRegister(PlayerRegisterChannelEvent event) {
        if (!clientBlockerEnabled) return;
        Player player = event.getPlayer();
        if (player.hasPermission(BYPASS_CLIENT_PERM)) return;

        inspectChannelName(player, event.getChannel());
    }

    private boolean inspectChannelName(Player player, String rawChannel) {
        String channel = rawChannel.toLowerCase(Locale.ROOT);
        for (String blocked : BLOCKED_CHANNEL_PREFIXES) {
            if (channel.startsWith(blocked) || channel.contains(blocked)) {
                String cleanName = blocked.replace(":", "");
                kickIllegalClient(player, cleanName, "канал мода: " + rawChannel);
                return true;
            }
        }
        return false;
    }

    private void checkClientEnvironment(Player player) {
        if (!clientBlockerEnabled || !player.isOnline()) return;
        if (player.hasPermission(BYPASS_CLIENT_PERM)) return;

        for (String registeredChannel : player.getListeningPluginChannels()) {
            if (inspectChannelName(player, registeredChannel)) {
                return;
            }
        }

        String rawBrand = player.getClientBrandName();
        if (rawBrand == null || rawBrand.isBlank()) {
            kickIllegalClient(player, "моды", "скрытый бренд клиента (null)");
            return;
        }

        inspectBrandString(player, rawBrand);
    }

    private void inspectBrandString(Player player, String rawBrand) {
        String normalized = rawBrand.trim().toLowerCase(Locale.ROOT);

        for (String keyword : BLOCKED_BRAND_KEYWORDS) {
            if (normalized.contains(keyword)) {
                kickIllegalClient(player, keyword, "бренд: " + rawBrand);
                return;
            }
        }

        if (!ALLOWED_BRANDS.contains(normalized)) {
            kickIllegalClient(player, rawBrand, "нестандартный клиент: " + rawBrand);
        }
    }

    private void kickIllegalClient(Player player, String clientKey, String logReason) {
        if (!player.isOnline()) return;

        getLogger().warning("[ClientBlocker] Заблокирован вход " + player.getName() + " (" + logReason + ")");
        Component adminAlert = MM.deserialize("<dark_purple><bold>[NC+]</bold> <yellow>" + player.getName()
                + " <gray>заблокирован за запрещённый клиент (<red>" + logReason + "<gray>)!");
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.hasPermission("sentryfix.admin") && !online.equals(player)) {
                online.sendMessage(adminAlert);
            }
        }

        String key = clientKey.toLowerCase(Locale.ROOT);
        if (key.equals("fml")) key = "forge";
        if (key.equals("lunar")) key = "lunarclient";
        if (key.equals("wdl")) key = "world_downloader";
        if (key.equals("meteor")) key = "meteorclient";
        if (key.equals("fdp")) key = "fdp-client";
        if (key.equals("xray")) key = "xray-mod";
        if (key.equals("worldtools")) key = "worldtools-mod";
        if (key.equals("iris")) key = "iris-shaders";
        if (key.equals("xenon")) key = "xenon-client";
        if (key.equals("autoclicker")) key = "autoclicker-mod";

        String rawText = sentryKickMessages.get(key);
        if (rawText == null) {
            String displayName = clientKey.substring(0, 1).toUpperCase(Locale.ROOT) + clientKey.substring(1);
            rawText = "&5&lNC+\n&cВам запрещено использовать " + displayName + " на этом сервере!";
        }

        Component kickMsg = LegacyComponentSerializer.legacyAmpersand().deserialize(rawText);
        player.kick(kickMsg);
    }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        if (!enabledModule) return;
        Player player = event.getPlayer();
        if (player.hasPermission(BYPASS_ITEM_PERM)) return;

        ItemStack offItem = event.getOffHandItem();
        ItemStack mainItem = event.getMainHandItem();
        boolean swapOff = isIllegalItem(offItem);
        boolean swapMain = isIllegalItem(mainItem);

        if (swapOff || swapMain) {
            event.setCancelled(true);
            notifyPunishment(player, swapOff ? offItem : mainItem);
            Bukkit.getScheduler().runTask(this, () -> {
                if (!player.isOnline()) return;
                if (swapOff) player.getInventory().setItemInMainHand(createPoopItem());
                if (swapMain) player.getInventory().setItemInOffHand(createPoopItem());
                player.updateInventory();
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!enabledModule) return;
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (player.hasPermission(BYPASS_ITEM_PERM)) return;

        boolean touchedOffhand = event.getSlot() == OFFHAND_INV_SLOT
                || event.getRawSlot() == OFFHAND_RAW_SLOT
                || event.getClick() == ClickType.SWAP_OFFHAND;

        ItemStack cursor = event.getCursor();
        ItemStack current = event.getCurrentItem();
        if (touchedOffhand && (isIllegalItem(cursor) || isIllegalItem(current))) {
            event.setCancelled(true);
            notifyPunishment(player, isIllegalItem(cursor) ? cursor : current);
            Bukkit.getScheduler().runTask(this, () -> {
                if (!player.isOnline()) return;
                player.setItemOnCursor(null);
                player.getInventory().setItemInOffHand(createPoopItem());
                player.updateInventory();
            });
            return;
        }

        Bukkit.getScheduler().runTask(this, () -> sanitizeInventory(player));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryCreative(InventoryCreativeEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        if (clientBlockerEnabled && player.getGameMode() != GameMode.CREATIVE && !player.hasPermission(BYPASS_CLIENT_PERM)) {
            event.setCancelled(true);
            Bukkit.getScheduler().runTask(this, () -> {
                if (!player.isOnline()) return;
                player.setItemOnCursor(null);
                player.updateInventory();
                kickIllegalClient(player, "чит-клиент", "пакет креатива в режиме " + player.getGameMode().name());
            });
            return;
        }

        if (!enabledModule) return;
        if (player.hasPermission(BYPASS_ITEM_PERM)) return;

        ItemStack cursor = event.getCursor();
        ItemStack current = event.getCurrentItem();
        if (isIllegalItem(cursor) || isIllegalItem(current)) {
            event.setCancelled(true);
            int slot = event.getSlot();
            int rawSlot = event.getRawSlot();
            notifyPunishment(player, isIllegalItem(cursor) ? cursor : current);
            Bukkit.getScheduler().runTask(this, () -> {
                if (!player.isOnline()) return;
                player.setItemOnCursor(null);
                PlayerInventory inv = player.getInventory();
                if (slot == OFFHAND_INV_SLOT || rawSlot == OFFHAND_RAW_SLOT) {
                    inv.setItemInOffHand(createPoopItem());
                } else if (slot >= 0 && slot < inv.getSize()) {
                    inv.setItem(slot, createPoopItem());
                } else {
                    inv.setItemInOffHand(createPoopItem());
                }
                player.updateInventory();
            });
            return;
        }

        Bukkit.getScheduler().runTask(this, () -> sanitizeInventory(player));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (!enabledModule) return;
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (player.hasPermission(BYPASS_ITEM_PERM)) return;

        if (event.getRawSlots().contains(OFFHAND_RAW_SLOT) || event.getInventorySlots().contains(OFFHAND_INV_SLOT)) {
            ItemStack oldCursor = event.getOldCursor();
            if (isIllegalItem(oldCursor)) {
                event.setCancelled(true);
                notifyPunishment(player, oldCursor);
                Bukkit.getScheduler().runTask(this, () -> {
                    if (!player.isOnline()) return;
                    player.setItemOnCursor(null);
                    player.getInventory().setItemInOffHand(createPoopItem());
                    player.updateInventory();
                });
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        if (!enabledModule) return;
        Player player = event.getPlayer();
        if (player.hasPermission(BYPASS_ITEM_PERM)) return;

        ItemStack item = event.getItem();
        if (isIllegalItem(item)) {
            event.setCancelled(true);
            EquipmentSlot hand = event.getHand();
            notifyPunishment(player, item);
            Bukkit.getScheduler().runTask(this, () -> {
                if (!player.isOnline()) return;
                if (hand == EquipmentSlot.OFF_HAND) {
                    player.getInventory().setItemInOffHand(createPoopItem());
                } else {
                    player.getInventory().setItemInMainHand(createPoopItem());
                }
                player.updateInventory();
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onProjectileLaunch(ProjectileLaunchEvent event) {
        if (!enabledModule) return;
        if (!(event.getEntity().getShooter() instanceof Player player)) return;
        if (player.hasPermission(BYPASS_ITEM_PERM)) return;

        if (event.getEntity() instanceof ThrownPotion potion && isIllegalItem(potion.getItem())) {
            event.setCancelled(true);
            notifyPunishment(player, potion.getItem());
            Bukkit.getScheduler().runTask(this, () -> sanitizeInventory(player));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickupItem(EntityPickupItemEvent event) {
        if (!enabledModule) return;
        if (!(event.getEntity() instanceof Player player)) return;
        if (player.hasPermission(BYPASS_ITEM_PERM)) return;

        ItemStack stack = event.getItem().getItemStack();
        if (isIllegalItem(stack)) {
            event.getItem().setItemStack(createPoopItem());
            notifyPunishment(player, stack);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPotionEffect(EntityPotionEffectEvent event) {
        if (!enabledModule) return;
        if (event.getCause() == EntityPotionEffectEvent.Cause.PLUGIN) return;
        if (!(event.getEntity() instanceof Player player)) return;
        if (player.hasPermission(BYPASS_ITEM_PERM)) return;

        PotionEffect newEffect = event.getNewEffect();
        if (newEffect != null && isIllegalEffect(newEffect)) {
            event.setCancelled(true);
            notifyPunishment(player, new ItemStack(Material.POTION));
            Bukkit.getScheduler().runTask(this, () -> {
                if (!player.isOnline()) return;
                player.getInventory().addItem(createPoopItem());
                player.updateInventory();
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();

        Bukkit.getScheduler().runTaskLater(this, () -> checkClientEnvironment(player), 15L);

        if (enabledModule && !player.hasPermission(BYPASS_ITEM_PERM)) {
            Bukkit.getScheduler().runTask(this, () -> {
                sanitizeInventory(player);
                sanitizeActiveEffects(player);
            });
        }
    }
    private void sanitizeInventory(Player player) {
        if (!player.isOnline()) return;
        PlayerInventory inv = player.getInventory();
        ItemStack firstIllegal = null;

        ItemStack[] contents = inv.getContents();
        for (int i = 0; i < contents.length; i++) {
            if (isIllegalItem(contents[i])) {
                if (firstIllegal == null) {
                    firstIllegal = contents[i].clone();
                }
                contents[i] = createPoopItem();
            }
        }
        if (firstIllegal != null) {
            inv.setContents(contents);
            notifyPunishment(player, firstIllegal);
            player.updateInventory();
        }
    }

    private void sanitizeActiveEffects(Player player) {
        if (!player.isOnline()) return;
        if (isEssentialsVanished(player)) return;

        boolean removedAny = false;
        for (PotionEffect effect : List.copyOf(player.getActivePotionEffects())) {
            if (isIllegalEffect(effect)) {
                player.removePotionEffect(effect.getType());
                removedAny = true;
            }
        }
        if (removedAny) {
            player.getInventory().addItem(createPoopItem());
            notifyPunishment(player, new ItemStack(Material.POTION));
            player.updateInventory();
        }
    }

    private boolean isEssentialsVanished(Player player) {
        for (MetadataValue meta : player.getMetadata("vanished")) {
            if (meta.asBoolean()) {
                return true;
            }
        }
        return false;
    }

    private boolean isIllegalEffect(PotionEffect effect) {
        if (effect.isInfinite() || effect.getDuration() > 20 * 60 * 100) {
            return true;
        }
        PotionEffectType type = effect.getType();
        int amp = effect.getAmplifier();

        if (type.equals(PotionEffectType.INVISIBILITY)
                || type.equals(PotionEffectType.NIGHT_VISION)
                || type.equals(PotionEffectType.WATER_BREATHING)
                || type.equals(PotionEffectType.FIRE_RESISTANCE)
                || type.equals(PotionEffectType.BLINDNESS)
                || type.equals(PotionEffectType.DARKNESS)
                || type.equals(PotionEffectType.NAUSEA)
                || type.equals(PotionEffectType.GLOWING)
                || type.equals(PotionEffectType.SLOW_FALLING)
                || type.equals(PotionEffectType.DOLPHINS_GRACE)
                || type.equals(PotionEffectType.CONDUIT_POWER)) {
            return amp > 0;
        }

        if (type.equals(PotionEffectType.HERO_OF_THE_VILLAGE)
                || type.equals(PotionEffectType.BAD_OMEN)) {
            return amp > 4;
        }

        return amp > 3;
    }

    private boolean isIllegalItem(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return false;
        }
        if (whitelistedMaterials.contains(item.getType())) {
            return false;
        }

        Material type = item.getType();
        if (type == Material.COMMAND_BLOCK
                || type == Material.CHAIN_COMMAND_BLOCK
                || type == Material.REPEATING_COMMAND_BLOCK
                || type == Material.COMMAND_BLOCK_MINECART
                || type == Material.STRUCTURE_BLOCK
                || type == Material.STRUCTURE_VOID
                || type == Material.JIGSAW
                || type == Material.DEBUG_STICK
                || type == Material.LIGHT) {
            return true;
        }

        if (item.hasData(DataComponentTypes.UNBREAKABLE)
                || (type != Material.ELYTRA && item.hasData(DataComponentTypes.GLIDER))) {
            return true;
        }

        if (blockInvalidEnchants) {
            if (checkEnchantmentMap(item, item.getData(DataComponentTypes.ENCHANTMENTS), false)) return true;
            if (checkEnchantmentMap(item, item.getData(DataComponentTypes.STORED_ENCHANTMENTS), true)) return true;
        }

        if (blockCustomAttributes) {
            ItemAttributeModifiers modifiers = item.getData(DataComponentTypes.ATTRIBUTE_MODIFIERS);
            if (modifiers != null && !modifiers.modifiers().isEmpty()) {
                var defaultModifiers = item.getType().getDefaultAttributeModifiers();
                for (ItemAttributeModifiers.Entry entry : modifiers.modifiers()) {
                    var mod = entry.modifier();
                    boolean isVanillaDefault = defaultModifiers.get(entry.attribute()).stream()
                            .anyMatch(def -> def.getKey().equals(mod.getKey())
                                    && def.getOperation() == mod.getOperation()
                                    && Double.compare(def.getAmount(), mod.getAmount()) == 0);
                    if (isVanillaDefault) {
                        continue;
                    }
                    double amount = Math.abs(mod.getAmount());
                    if (amount > maxAttributeAmount) {
                        return true;
                    }
                }
            }
        }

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

    private boolean checkEnchantmentMap(ItemStack item, ItemEnchantments enchantments, boolean isStoredBook) {
        if (enchantments == null || enchantments.enchantments().isEmpty()) {
            return false;
        }
        Map<Enchantment, Integer> map = enchantments.enchantments();
        for (Map.Entry<Enchantment, Integer> entry : map.entrySet()) {
            Enchantment ench = entry.getKey();
            int level = entry.getValue();
            if (level < 1 || level > ench.getMaxLevel()) {
                return true;
            }
            if (!isStoredBook && !ench.canEnchantItem(item)) {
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

    private void notifyPunishment(Player player, ItemStack item) {
        player.sendMessage(MM.deserialize("<#6E472B><bold>[MCRW]</bold> <red>Читерские предметы запрещены! Держите <bold>Какашку</bold>."));
        player.playSound(player.getLocation(), Sound.ENTITY_SLIME_SQUISH, 1.0f, 0.6f);

        String itemName = (item != null && !item.getType().isAir()) ? item.getType().name() : "UNKNOWN";
        getLogger().warning("Игрок " + player.getName() + " пытался использовать запрещённый предмет (" + itemName + ") — заменено на Какашку!");

        Component adminAlert = MM.deserialize("<#6E472B><bold>[MCRW-SentryFix]</bold> <yellow>" + player.getName()
                + " <gray>попытался использовать чит-предмет <red>" + itemName + "<gray>!");
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.hasPermission("sentryfix.admin") && !online.equals(player)) {
                online.sendMessage(adminAlert);
            }
        }
    }
}
