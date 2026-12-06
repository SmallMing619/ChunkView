package com.chunkview;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.world.chunk.Column;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChunkData;

import java.util.UUID;

/** 不是玩家所在區塊的區塊資料，不送給玩家。 */
public class ChunkFilter extends PacketListenerAbstract {
  private final ChunkViewPlugin plugin;

  public ChunkFilter(ChunkViewPlugin plugin) {
    this.plugin = plugin;
  }

  @Override
  public void onPacketSend(PacketSendEvent e) {
    if (e.getPacketType() != PacketType.Play.Server.CHUNK_DATA) return;
    if (e.getUser() == null || e.getUser().getUUID() == null) return;

    UUID id = e.getUser().getUUID();
    Long cur = plugin.chunkOf(id);
    if (cur == null) cur = plugin.guessChunk(id);   // 還沒紀錄，就用玩家目前位置推算
    if (cur == null) return;                        // 還是不知道，先放行
    if (cur.longValue() == ChunkViewPlugin.BYPASS) return;

    Column col = new WrapperPlayServerChunkData(e).getColumn();
    long k = ChunkViewPlugin.key(col.getX(), col.getZ());
    boolean cancel = k != cur.longValue();

    plugin.debug("chunk(" + col.getX() + "," + col.getZ() + ") 玩家在(" + ChunkViewPlugin.keyX(cur)
        + "," + ChunkViewPlugin.keyZ(cur) + ") -> " + (cancel ? "擋掉" : "放行"));

    if (cancel) e.setCancelled(true);
  }
}
