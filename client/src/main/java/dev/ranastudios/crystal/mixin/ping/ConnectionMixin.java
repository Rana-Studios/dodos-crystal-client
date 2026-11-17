package dev.ranastudios.crystal.mixin.ping;

import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.practice.PracticeWorlds;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.TimeUnit;

/**
 * Simulated ping (Crystal Options, General): in practice worlds, every
 * packet between this client and the integrated server waits half the set
 * ping each way, so a drill feels like a real server. The delay is the same
 * for every packet, so their order never changes. Servers are never touched:
 * only the client's own connection to its own practice world.
 */
@Mixin(Connection.class)
abstract class ConnectionMixin {
    @Shadow @Final private PacketFlow receiving;
    @Shadow private Channel channel;

    @Shadow
    protected abstract void doSendPacket(Packet<?> packet, @Nullable ChannelFutureListener listener, boolean flush);

    @Shadow
    public abstract boolean isMemoryConnection();

    @Shadow
    protected abstract void channelRead0(ChannelHandlerContext ctx, Packet<?> packet);

    @Unique private static final ThreadLocal<Boolean> crystal$delayed = ThreadLocal.withInitial(() -> false);
    /** When the last delayed packet in each direction goes out: a later packet never overtakes it, even if the ping is lowered. */
    @Unique private long crystal$sendDue;
    @Unique private long crystal$receiveDue;

    @Unique
    private static long crystal$wait(long halfPing, long lastDue) {
        long now = System.nanoTime();
        long due = Math.max(now + halfPing * 1_000_000L, lastDue);
        return due - now;
    }

    @Unique
    private long crystal$halfPing() {
        if (receiving != PacketFlow.CLIENTBOUND || !isMemoryConnection() || !CrystalMode.on() || PracticeWorlds.playing() == null) {
            return 0;
        }
        return CrystalConfig.i(Settings.SIM_PING) / 2;
    }

    @Inject(method = "sendPacket", at = @At("HEAD"), cancellable = true)
    private void crystal$delaySend(Packet<?> packet, @Nullable ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        long wait = crystal$wait(crystal$halfPing(), crystal$sendDue);
        if (wait > 0 && channel != null) {
            crystal$sendDue = System.nanoTime() + wait;
            channel.eventLoop().schedule(() -> doSendPacket(packet, listener, flush), wait, TimeUnit.NANOSECONDS);
            ci.cancel();
        }
    }

    @Inject(method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;)V", at = @At("HEAD"), cancellable = true)
    private void crystal$delayReceive(ChannelHandlerContext ctx, Packet<?> packet, CallbackInfo ci) {
        if (crystal$delayed.get()) {
            return;
        }
        long wait = crystal$wait(crystal$halfPing(), crystal$receiveDue);
        if (wait > 0) {
            crystal$receiveDue = System.nanoTime() + wait;
            ctx.channel().eventLoop().schedule(() -> {
                crystal$delayed.set(true);
                try {
                    channelRead0(ctx, packet);
                } finally {
                    crystal$delayed.set(false);
                }
            }, wait, TimeUnit.NANOSECONDS);
            ci.cancel();
        }
    }
}
