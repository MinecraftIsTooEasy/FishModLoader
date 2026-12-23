package net.xiaoyu233.fml.reload.event;

import net.minecraft.ServerPlayer;

import java.util.Objects;

/** Extensible like the 3.x event, with the component accessors and value semantics of 4.x. */
public class PlayerLoggedInEvent {
   private final ServerPlayer player;

   public PlayerLoggedInEvent(ServerPlayer player) {
      this.player = player;
   }

   public ServerPlayer getPlayer() {
      return this.player;
   }

   public ServerPlayer player() {
      return player;
   }

   @Override
   public boolean equals(Object other) {
      return other instanceof PlayerLoggedInEvent event && getClass() == event.getClass()
              && Objects.equals(player, event.player);
   }

   @Override
   public int hashCode() {
      return Objects.hashCode(player);
   }

   @Override
   public String toString() {
      return "PlayerLoggedInEvent[player=" + player + "]";
   }
}
