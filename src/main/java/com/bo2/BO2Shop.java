package com.bo2;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class BO2Shop extends JavaPlugin implements Listener {

    private File dataFile;
    private FileConfiguration dataConfig;

    private final Map<UUID, Location> pos1Map = new HashMap<>();
    private final Map<UUID, Location> pos2Map = new HashMap<>();

    @Override
    public void onEnable() {
        setupDataFile();
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("BO2Shop Phase 1 enabled!");
    }

    private void setupDataFile() {
        if (!getDataFolder().exists()) {
            getDataFolder().mkdirs();
        }
        dataFile = new File(getDataFolder(), "data.yml");
        if (!dataFile.exists()) {
            try {
                dataFile.createNewFile();
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
        dataConfig = YamlConfiguration.loadConfiguration(dataFile);
    }

    private void saveData() {
        try {
            dataConfig.save(dataFile);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private ItemStack createTool(Material mat, String name) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(name));
            item.setItemMeta(meta);
        }
        return item;
    }

    private String getItemName(ItemStack item) {
        if (item == null || !item.hasItemMeta() || item.getItemMeta().displayName() == null) return "";
        return PlainTextComponentSerializer.plainText().serialize(item.getItemMeta().displayName());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Players only!");
            return true;
        }

        if (cmd.getName().equalsIgnoreCase("tools")) {
            if (args.length > 0 && args[0].equalsIgnoreCase("all")) {
                player.getInventory().addItem(
                        createTool(Material.BLAZE_ROD, "§6Area Editor"),
                        createTool(Material.BRUSH, "§aSpawn Selector")
                );
                player.sendMessage("§aGiven setup tools! Left/Right click with Area Editor, or tap blocks with Spawn Selector.");
            } else {
                player.sendMessage("§eUsage: /tools all");
            }
            return true;
        }

        if (cmd.getName().equalsIgnoreCase("area")) {
            if (args.length > 0 && args[0].equalsIgnoreCase("set")) {
                Location p1 = pos1Map.get(player.getUniqueId());
                Location p2 = pos2Map.get(player.getUniqueId());
                if (p1 == null || p2 == null || !p1.getWorld().equals(p2.getWorld())) {
                    player.sendMessage("§cSet both Pos1 (Left-click) and Pos2 (Right-click) with the Area Editor first!");
                    return true;
                }
                dataConfig.set("play-area.world", p1.getWorld().getName());
                dataConfig.set("play-area.pos1", p1.getBlockX() + "," + p1.getBlockY() + "," + p1.getBlockZ());
                dataConfig.set("play-area.pos2", p2.getBlockX() + "," + p2.getBlockY() + "," + p2.getBlockZ());
                saveData();
                player.sendMessage("§aPlay Area saved to data.yml!");
            } else {
                player.sendMessage("§eUsage: /area set");
            }
            return true;
        }

        if (cmd.getName().equalsIgnoreCase("zombie")) {
            if (args.length > 0 && args[0].equalsIgnoreCase("spawns")) {
                ConfigurationSection sec = dataConfig.getConfigurationSection("spawns");
                if (sec == null || sec.getKeys(false).isEmpty()) {
                    player.sendMessage("§cNo zombie spawns set yet! Use the Spawn Selector brush.");
                    return true;
                }
                player.sendMessage("§6=== Saved Zombie Spawns ===");
                for (String key : sec.getKeys(false)) {
                    String room = sec.getString(key + ".room", "default");
                    player.sendMessage("§a- " + key.replace("_", ", ") + " §7[Room: " + room + "]");
                }
            } else {
                player.sendMessage("§eUsage: /zombie spawns");
            }
            return true;
        }

        return true;
    }

    @EventHandler
    public void onBlockInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Block block = event.getClickedBlock();
        if (block == null) return;

        Player player = event.getPlayer();
        ItemStack item = player.getInventory().getItemInMainHand();
        String toolName = getItemName(item);

        // 1. Area Editor (Blaze Rod)
        if (item.getType() == Material.BLAZE_ROD && toolName.contains("Area Editor")) {
            event.setCancelled(true);
            if (event.getAction() == Action.LEFT_CLICK_BLOCK) {
                pos1Map.put(player.getUniqueId(), block.getLocation());
                player.sendMessage("§6Pos1 set: §f" + block.getX() + ", " + block.getY() + ", " + block.getZ());
            } else if (event.getAction() == Action.RIGHT_CLICK_BLOCK) {
                pos2Map.put(player.getUniqueId(), block.getLocation());
                player.sendMessage("§6Pos2 set: §f" + block.getX() + ", " + block.getY() + ", " + block.getZ());
            }
            return;
        }

        // 2. Spawn Selector (Brush)
        if (item.getType() == Material.BRUSH && toolName.contains("Spawn Selector")) {
            if (event.getAction() != Action.RIGHT_CLICK_BLOCK && event.getAction() != Action.LEFT_CLICK_BLOCK) return;
            event.setCancelled(true);

            String key = block.getX() + "_" + block.getY() + "_" + block.getZ();
            String path = "spawns." + key;

            if (dataConfig.contains(path)) {
                // Remove spawn and restore original block
                String origName = dataConfig.getString(path + ".original-block", "STONE");
                Material origMat = Material.matchMaterial(origName);
                block.setType(origMat != null ? origMat : Material.STONE);
                dataConfig.set(path, null);
                saveData();
                player.sendMessage("§cRemoved Zombie Spawn at " + block.getX() + ", " + block.getY() + ", " + block.getZ());
            } else {
                // Save spawn and turn block into Lime Wool
                dataConfig.set(path + ".world", block.getWorld().getName());
                dataConfig.set(path + ".room", "default");
                dataConfig.set(path + ".original-block", block.getType().name());
                saveData();
                block.setType(Material.LIME_WOOL);
                player.sendMessage("§aAdded Zombie Spawn at " + block.getX() + ", " + block.getY() + ", " + block.getZ());
            }
        }
    }

    // Keep your Villager test from earlier!
    @EventHandler
    public void onVillagerClick(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getRightClicked().getType() != EntityType.VILLAGER) return;
        if (event.getRightClicked().customName() == null) return;

        String name = PlainTextComponentSerializer.plainText().serialize(event.getRightClicked().customName());
        if (name.equalsIgnoreCase("Weapon Shop")) {
            event.setCancelled(true);
            Player player = event.getPlayer();
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "qa give " + player.getName() + " spas12");
            player.sendMessage("§aPurchased SPAS-12!");
        }
    }
}
