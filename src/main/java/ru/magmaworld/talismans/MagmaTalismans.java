package ru.magmaworld.talismans;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

public class MagmaTalismans extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    private NamespacedKey talismanKey;
    private final MiniMessage mm = MiniMessage.miniMessage();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        talismanKey = new NamespacedKey(this, "talisman_id");

        getServer().getPluginManager().registerEvents(this, this);
        if (getCommand("talisman") != null) {
            getCommand("talisman").setExecutor(this);
            getCommand("talisman").setTabCompleter(this);
        }

        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                ItemStack offHand = player.getInventory().getItemInOffHand();
                String id = getTalismanId(offHand);
                if (id != null) {
                    applyEffects(player, id);
                }
            }
        }, 20L, 20L);
    }

    private String getTalismanId(ItemStack item) {
        if (item == null || item.getType() != Material.TOTEM_OF_UNDYING || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(talismanKey, PersistentDataType.STRING);
    }

    private void applyEffects(Player player, String id) {
        List<String> effects = getConfig().getStringList("talismans." + id + ".effects");
        for (String entry : effects) {
            String[] parts = entry.split(":");
            if (parts.length == 2) {
                PotionEffectType type = PotionEffectType.getByName(parts[0].toUpperCase());
                if (type != null) {
                    int level = Integer.parseInt(parts[1]) - 1;
                    player.addPotionEffect(new PotionEffect(type, 45, Math.max(0, level), true, false, true));
                }
            }
        }
    }

    @EventHandler
    public void onTotemUse(EntityResurrectEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;

        ItemStack mainHand = player.getInventory().getItemInMainHand();
        ItemStack offHand = player.getInventory().getItemInOffHand();

        if (getTalismanId(mainHand) != null || getTalismanId(offHand) != null) {
            event.setCancelled(true);
        }
    }

    public ItemStack createTalisman(String id) {
        ConfigurationSection section = getConfig().getConfigurationSection("talismans." + id);
        if (section == null) return null;

        ItemStack item = new ItemStack(Material.TOTEM_OF_UNDYING);
        ItemMeta meta = item.getItemMeta();

        String rawName = section.getString("name", id);
        meta.displayName(mm.deserialize(rawName).decoration(TextDecoration.ITALIC, false));

        List<Component> lore = new ArrayList<>();
        for (String line : section.getStringList("lore")) {
            lore.add(mm.deserialize(line).decoration(TextDecoration.ITALIC, false));
        }
        meta.lore(lore);

        if (section.contains("custom-model-data")) {
            meta.setCustomModelData(section.getInt("custom-model-data"));
        }

        meta.getPersistentDataContainer().set(talismanKey, PersistentDataType.STRING, id);

        double damage = section.getDouble("attributes.damage", 0.0);
        double health = section.getDouble("attributes.health", 0.0);
        double attackSpeedPercent = section.getDouble("attributes.attack-speed-percent", 0.0);
        double armor = section.getDouble("attributes.armor", 0.0);

        if (damage != 0.0) {
            meta.addAttributeModifier(Attribute.ATTACK_DAMAGE, new AttributeModifier(
                    new NamespacedKey(this, id + "_damage"),
                    damage,
                    AttributeModifier.Operation.ADD_NUMBER,
                    EquipmentSlotGroup.OFFHAND
            ));
        }

        if (health != 0.0) {
            meta.addAttributeModifier(Attribute.MAX_HEALTH, new AttributeModifier(
                    new NamespacedKey(this, id + "_health"),
                    health,
                    AttributeModifier.Operation.ADD_NUMBER,
                    EquipmentSlotGroup.OFFHAND
            ));
        }

        if (attackSpeedPercent != 0.0) {
            meta.addAttributeModifier(Attribute.ATTACK_SPEED, new AttributeModifier(
                    new NamespacedKey(this, id + "_attackspeed"),
                    attackSpeedPercent / 100.0,
                    AttributeModifier.Operation.ADD_SCALAR,
                    EquipmentSlotGroup.OFFHAND
            ));
        }

        if (armor != 0.0) {
            meta.addAttributeModifier(Attribute.ARMOR, new AttributeModifier(
                    new NamespacedKey(this, id + "_armor"),
                    armor,
                    AttributeModifier.Operation.ADD_NUMBER,
                    EquipmentSlotGroup.OFFHAND
            ));
        }

        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);

        item.setItemMeta(meta);
        return item;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission("magmatalismans.admin")) {
            sender.sendMessage(mm.deserialize(getConfig().getString("messages.no-perm", "<red>Нет прав!")));
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            sender.sendMessage(mm.deserialize(getConfig().getString("messages.reloaded", "<green>Перезагружено!")));
            return true;
        }

        if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            Player target = Bukkit.getPlayer(args[1]);
            String id = args[2].toLowerCase();
            ItemStack talisman = createTalisman(id);

            if (target == null || talisman == null) {
                sender.sendMessage(mm.deserialize(getConfig().getString("messages.not-found", "<red>Не найдено!")));
                return true;
            }

            target.getInventory().addItem(talisman);
            String msg = getConfig().getString("messages.given", "")
                    .replace("%talisman%", id)
                    .replace("%player%", target.getName());
            sender.sendMessage(mm.deserialize(msg));
            return true;
        }

        sender.sendMessage(mm.deserialize("<yellow>Использование: /talisman give <игрок> <magma|terpila|chaos|pve> или /talisman reload</yellow>"));
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (!sender.hasPermission("magmatalismans.admin")) return Collections.emptyList();

        if (args.length == 1) {
            return List.of("give", "reload");
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
            return Bukkit.getOnlinePlayers().stream().map(Player::getName).collect(Collectors.toList());
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            ConfigurationSection sec = getConfig().getConfigurationSection("talismans");
            if (sec != null) {
                return new ArrayList<>(sec.getKeys(false));
            }
        }
        return Collections.emptyList();
    }
}
