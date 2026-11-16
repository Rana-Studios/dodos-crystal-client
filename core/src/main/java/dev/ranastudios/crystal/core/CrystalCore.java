package dev.ranastudios.crystal.core;

import dev.ranastudios.crystal.protocol.Bridge;
import dev.ranastudios.crystal.protocol.Codec;
import dev.ranastudios.crystal.protocol.Message;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server end of crystal:bridge. M0 answers hello with welcome and offers no
 * features yet; kit.load arrives in M3, behind server-side item validation.
 */
public final class CrystalCore extends JavaPlugin implements PluginMessageListener, Listener {
    /** Players already answered: one welcome per join, so a client can't make the server spam. */
    private final Set<UUID> greeted = ConcurrentHashMap.newKeySet();

    @Override
    public void onEnable() {
        getServer().getMessenger().registerIncomingPluginChannel(this, Bridge.CHANNEL, this);
        getServer().getMessenger().registerOutgoingPluginChannel(this, Bridge.CHANNEL);
        getServer().getPluginManager().registerEvents(this, this);
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] data) {
        if (!Bridge.CHANNEL.equals(channel)) {
            return;
        }
        switch (Codec.decode(data).orElse(null)) {
            case Message.Hello hello when greeted.add(player.getUniqueId()) -> {
                // M3 offers kit.load here when hello.protocol() matches; a mismatch always
                // gets a welcome with no features, so the client disables them instead of crashing
                Message welcome = new Message.Welcome(getPluginMeta().getVersion(), List.of());
                player.sendPluginMessage(this, Bridge.CHANNEL, Codec.encode(welcome));
                getLogger().info(player.getName() + " joined with Crystal Client " + hello.clientVersion());
            }
            case null, default -> {
                // Unknown, malformed, repeated or not-yet-supported: ignored
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        greeted.remove(event.getPlayer().getUniqueId());
    }
}
