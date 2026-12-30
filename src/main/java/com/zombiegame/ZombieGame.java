package com.zombiegame;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class ZombieGame extends JavaPlugin implements Listener {

    private static final LegacyComponentSerializer LEGACY_SERIALIZER = LegacyComponentSerializer.legacySection();

    private File dataFile;
    private FileConfiguration dataConfig;

    // Area Editor drafts
    private final Map<UUID, Location> areaPos1Map = new HashMap<>();
    private final Map<UUID, Location> areaPos2Map = new HashMap<>();

    // Spawn room auto-link toggle per player (null = not toggled / defaults to "default")
    private final Map<UUID, String> selectedRoomByPlayer = new HashMap<>();

    // Room Creator barricade drafts per player so each barricade stays separate
    private final Map<UUID, BarricadeDraft> barricadeDrafts = new HashMap<>();

    // Players currently in Barricade Remover mode
    private final Set<UUID> barricadeRemoverActive = new HashSet<>();

    private record BarricadeDraft(Location pos1, Location pos2) {
        BarricadeDraft withPos1(Location p1) {
            return new BarricadeDraft(p1, this.pos2);
        }

        BarricadeDraft withPos2(Location p2) {
            return new BarricadeDraft(this.pos1, p2);
        }
    }

    @Override
    public void onEnable() {
        setupDataFile();
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("ZombieGame enabled!");
    }

    @Override
    public void onDisable() {
        saveData();
    }

    private void setupDataFile() {
        if (!getDataFolder().exists() && !getDataFolder().mkdirs()) {
            getLogger().warning("Could not create ZombieGame data folder!");
        }
        dataFile = new File(getDataFolder(), "data.yml");
        if (!dataFile.exists()) {
            try {
                if (!dataFile.createNewFile()) {
                    getLogger().warning("Could not create data.yml!");
                }
            } catch (IOException e) {
                getLogger().severe("Failed creating data.yml: " + e.getMessage());
            }
        }
        dataConfig = YamlConfiguration.loadConfiguration(dataFile);
    }

    private void saveData() {
        try {
            dataConfig.save(dataFile);
        } catch (IOException e) {
            getLogger().severe("Failed saving data.yml: " + e.getMessage());
        }
    }

    private ItemStack createTool(Material mat, String coloredName, List<String> loreLines) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(LEGACY_SERIALIZER.deserialize(coloredName));
            if (loreLines != null && !loreLines.isEmpty()) {
                List<Component> lore = new ArrayList<>();
                for (String line : loreLines) {
                    lore.add(LEGACY_SERIALIZER.deserialize(line));
                }
                meta.lore(lore);
            }
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack createRoomCreatorTool(boolean removerMode) {
        if (removerMode) {
            return createTool(
                    Material.IRON_AXE,
                    "§c§lBarricade Remover",
                    List.of("§7Right-click a barricade block to remove it", "§8Mode: Remover Active")
            );
        }
        return createTool(
                Material.IRON_AXE,
                "§eRoom Creator",
                List.of("§7Left-click: Barricade Pos1", "§7Right-click: Barricade Pos2", "§8Mode: Creator")
        );
    }

    private String getPlainItemName(ItemStack item) {
        if (item == null || !item.hasItemMeta() || item.getItemMeta().displayName() == null) {
            return "";
        }
        return PlainTextComponentSerializer.plainText().serialize(item.getItemMeta().displayName());
    }

    private boolean isRoomCreatorOrRemover(ItemStack item) {
        if (item == null || item.getType() != Material.IRON_AXE) return false;
        String plain = getPlainItemName(item);
        return plain.contains("Room Creator") || plain.contains("Barricade Remover");
    }

    private BoundingBox toBox(Location a, Location b) {
        return BoundingBox.of(
                a.getBlockX(), a.getBlockY(), a.getBlockZ(),
                b.getBlockX() + 1.0, b.getBlockY() + 1.0, b.getBlockZ() + 1.0
        );
    }

    private String findOverlappingArea(String worldName, BoundingBox candidate) {
        ConfigurationSection areasSec = dataConfig.getConfigurationSection("areas");
        if (areasSec == null) return null;

        for (String areaId : areasSec.getKeys(false)) {
            String w = areasSec.getString(areaId + ".world");
            if (!worldName.equals(w)) continue;

            Location p1 = parseCoords(Bukkit.getWorld(w), areasSec.getString(areaId + ".pos1"));
            Location p2 = parseCoords(Bukkit.getWorld(w), areasSec.getString(areaId + ".pos2"));
            if (p1 == null || p2 == null) continue;

            BoundingBox existingBox = toBox(p1, p2);
            if (existingBox.overlaps(candidate)) {
                return areaId;
            }
        }
        return null;
    }

    private Location parseCoords(World world, String raw) {
        if (world == null || raw == null) return null;
        String[] parts = raw.split(",");
        if (parts.length != 3) return null;
        try {
            int x = Integer.parseInt(parts[0].trim());
            int y = Integer.parseInt(parts[1].trim());
            int z = Integer.parseInt(parts[2].trim());
            return new Location(world, x, y, z);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String formatCoords(Location loc) {
        return loc.getBlockX() + "," + loc.getBlockY() + "," + loc.getBlockZ();
    }

    private void sendHelp(Player player) {
        player.sendMessage("§8§m---------------------------------------------");
        player.sendMessage("§c§lZombieGame §7- §fSetup Commands & Tools");
        player.sendMessage("§8§m---------------------------------------------");
        player.sendMessage("§6§lArea Commands");
        player.sendMessage(" §e/area set §7- Save area from Pos1/Pos2 (blocks overlaps)");
        player.sendMessage(" §e/area remove §7- Remove all existing areas");

        player.sendMessage("§6§lSpawns & Room Linking");
        player.sendMessage(" §e/zombie spawns §7- List saved zombie spawns and rooms");
        player.sendMessage(" §e/zombie spawns clear §7- Remove every existing spawn");
        player.sendMessage(" §e/room select <room|off> §7- Auto-link new spawns to a room (or turn off)");

        player.sendMessage("§6§lRooms & Barricades");
        player.sendMessage(" §e/room create <room_name> <price> §7- Save current barricade & reset draft");
        player.sendMessage(" §e/barricade remover [off] §7- Toggle Barricade Remover axe on/off");

        player.sendMessage("§6§lTools & General");
        player.sendMessage(" §e/tools all §7- Give setup tools");
        player.sendMessage(" §e/zombiegame help §7- Show this help menu");
        player.sendMessage("§8§m---------------------------------------------");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Players only!");
            return true;
        }

        String commandName = cmd.getName().toLowerCase();

        if (commandName.equals("zombiegame")) {
            if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
                sendHelp(player);
            } else {
                player.sendMessage("§eUsage: /zombiegame help");
            }
            return true;
        }

        if (commandName.equals("tools")) {
            if (args.length > 0 && args[0].equalsIgnoreCase("all")) {
                player.getInventory().addItem(
                        createTool(Material.BLAZE_ROD, "§6Area Editor", List.of("§7Left: Pos1 | Right: Pos2")),
                        createTool(Material.BRUSH, "§aSpawn Selector", List.of("§7Click block to toggle spawn")),
                        createRoomCreatorTool(barricadeRemoverActive.contains(player.getUniqueId()))
                );
                player.sendMessage("§aGiven setup tools! Use §e/zombiegame help §afor all commands.");
            } else {
                player.sendMessage("§eUsage: /tools all");
            }
            return true;
        }

        if (commandName.equals("area")) {
            if (args.length == 0) {
                player.sendMessage("§eUsage: /area <set|remove>");
                return true;
            }

            if (args[0].equalsIgnoreCase("set")) {
                Location p1 = areaPos1Map.get(player.getUniqueId());
                Location p2 = areaPos2Map.get(player.getUniqueId());
                if (p1 == null || p2 == null || p1.getWorld() == null || !p1.getWorld().equals(p2.getWorld())) {
                    player.sendMessage("§cSet both Pos1 (Left-click) and Pos2 (Right-click) in the same world first!");
                    return true;
                }

                BoundingBox candidate = toBox(p1, p2);
                String conflict = findOverlappingArea(p1.getWorld().getName(), candidate);
                if (conflict != null) {
                    player.sendMessage("§cCannot save area! It overlaps with existing area §e" + conflict + "§c.");
                    return true;
                }

                ConfigurationSection areasSec = dataConfig.getConfigurationSection("areas");
                int nextIndex = (areasSec == null) ? 1 : areasSec.getKeys(false).size() + 1;
                String areaKey = "area_" + nextIndex;
                while (dataConfig.contains("areas." + areaKey)) {
                    nextIndex++;
                    areaKey = "area_" + nextIndex;
                }

                dataConfig.set("areas." + areaKey + ".world", p1.getWorld().getName());
                dataConfig.set("areas." + areaKey + ".pos1", formatCoords(p1));
                dataConfig.set("areas." + areaKey + ".pos2", formatCoords(p2));
                saveData();

                areaPos1Map.remove(player.getUniqueId());
                areaPos2Map.remove(player.getUniqueId());
                player.sendMessage("§aSaved §e" + areaKey + " §awith no overlaps!");
                return true;
            }

            if (args[0].equalsIgnoreCase("remove")) {
                dataConfig.set("areas", null);
                dataConfig.set("play-area", null); // Clean up legacy key if present
                areaPos1Map.remove(player.getUniqueId());
                areaPos2Map.remove(player.getUniqueId());
                saveData();
                player.sendMessage("§aRemoved all existing areas!");
                return true;
            }

            player.sendMessage("§eUsage: /area <set|remove>");
            return true;
        }

        if (commandName.equals("zombie")) {
            if (args.length > 0 && args[0].equalsIgnoreCase("spawns")) {
                if (args.length > 1 && (args[1].equalsIgnoreCase("clear") || args[1].equalsIgnoreCase("removeall"))) {
                    ConfigurationSection sec = dataConfig.getConfigurationSection("spawns");
                    if (sec != null) {
                        for (String key : sec.getKeys(false)) {
                            World w = Bukkit.getWorld(sec.getString(key + ".world", ""));
                            Location loc = parseCoords(w, key.replace("_", ","));
                            String origName = sec.getString(key + ".original-block", "STONE");
                            Material origMat = Material.matchMaterial(origName);
                            if (loc != null && origMat != null) {
                                loc.getBlock().setType(origMat);
                            }
                        }
                    }
                    dataConfig.set("spawns", null);
                    saveData();
                    player.sendMessage("§aRemoved every existing zombie spawn!");
                    return true;
                }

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
                player.sendMessage("§eUsage: /zombie spawns [clear]");
            }
            return true;
        }

        if (commandName.equals("room")) {
            if (args.length == 0) {
                player.sendMessage("§eUsage: /room <select|create> ...");
                return true;
            }

            if (args[0].equalsIgnoreCase("select")) {
                if (args.length < 2) {
                    String active = selectedRoomByPlayer.get(player.getUniqueId());
                    player.sendMessage("§eActive room link: §f" + (active == null ? "OFF (default)" : active));
                    player.sendMessage("§eUsage: /room select <room_name|off>");
                    return true;
                }

                if (args[1].equalsIgnoreCase("off") || args[1].equalsIgnoreCase("none") || args[1].equalsIgnoreCase("clear")) {
                    selectedRoomByPlayer.remove(player.getUniqueId());
                    player.sendMessage("§aRoom auto-link toggled §cOFF§a. New spawns will use §fdefault §aunless selected again.");
                    return true;
                }

                String roomName = args[1];
                selectedRoomByPlayer.put(player.getUniqueId(), roomName);
                player.sendMessage("§aRoom auto-link toggled §2ON §afor room §e" + roomName + "§a. Every new spawn will link to it until toggled off.");
                return true;
            }

            if (args[0].equalsIgnoreCase("create")) {
                if (args.length < 3) {
                    player.sendMessage("§eUsage: /room create <room_name> <price>");
                    return true;
                }

                BarricadeDraft draft = barricadeDrafts.get(player.getUniqueId());
                if (draft == null || draft.pos1() == null || draft.pos2() == null
                        || draft.pos1().getWorld() == null || !draft.pos1().getWorld().equals(draft.pos2().getWorld())) {
                    player.sendMessage("§cSet both Barricade Pos1 (Left-click) and Pos2 (Right-click) with the Room Creator first!");
                    return true;
                }

                int price;
                try {
                    price = Integer.parseInt(args[2]);
                    if (price < 0) {
                        player.sendMessage("§cPrice cannot be negative.");
                        return true;
                    }
                } catch (NumberFormatException e) {
                    player.sendMessage("§cPrice must be a valid number.");
                    return true;
                }

                String roomName = args[1];
                ConfigurationSection barSec = dataConfig.getConfigurationSection("barricades");
                int nextId = (barSec == null) ? 1 : barSec.getKeys(false).size() + 1;
                String barKey = "barricade_" + nextId;
                while (dataConfig.contains("barricades." + barKey)) {
                    nextId++;
                    barKey = "barricade_" + nextId;
                }

                dataConfig.set("barricades." + barKey + ".room", roomName);
                dataConfig.set("barricades." + barKey + ".price", price);
                dataConfig.set("barricades." + barKey + ".world", draft.pos1().getWorld().getName());
                dataConfig.set("barricades." + barKey + ".pos1", formatCoords(draft.pos1()));
                dataConfig.set("barricades." + barKey + ".pos2", formatCoords(draft.pos2()));
                saveData();

                // Clear draft so starting a new barricade never overwrites this one
                barricadeDrafts.remove(player.getUniqueId());
                player.sendMessage("§aSaved §e" + barKey + " §afor room §e" + roomName + " §a(Price: §6" + price + "§a). Draft reset for next barricade.");
                return true;
            }

            player.sendMessage("§eUsage: /room <select|create> ...");
            return true;
        }

        if (commandName.equals("barricade")) {
            if (args.length > 0 && args[0].equalsIgnoreCase("remover")) {
                boolean turnOff = args.length > 1 && (args[1].equalsIgnoreCase("off") || args[1].equalsIgnoreCase("stop"));

                if (turnOff) {
                    barricadeRemoverActive.remove(player.getUniqueId());
                    syncPlayerHeldAxe(player, false);
                    player.sendMessage("§aBarricade Remover toggled §cOFF§a. Back to regular Room Creator.");
                    return true;
                }

                barricadeRemoverActive.add(player.getUniqueId());
                if (!syncPlayerHeldAxe(player, true)) {
                    player.getInventory().addItem(createRoomCreatorTool(true));
                }
                player.sendMessage("§cBarricade Remover toggled §lON§c! Right-click a valid barricade block to remove it. Use §e/barricade remover off §cto switch back.");
                return true;
            }
            player.sendMessage("§eUsage: /barricade remover [off]");
            return true;
        }

        return true;
    }

    private boolean syncPlayerHeldAxe(Player player, boolean removerMode) {
        ItemStack held = player.getInventory().getItemInMainHand();
        if (isRoomCreatorOrRemover(held)) {
            player.getInventory().setItemInMainHand(createRoomCreatorTool(removerMode));
            return true;
        }
        return false;
    }

    private String findBarricadeAt(Block block) {
        ConfigurationSection barSec = dataConfig.getConfigurationSection("barricades");
        if (barSec == null) return null;

        for (String key : barSec.getKeys(false)) {
            String wName = barSec.getString(key + ".world");
            if (!block.getWorld().getName().equals(wName)) continue;

            Location p1 = parseCoords(block.getWorld(), barSec.getString(key + ".pos1"));
            Location p2 = parseCoords(bloc
