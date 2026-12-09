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
    private NamespacedKey baitKey;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Plugin jf = Bukkit.getPluginManager().getPlugin("JavrockFish");
        this.rodTierKey = new NamespacedKey(jf != null ? jf : this, "rod_tier");
        this.baitKey = new NamespacedKey(jf != null ? jf : this, "fish_bait");

        Bukkit.getPluginManager().registerEvents(this, this);
        if (getCommand("tierbait") != null) {
            getCommand("tierbait").setExecutor(this);
            getCommand("tierbait").setTabCompleter(this);
        }

        getLogger().info("JavrockTierBait aktif! Konsumsi umpan per tier berjalan secara terpisah.");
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
        Integer storedTier = pdc.get(rodTierKey, PersistentDataType.INTEGER);
        if (storedTier != null && storedTier >= 1 && storedTier <= 4) {
            return storedTier;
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
        String joinedLore = sb.toString();

        if (plainName.contains("mythical") || joinedLore.contains("tier 4") || joinedLore.contains("ᴛɪᴇʀ 4")) {
            return 4;
        }
        if (plainName.contains("berlian") || joinedLore.contains("tier 3") || joinedLore.contains("ᴛɪᴇʀ 3")) {
            return 3;
        }
        if (plainName.contains("besi") || joinedLore.contains("tier 2") || joinedLore.contains("ᴛɪᴇʀ 2")) {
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
        if (meta != null && meta.getPersistentDataContainer().has(baitKey, PersistentDataType.BYTE)) {
            return true;
        }
        if (meta != null && meta.hasDisplayName()) {
            String plain = PlainTextComponentSerializer.plainText().serialize(meta.displayName()).toLowerCase();
            return plain.contains("umpan") || plain.contains("bait");
        }
        return false;
    }

    public int countTotalBait(Player player) {
        int total = 0;
        for (ItemStack item : player.getInventory().getContents()) {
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
            offhand.setAmount(offhand.getAmount() - take);
            remaining -= take;
        }

        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length && remaining > 0; i++) {
            ItemStack item = contents[i];
            if (isBaitItem(item)) {
                int take = Math.min(remaining, item.getAmount());
                int newAmount = item.getAmount() - take;
                if (newAmount <= 0) {
                    contents[i] = null;
                } else {
                    item.setAmount(newAmount);
                }
                remaining -= take;
            }
        }
        player.getInventory().setContents(contents);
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

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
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
        int needed = getBaitCostForRod(rod);
        if (needed <= 0) {
            return;
        }

        int current = countTotalBait(player);
        if (current < needed) {
            event.setCancelled(true);
            player.sendMessage(formatMessage("not-enough-bait", tier, needed, current));
            return;
        }

        if (!consumeBait(player, needed)) {
            event.setCancelled(true);
            player.sendMessage(formatMessage("consume-failed", tier, needed, current));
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
