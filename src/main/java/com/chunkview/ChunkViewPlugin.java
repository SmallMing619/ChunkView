package com.chunkview;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUnloadChunk;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class ChunkViewPlugin extends JavaPlugin implements Listener {
  /** 代表這個玩家不受限制 */
  public static final long BYPASS = Long.MIN_VALUE;

  private final Map<UUID, Long> chunks = new ConcurrentHashMap<>();
  private String bypassPermission;
  private int radius;

  public static long key(int cx, int cz) {
    return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
  }

  private static int keyX(long k) { return (int) (k >> 32); }
  private static int keyZ(long k) { return (int) k; }

  public Long chunkOf(UUID id) {
    return chunks.get(id);
  }

  @Override
  public void onEnable() {
    saveDefaultConfig();
    bypassPermission = getConfig().getString("bypass-permission", "chunkview.bypass");
    radius = getConfig().getInt("entity-radius", 128);
    int interval = Math.max(1, getConfig().getInt("check-interval-ticks", 4));

    PacketEvents.getAPI().getEventManager().registerListener(new ChunkFilter(this));
    Bukkit.getPluginManager().registerEvents(this, this);

    // 插件是中途載入的話，把已在線的人也處理一下
    for (Player p : Bukkit.getOnlinePlayers()) {
      track(p, p.getLocation(), true, 1, true);
    }

    Bukkit.getScheduler().runTaskTimer(this, this::updateEntities, interval, interval);
  }

  @Override
  public void onDisable() {
    // 卸載時把藏起來的東西還給大家
    for (Player p : Bukkit.getOnlinePlayers()) {
      for (Entity en : p.getNearbyEntities(radius, radius * 2, radius)) {
        if (!p.canSee(en)) p.showEntity(this, en);
      }
    }
    chunks.clear();
  }

  // ---------- 追蹤玩家所在區塊 ----------

  private void track(Player p, Location to, boolean force, long delay, boolean purge) {
    UUID id = p.getUniqueId();
    if (p.hasPermission(bypassPermission)) {
      chunks.put(id, BYPASS);
      return;
    }
    int cx = to.getBlockX() >> 4, cz = to.getBlockZ() >> 4;
    long k = key(cx, cz);
    Long old = chunks.put(id, k);
    if (!force && old != null && old == k) return;

    World w = to.getWorld();
    Bukkit.getScheduler().runTaskLater(this, () -> {
      if (!p.isOnline() || w == null) return;
      Long now = chunks.get(id);
      if (now == null || now != k) return;          // 這段時間內又換區塊了，交給新的那次處理

      if (purge) {
        // 把周圍已經送過的區塊叫客戶端丟掉
        for (int dx = -12; dx <= 12; dx++)
          for (int dz = -12; dz <= 12; dz++)
            if (dx != 0 || dz != 0) unload(p, cx + dx, cz + dz);
      }

      w.refreshChunk(cx, cz);                       // 重送新區塊

      if (old != null && old != BYPASS && old != k) {
        unload(p, keyX(old), keyZ(old));            // 舊區塊叫客戶端丟掉
      }
    }, delay);
  }

  private void unload(Player p, int cx, int cz) {
    PacketEvents.getAPI().getPlayerManager().sendPacket(p, new WrapperPlayServerUnloadChunk(cx, cz));
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void onMove(PlayerMoveEvent e) {
    Location to = e.getTo();
    if (to == null) return;
    Location from = e.getFrom();
    if ((to.getBlockX() >> 4) == (from.getBlockX() >> 4)
        && (to.getBlockZ() >> 4) == (from.getBlockZ() >> 4)) return;
    track(e.getPlayer(), to, false, 1, false);
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void onTeleport(PlayerTeleportEvent e) {
    track(e.getPlayer(), e.getTo(), true, 2, false);
  }

  @EventHandler
  public void onJoin(PlayerJoinEvent e) {
    track(e.getPlayer(), e.getPlayer().getLocation(), true, 10, false);
  }

  @EventHandler
  public void onRespawn(PlayerRespawnEvent e) {
    track(e.getPlayer(), e.getRespawnLocation(), true, 10, false);
  }

  @EventHandler
  public void onWorldChange(PlayerChangedWorldEvent e) {
    track(e.getPlayer(), e.getPlayer().getLocation(), true, 5, false);
  }

  @EventHandler
  public void onQuit(PlayerQuitEvent e) {
    chunks.remove(e.getPlayer().getUniqueId());
  }

  // ---------- 生物、玩家、掉落物 ----------

  private void updateEntities() {
    for (Player p : Bukkit.getOnlinePlayers()) {
      Long cur = chunks.get(p.getUniqueId());
      if (cur == null || cur == BYPASS) continue;
      int cx = keyX(cur), cz = keyZ(cur);
      World w = p.getWorld();

      for (Entity en : p.getNearbyEntities(radius, radius * 2, radius)) {
        if (en.equals(p)) continue;
        Location l = en.getLocation();
        boolean shouldSee = l.getWorld() == w
            && (l.getBlockX() >> 4) == cx
            && (l.getBlockZ() >> 4) == cz;
        boolean canSee = p.canSee(en);
        if (shouldSee && !canSee) p.showEntity(this, en);
        else if (!shouldSee && canSee) p.hideEntity(this, en);
      }
    }
  }
}
