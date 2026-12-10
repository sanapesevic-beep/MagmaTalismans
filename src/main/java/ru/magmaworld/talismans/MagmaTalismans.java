package ru.magmaworld.talismans;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.EntityEffect;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

public class MagmaTalismans extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    private final MiniMessage mm = MiniMessage.miniMessage();
    private NamespacedKey talismanKey;
    private final Map<String, String> anvilRecipes = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        talismanKey = new NamespacedKey(this, "talisman_id");
        loadAnvilRecipes();

        Bukkit.getPluginManager().registerEvents(this, this);
        if (getCommand("talisman") != null) {
            getCommand("talisman").setExecutor(this);
            getCommand("talisman").setTabCompleter(this);
        }

        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                ItemStack offHand = player.getInventory().getItemInOffHand();
                String id = getTalismanId(offHand);
                if (id == null) continue;

                List<String> effects = getConfig().getStringList("talismans." + id + ".effects");
                for (String effStr : effects) {
                    String[] parts = effStr.split(":");
                    if (parts.length != 2) continue;
                    NamespacedKey key = NamespacedKey.minecraft(parts[0].toLowerCase(Locale.ROOT));
                    PotionEffectType type = Registry.POTION_EFFECT_TYPE.get(key);
                    if (type != null) {
                        int amp = Math.max(0, Integer.parseInt(parts[1]) - 1);
                        player.addPotionEffect(new PotionEffect(type, 50, amp, true, false, false));
                    }
                }
            }
        }, 20L, 20L);
    }

    private void loadAnvilRecipes() {
        anvilRecipes.clear();
        List<String> list = getConfig().getStringList("anvil.combinations");
        for (String line : list) {
            String[] eq = line.split("=");
            if (eq.length != 2) continue;
            String[] parts = eq[0].split("\\+");
            if (parts.length != 2) continue;

            String id1 = parts[0].trim();
            String id2 = parts[1].trim();
            String res = eq[1].trim();

            anvilRecipes.put(id1 + "+" + id2, res);
            anvilRecipes.put(id2 + "+" + id1, res);
        }
    }

    public @Nullable String getTalismanId(@Nullable ItemStack item) {
        if (item == null || item.getType() == Material.AIR || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(talismanKey, PersistentDataType.STRING);
    }
        public @Nullable ItemStack createTalisman(String id) {
        ConfigurationSection sec = getConfig().getConfigurationSection("talismans." + id);
        if (sec == null) return null;

        String matName = sec.getString("material", "TOTEM_OF_UNDYING").toUpperCase(Locale.ROOT);
        Material mat = Material.matchMaterial(matName);
        if (mat == null) mat = Material.TOTEM_OF_UNDYING;

        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return null;

        meta.displayName(mm.deserialize("<!italic>" + sec.getString("name", id)));
        List<Component> lore = sec.getStringList("lore").stream()
                .map(line -> mm.deserialize("<!italic>" + line))
                .collect(Collectors.toList());
        meta.lore(lore);

        if (sec.contains("custom-model-data")) {
            meta.setCustomModelData(sec.getInt("custom-model-data"));
        }
        meta.setEnchantmentGlintOverride(sec.getBoolean("glow", true));
        meta.getPersistentDataContainer().set(talismanKey, PersistentDataType.STRING, id);

        ConfigurationSection attr = sec.getConfigurationSection("attributes");
        if (attr != null) {
            addAttr(meta, Attribute.ATTACK_DAMAGE, id + "_dmg", attr.getDouble("damage", 0.0), AttributeModifier.Operation.ADD_NUMBER);
            addAttr(meta, Attribute.MAX_HEALTH, id + "_hp", attr.getDouble("health", 0.0), AttributeModifier.Operation.ADD_NUMBER);
            addAttr(meta, Attribute.ARMOR, id + "_arm", attr.getDouble("armor", 0.0), AttributeModifier.Operation.ADD_NUMBER);
            addAttr(meta, Attribute.ATTACK_SPEED, id + "_aspd", attr.getDouble("attack-speed-percent", 0.0) / 100.0, AttributeModifier.Operation.MULTIPLY_SCALAR_1);
            addAttr(meta, Attribute.MOVEMENT_SPEED, id + "_mspd", attr.getDouble("movement-speed-percent", 0.0) / 100.0, AttributeModifier.Operation.MULTIPLY_SCALAR_1);
        }

        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        item.setItemMeta(meta);
        return item;
    }

    private void addAttr(ItemMeta meta, Attribute attr, String key, double val, AttributeModifier.Operation op) {
        if (val != 0.0) {
            meta.addAttributeModifier(attr, new AttributeModifier(new NamespacedKey(this, key), val, op, EquipmentSlotGroup.OFFHAND));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFatalDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (player.getHealth() - event.getFinalDamage() > 0) return;
        if (event.getCause() == EntityDamageEvent.DamageCause.VOID || event.getCause() == EntityDamageEvent.DamageCause.SUICIDE) return;

        ItemStack main = player.getInventory().getItemInMainHand();
        ItemStack off = player.getInventory().getItemInOffHand();
        String mainId = getTalismanId(main);
        String offId = getTalismanId(off);

        ItemStack use = null;
        boolean isMain = false;
        if (mainId != null && getConfig().getBoolean("talismans." + mainId + ".totem-pop", true)) {
            use = main;
            isMain = true;
        } else if (offId != null && getConfig().getBoolean("talismans." + offId + ".totem-pop", true)) {
            use = off;
        }
        if (use == null) return;

        event.setCancelled(true);
        if (use.getAmount() > 1) {
            use.setAmount(use.getAmount() - 1);
        } else if (isMain) {
            player.getInventory().setItemInMainHand(null);
        } else {
            player.getInventory().setItemInOffHand(null);
        }

        player.setHealth(1.0);
        player.getActivePotionEffects().forEach(eff -> player.removePotionEffect(eff.getType()));
        player.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 900, 1));
        player.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 100, 1));
        player.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 800, 0));
        player.playEffect(EntityEffect.TOTEM_RESURRECT);
    }

    @EventHandler
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        AnvilInventory inv = event.getInventory();
        String id1 = getTalismanId(inv.getFirstItem());
        String id2 = getTalismanId(inv.getSecondItem());
        if (id1 == null && id2 == null) return;

        if (id1 == null || id2 == null
                || getConfig().getBoolean("talismans." + id1 + ".max-tier", false)
                || getConfig().getBoolean("talismans." + id2 + ".max-tier", false)) {
            event.setResult(null);
            return;
        }

        String resId = anvilRecipes.get(id1 + "+" + id2);
        ItemStack resItem = resId != null ? createTalisman(resId) : null;
        if (resItem == null) {
            event.setResult(null);
            return;
        }

        inv.setRepairCost(getConfig().getInt("anvil.combine-cost", 20));
        event.setResult(resItem);
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission("magmatalismans.admin")) {
            sender.sendMessage(mm.deserialize(getConfig().getString("messages.no-perm", "<red>Нет прав!</red>")));
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            loadAnvilRecipes();
            sender.sendMessage(mm.deserialize(getConfig().getString("messages.reloaded", "<green>Перезагружено!</green>")));
            return true;
        }
        if (args.length >= 3 && args[0].equalsIgnoreCase("give")) {
            Player target = Bukkit.getPlayerExact(args[1]);
            ItemStack talisman = createTalisman(args[2]);
            if (target == null || talisman == null) {
                sender.sendMessage(mm.deserialize(getConfig().getString("messages.not-found", "<red>Не найдено!</red>")));
                return true;
            }
            if (args.length >= 4) {
                try { talisman.setAmount(Math.max(1, Integer.parseInt(args[3]))); } catch (NumberFormatException ignored) {}
            }
            target.getInventory().addItem(talisman);
            sender.sendMessage(mm.deserialize(getConfig().getString("messages.given", "<green>Выдано!</green>")
                    .replace("%talisman%", args[2]).replace("%player%", target.getName())));
            return true;
        }
        sender.sendMessage(mm.deserialize("<gray>Использование: <white>/talisman give <игрок> <id> [кол-во]</white> или <white>/talisman reload</white></gray>"));
        return true;
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (!sender.hasPermission("magmatalismans.admin")) return Collections.emptyList();
        if (args.length == 1) return List.of("give", "reload").stream().filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).collect(Collectors.toList());
        if (args.length == 2 && args[0].equalsIgnoreCase("give")) return Bukkit.getOnlinePlayers().stream().map(Player::getName).filter(s -> s.toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))).collect(Collectors.toList());
        if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            ConfigurationSection sec = getConfig().getConfigurationSection("talismans");
            return sec == null ? Collections.emptyList() : sec.getKeys(false).stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(args[2].toLowerCase(Locale.ROOT))).collect(Collectors.toList());
        }
        return Collections.emptyList();
    }
}
