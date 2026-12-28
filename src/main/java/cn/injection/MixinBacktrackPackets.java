package cn.injection;

import cn.leader.Client;
import cn.leader.module.impl.combat.Backtrack;
import cn.leader.util.IMinecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class MixinBacktrackPackets implements IMinecraft {
    @Inject(method = {"handleMoveEntity", "handleEntityPositionSync", "handleTeleportEntity",
            "handleMovePlayer", "handleRespawn", "handleRemoveEntities", "handleDamageEvent",
            "handleSetEntityMotion", "handleSetHealth", "handleExplosion", "handleEntityEvent", "handleSetEntityData"},
            at = @At("HEAD"), cancellable = true, require = 12)
    private void leader$backtrack(@Coerce Packet<?> packet, CallbackInfo ci) {
        // On the network thread vanilla must first schedule the packet normally. On the client
        // thread cancelling this handler skips its whole body, including bundled/replayed packets.
        if (!mc.packetProcessor().isSameThread() || Client.instance.getModuleManager() == null) return;
        Backtrack backtrack = Client.instance.getModuleManager().getModule(Backtrack.class);
        if (backtrack != null && backtrack.intercept(packet)) ci.cancel();
    }
}
