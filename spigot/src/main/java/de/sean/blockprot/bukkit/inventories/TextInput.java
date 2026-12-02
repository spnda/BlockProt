/*
 * Copyright (C) 2021 - 2025 spnda
 * This file is part of BlockProt <https://github.com/spnda/BlockProt>.
 *
 * BlockProt is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * BlockProt is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with BlockProt.  If not, see <http://www.gnu.org/licenses/>.
 */

package de.sean.blockprot.bukkit.inventories;

import de.sean.blockprot.bukkit.BlockProt;
import de.sean.blockprot.bukkit.TranslationKey;
import de.sean.blockprot.bukkit.Translator;
import net.wesjd.anvilgui.AnvilGUI;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.logging.Level;

/**
 * Asks a player for a line of text. Uses an anvil GUI (AnvilGUI) when it works on the
 * running server and falls back to reading the next chat message otherwise. AnvilGUI
 * relies on server internals, so a new Minecraft version can break it before the
 * library gets updated; the chat fallback keeps these menus usable in that case.
 */
public final class TextInput implements Listener {
    private static final String CANCEL_WORD = "cancel";

    private static final Map<UUID, Function<String, Inventory>> pendingChatInputs = new ConcurrentHashMap<>();

    private static volatile boolean anvilAvailable = true;

    public static void setAnvilAvailable(final boolean available) {
        anvilAvailable = available;
    }

    /**
     * @param onComplete Receives the text the player entered. Runs on the main thread and
     *                   returns the inventory to open afterwards, or null to just close.
     */
    public static void open(@NotNull final Player player, @NotNull final String title, @NotNull final String placeholder,
                            @NotNull final Function<String, Inventory> onComplete) {
        if (anvilAvailable) {
            try {
                new AnvilGUI.Builder()
                    .text(placeholder)
                    .title(title)
                    .plugin(BlockProt.getInstance())
                    .onClick((Integer slot, AnvilGUI.StateSnapshot snapshot) -> {
                        if (slot != AnvilGUI.Slot.OUTPUT) {
                            return Collections.emptyList();
                        }
                        Inventory inventory = onComplete.apply(snapshot.getText());
                        if (inventory == null) return List.of(AnvilGUI.ResponseAction.close());
                        return List.of(AnvilGUI.ResponseAction.openInventory(inventory));
                    })
                    .open(player);
                return;
            } catch (RuntimeException | LinkageError e) {
                anvilAvailable = false;
                BlockProt.getInstance().getLogger().log(Level.WARNING,
                    "AnvilGUI does not work on this server version, falling back to chat input for text prompts.", e);
            }
        }

        player.closeInventory();
        pendingChatInputs.put(player.getUniqueId(), onComplete);
        player.sendMessage("§6" + title + ": §r" + Translator.get(TranslationKey.MESSAGES__TYPE_IN_CHAT));
    }

    @SuppressWarnings("deprecation") // AsyncPlayerChatEvent is deprecated on Paper, but still fired there.
    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(@NotNull final AsyncPlayerChatEvent event) {
        final Player player = event.getPlayer();
        final Function<String, Inventory> onComplete = pendingChatInputs.remove(player.getUniqueId());
        if (onComplete == null) return;

        event.setCancelled(true);
        final String text = event.getMessage().trim();
        if (text.isEmpty() || text.equalsIgnoreCase(CANCEL_WORD)) return;

        Bukkit.getScheduler().runTask(BlockProt.getInstance(), () -> {
            if (!player.isOnline()) return;
            Inventory inventory = onComplete.apply(text);
            if (inventory != null) player.openInventory(inventory);
        });
    }

    @EventHandler
    public void onQuit(@NotNull final PlayerQuitEvent event) {
        pendingChatInputs.remove(event.getPlayer().getUniqueId());
    }
}
