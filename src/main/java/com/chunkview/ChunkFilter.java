package com.chunkview;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.world.chunk.BaseChunk;
import com.github.retrooper.packetevents.protocol.world.chunk.Column;
import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChunkData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerMultiBlockChange;

import java.lang.reflect.Field;
import java.util.UUID;

/**
 * 玩家所在區塊：送真的
 * 周圍一圈區塊：改成空氣（客戶端需要鄰居存在才會畫出中間的區塊）
 * 更遠的區塊：不送
 */
public class ChunkFilter extends PacketListenerAbstract {
  private final ChunkViewPlugin plugin;

  private static Field teField;
  private static boolean teTried;

  public ChunkFilter(ChunkViewPlugin plugin) {
    this.plugin = plugin;
  }

  @Override
  public void onPacketSend(PacketSendEvent e) {
    var type = e.getPacketType();
    boolean chunk = type == PacketType.Play.Server.CHUNK_DATA;
    boolean one = type == PacketType.Play.Server.BLOCK_CHANGE;
    boolean multi = type == PacketType.Play.Server.MULTI_BLOCK_CHANGE;
    if (!chunk && !one && !multi) return;

    if (e.getUser() == null || e.getUser().getUUID() == null) return;
    UUID id = e.getUser().getUUID();
    Long cur = plugin.chunkOf(id);
    if (cur == null) cur = plugin.guessChunk(id);
    if (cur == null) return;
    if (cur.longValue() == ChunkViewPlugin.BYPASS) return;

    int cx = ChunkViewPlugin.keyX(cur);
    int cz = ChunkViewPlugin.keyZ(cur);

    if (chunk) {
      WrapperPlayServerChunkData w = new WrapperPlayServerChunkData(e);
      Column col = w.getColumn();
      int d = Math.max(Math.abs(col.getX() - cx), Math.abs(col.getZ() - cz));

      if (d == 0) {
        plugin.debug("放行區塊(" + col.getX() + "," + col.getZ() + ")");
        return;
      }
      if (d > 1) {
        e.setCancelled(true);
        return;
      }

      // 周圍一圈：全部改成空氣
      ClientVersion v = e.getUser().getClientVersion();
      for (BaseChunk c : col.getChunks()) {
        if (c == null) continue;
        for (int x = 0; x < 16; x++)
          for (int y = 0; y < 16; y++)
            for (int z = 0; z < 16; z++)
              c.set(v, x, y, z, 0);
      }
      clearTileEntities(col);
      e.markForReEncode(true);

    } else if (one) {
      var pos = new WrapperPlayServerBlockChange(e).getBlockPosition();
      if ((pos.getX() >> 4) != cx || (pos.getZ() >> 4) != cz) {
        e.setCancelled(true);
      }

    } else {
      var blocks = new WrapperPlayServerMultiBlockChange(e).getBlocks();
      for (var b : blocks) {
        if ((b.getX() >> 4) != cx || (b.getZ() >> 4) != cz) {
          e.setCancelled(true);
        }
        break;   // 同一包的方塊都在同一個區塊，看第一個就好
      }
    }
  }

  private static void clearTileEntities(Column col) {
    try {
      if (!teTried) {
        teTried = true;
        teField = Column.class.getDeclaredField("tileEntities");
        teField.setAccessible(true);
      }
      if (teField != null) teField.set(col, new TileEntity[0]);
    } catch (Throwable t) {
      teField = null;
    }
  }
}
