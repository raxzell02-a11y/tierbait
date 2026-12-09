package id.my.javrock.tierbait;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;

public final class JavrockTierBait extends JavaPlugin implements Listener, TabCompleter {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private NamespacedKey rodTierKey;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Plugin jf = Bukkit.getPluginManager().getPlugin("JavrockFish");
        this.rodTierKey = new NamespacedKey(jf != null ? jf : this, "rod_tier");

        Bukkit.getPluginManager().registerEvents(this, this);
        if (getCommand("tierbait") != null) {
            getCommand("tierbait").setExecutor(this);
            getCommand("tierbait").setTabCompleter(this);
        }

        getLogger().info("JavrockTierBait aktif! Mendukung deteksi umpan JavrockFish (termasuk small caps).");
    }

    public int detectRodTier(ItemStack rod) {
        if (rod == null || rod.getType() != Material.FISHING_ROD) {
            return 1;
        }
        ItemMeta meta = rod.getItemMeta();
        if (meta == null) {
            return 1;
        }

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        for (NamespacedKey key : pdc.getKeys()) {
            if (key.getKey().contains("tier") && pdc.has(key, PersistentDataType.INTEGER)) {
                Integer val = pdc.get(key, PersistentDataType.INTEGER);
                if (val != null && val >= 1 && val <= 4) {
                    return val;
                }
            }
        }

        String plainName = meta.hasDisplayName()
                ? PlainTextComponentSerializer.plainText().serialize(meta.displayName()).toLowerCase()
                : "";
        List<Component> lore = meta.lore();
        StringBuilder sb = new StringBuilder();
        if (lore != null) {
            for (Component line : lore) {
                sb.append(PlainTextComponentSerializer.plainText().serialize(line).toLowerCase()).append(" ");
            }
        }
        String combined = plainName + " " + sb;

        if (combined.contains("mythical") || combined.contains("tier 4") || combined.contains("ᴛɪᴇʀ 4")) {
            return 4;
        }
        if (combined.contains("berlian") || combined.contains("tier 3") || combined.contains("ᴛɪᴇʀ 3")) {
            return 3;
        }
        if (combined.contains("besi") || combined.contains("tier 2") || combined.contains("ᴛɪᴇʀ 2")) {
            return 2;
        }
        return 1;
    }

    public int getBaitCostForRod(ItemStack rod) {
        if (!getConfig().getBoolean("settings.enabled", true)) {
            return 0;
        }
        int tier = detectRodTier(rod);
        int defaultCost = switch (tier) {
            case 2 -> 2;
            case 3 -> 3;
            case 4 -> 4;
            default -> 1;
        };
        return Math.max(0, getConfig().getInt("settings.bait-cost-by-rod-tier." + tier, defaultCost));
    }

    public boolean isBaitItem(ItemStack stack) {
        if (stack == null || stack.getType() == Material.AIR || stack.getAmount() <= 0) {
            return false;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return false;
        }

        // Cek semua PDC key milik JavrockFish yang berkaitan dengan bait/umpan
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        for (NamespacedKey key : pdc.getKeys()) {
            if (key.getNamespace().equalsIgnoreCase("javrockfish")) {
                String k = key.getKey().toLowerCase();
                if (k.contains("bait") || k.contains("umpan")) {
                    return true;
                }
            }
        }

        // Cek nama item (mendukung huruf normal maupun small caps JavrockFish)
        if (meta.hasDisplayName()) {
            String plain = PlainTextComponentSerializer.plainText().serialize(meta.displayName()).toLowerCase();
            if (plain.contains("umpan") || plain.contains("ᴜᴍᴘᴀɴ")
                    || plain.contains("bait") || plain.contains("ʙᴀɪᴛ")) {
                return true;
            }
        }

        // Cek lore item bila ada kata umpan/bait
        if (meta.lore() != null) {
            for (Component line : meta.lore()) {
                String plainLine = PlainTextComponentSerializer.plainText().serialize(line).toLowerCase();
                if (plainLine.contains("umpan") || plainLine.contains("ᴜᴍᴘᴀɴ")
                        || plainLine.contains("bait") || plainLine.contains("ʙᴀɪᴛ")) {
                    return true;
                }
            }
        }

        return false;
    }

    public int countTotalBait(Player player) {
        int total = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack item = player.getInventory().getItem(i);
            if (isBaitItem(item)) {
                total += item.getAmount();
            }
        }
        ItemStack offhand = player.getInventory().getItemInOffHand();
        if (isBaitItem(offhand)) {
            total += offhand.getAmount();
        }
        return total;
    }

    public boolean consumeBait(Player player, int amount) {
        if (amount <= 0) {
            return true;
        }
        if (countTotalBait(player) < amount) {
            return false;
        }

        int remaining = amount;

        ItemStack offhand = player.getInventory().getItemInOffHand();
        if (isBaitItem(offhand)) {
            int take = Math.min(remaining, offhand.getAmount());
            int left = offhand.getAmount() - take;
            player.getInventory().setItemInOffHand(left <= 0 ? null : offhand.asQuantity(left));
            remaining -= take;
        }

        for (int i = 0; i < 36 && remaining > 0; i++) {
            ItemStack item = player.getInventory().getItem(i);
            if (isBaitItem(item)) {
                int take = Math.min(remaining, item.getAmount());
                int left = item.getAmount() - take;
                player.getInventory().setItem(i, left <= 0 ? null : item.asQuantity(left));
                remaining -= take;
            }
        }
        return remaining == 0;
    }

    private Component formatMessage(String key, int tier, int needed, int current) {
        String prefix = getConfig().getString("messages.prefix", "");
        String raw = getConfig().getString("messages." + key, "")
                .replace("%tier%", String.valueOf(tier))
                .replace("%needed%", String.valueOf(needed))
                .replace("%current%", String.valueOf(current));
        return MINI_MESSAGE.deserialize(prefix + raw);
    }

    // Jalan pada LOWEST sebelum JavrockFish memproses 1 umpan dasar
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlayerFishCast(PlayerFishEvent event) {
        if (event.getState() != PlayerFishEvent.State.FISHING) {
            return;
        }

        Player player = event.getPlayer();
        EquipmentSlot hand = event.getHand() != null ? event.getHand() : EquipmentSlot.HAND;
        ItemStack rod = (hand == EquipmentSlot.OFF_HAND)
                ? player.getInventory().getItemInOffHand()
                : player.getInventory().getItemInMainHand();

        int tier = detectRodTier(rod);
        int totalNeeded = getBaitCostForRod(rod);
        if (totalNeeded <= 1) {
            return;
        }

        // JavrockFish sudah mengurangi 1 umpan dasar saat consume-bait-on-cast: true
        boolean jfInstalled = Bukkit.getPluginManager().getPlugin("JavrockFish") != null;
        int extraToConsume = jfInstalled ? (totalNeeded - 1) : totalNeeded;

        int current = countTotalBait(player);
        if (current < totalNeeded) {
            event.setCancelled(true);
            player.sendMessage(formatMessage("not-enough-bait", tier, totalNeeded, current));
            return;
        }

        if (extraToConsume > 0 && !consumeBait(player, extraToConsume)) {
            event.setCancelled(true);
            player.sendMessage(formatMessage("consume-failed", tier, totalNeeded, current));
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("tierbait")) {
            return false;
        }
        if (!sender.hasPermission("javrocktierbait.admin")) {
            sender.sendMessage(formatMessage("no-permission", 0, 0, 0));
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            sender.sendMessage(formatMessage("reloaded", 0, 0, 0));
            return true;
        }
        sender.sendMessage(formatMessage("usage", 0, 0, 0));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && sender.hasPermission("javrocktierbait.admin")) {
            List<String> list = new ArrayList<>(List.of("reload"));
            list.removeIf(s -> !s.startsWith(args[0].toLowerCase()));
            return list;
        }
        return List.of();
    }
}
