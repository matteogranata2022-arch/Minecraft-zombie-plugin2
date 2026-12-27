package com.bo2;

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;

public class BO2Shop extends JavaPlugin implements Listener {

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("BO2Shop enabled!");
    }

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
