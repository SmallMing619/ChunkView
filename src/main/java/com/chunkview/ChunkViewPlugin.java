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
import java.util.concurrent.atomic.AtomicInteger;

public class ChunkViewPlugin extends JavaPlugin implements Listener {
  public static final long BYPASS = Long.MIN_VALUE;

  private final Map<UUID, Long> chunks = new ConcurrentHashMap<>();
  private final AtomicInteger debugLeft = new AtomicInteger(40);
  private String bypassPermission;
  private int radius;

  public static long key(int cx, int cz) {
    return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
  }

  public static int keyX(long k) { return (int) (k >> 32); }
  public static int keyZ(long k) { return (int) k; }

  public Long chunkOf(UUID id) {
    return chunks.get(id);
  }

  public Long guessChunk(UUID id) {
    Player p = Bukkit.getPlayer(id);
    if (p == null) return null;
    if (p.hasPermission(bypassPermission)) return BYPASS;
    Location l = p.getLocation();
    return key(l.getBlockX() >> 4, l.getBlockZ() >> 4);
  }

  public void debug(String msg) {
    if (debugLeft.get() > 0 && debugLeft.getAndDecrement() > 0) {
      getLogger().info("[debug] " + msg);
    }
  }

  @Override
  public void onEnable() {
    saveDefaultConfig();
    bypassPermission = getConfig().getString("bypass-permission", "chunkview.bypass");
    radius = getConfig().getInt("entity-radius", 128);
    int interval = Math.max(1, getConfig().getInt("check-interval-ticks", 4));

    PacketEvents.getAPI().getEventManager().registerListener(new ChunkFilter(this));
    Bukkit.getPluginManager().registerEvents(this, this);

    for (Player p : Bukkit.getOnlinePlayers()) {
      track(p, p.getLocation(), true, 1, true);
    }

    Bukkit.getScheduler().runTaskTimer(this, this::updateEntities, interval, interval);
  }

  @Override
  public void onDisable() {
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

    debug("玩家 " + p.getName() + " 進入區塊(" + cx + "," + cz + ")");

    World w = to.getWorld();
    Bukkit.getScheduler().runTaskLater(this, () -> {
      if (!p.isOnline() || w == null) return;
      Long now = chunks.get(id);
      if (now == null || now != k) return;

      // 插件中途載入時：太遠的真區塊叫客戶端丟掉
      if (purge) {
        for (int dx = -12; dx <= 12; dx++)
          for (int dz = -12; dz <= 12; dz++)
            if (Math.max(Math.abs(dx), Math.abs(dz)) > 1) unload(p, cx + dx, cz + dz);
      }

      // 腳下的區塊重送真的，周圍一圈重送成空氣
      for (int dx = -1; dx <= 1; dx++)
        for (int dz = -1; dz <= 1; dz++)
          w.refreshChunk(cx + dx, cz + dz);

      // 舊區塊如果不在周圍一圈裡（例如傳送），叫客戶端丟掉
      if (old != null && old != BYPASS) {
        int ox = keyX(old), oz = keyZ(old);
        if (Math.max(Math.abs(ox - cx), Math.abs(oz - cz)) > 1) unload(p, ox, oz);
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
