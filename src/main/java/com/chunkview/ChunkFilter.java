package com.chunkview;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.world.chunk.Column;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChunkData;

/** 不是玩家所在區塊的區塊資料，一律不送給玩家。 */
public class ChunkFilter extends PacketListenerAbstract {
  private final ChunkViewPlugin plugin;

  public ChunkFilter(ChunkViewPlugin plugin) {
    this.plugin = plugin;
  }

  @Override
  public void onPacketSend(PacketSendEvent e) {
    if (e.getPacketType() != PacketType.Play.Server.CHUNK_DATA) return;
    if (e.getUser() == null || e.getUser().getUUID() == null) return;

    Long cur = plugin.chunkOf(e.getUser().getUUID());
    if (cur != null && cur.longValue() == ChunkViewPlugin.BYPASS) return;   // 不受限制
    if (cur == null) {                                                      // 還不知道人在哪，先不送
      e.setCancelled(true);
      return;
    }

    Column col = new WrapperPlayServerChunkData(e).getColumn();
    if (ChunkViewPlugin.key(col.getX(), col.getZ()) != cur.longValue()) {
      e.setCancelled(true);
    }
  }
}
