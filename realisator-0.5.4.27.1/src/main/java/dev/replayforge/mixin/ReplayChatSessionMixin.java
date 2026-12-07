package dev.replayforge.mixin;

import dev.replayforge.playback.ReplayManager;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replays can be opened long after the recorded players' Mojang chat-session
 * keys expired. Revalidating those historical keys is meaningless offline and
 * floods the client log while the recorded player list is being restored.
 * Keep processing the player-info update, but skip only its chat-session step
 * while Realisator is replaying.
 */
@Mixin(ClientPacketListener.class)
public abstract class ReplayChatSessionMixin {
    @Inject(
            method = "initializeChatSession(Lnet/minecraft/network/protocol/game/ClientboundPlayerInfoUpdatePacket$Entry;Lnet/minecraft/client/multiplayer/PlayerInfo;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void realisator$skipExpiredReplayChatSession(
            ClientboundPlayerInfoUpdatePacket.Entry entry,
            net.minecraft.client.multiplayer.PlayerInfo playerInfo,
            CallbackInfo ci
    ) {
        if (ReplayManager.isActive()) {
            // Chat signatures are not replayed; profile, tab-list, latency,
            // display-name and game-mode updates continue through vanilla.
            ci.cancel();
        }
    }
}
