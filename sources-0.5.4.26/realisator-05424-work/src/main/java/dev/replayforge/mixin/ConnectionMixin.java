package dev.replayforge.mixin;

import dev.replayforge.record.RecordingManager;
import io.netty.channel.Channel;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.PacketFlow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Point d'accroche de l'enregistrement : on s'installe dans le pipeline Netty AVANT l'arrivée du premier
 * paquet PLAY (Login), ce qu'aucun évènement Forge ne permet.
 */
@Mixin(Connection.class)
public abstract class ConnectionMixin {
    @Shadow private Channel channel;
    @Shadow @Final private PacketFlow receiving;

    @Inject(method = "setProtocol", at = @At("HEAD"))
    private void replayforge$onSetProtocol(ConnectionProtocol protocol, CallbackInfo ci) {
        if (protocol == ConnectionProtocol.PLAY && this.receiving == PacketFlow.CLIENTBOUND) {
            RecordingManager.onPlayProtocol(this.channel);
        }
    }
}
