package cn.leader.util.network;

import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import java.util.ArrayDeque;

/** Bounded, ordered writes between the game's send event and Connection.sendPacket. */
public final class GuardBlink {
    public static final int MAX_TICKS = 2;
    private static final ThreadLocal<GuardBlink> ACTIVE = new ThreadLocal<>();
    private final ArrayDeque<Runnable> writes = new ArrayDeque<>();
    private Connection connection;
    private int bufferedTicks;

    public boolean begin(Connection connection) {
        if (ACTIVE.get() != null || !connection.isConnected()) return false;
        this.connection = connection;
        bufferedTicks = 0;
        ACTIVE.set(this);
        return true;
    }

    public boolean active() {
        return ACTIVE.get() == this;
    }

    public static boolean holding(Object connection) {
        GuardBlink blink = ACTIVE.get();
        return blink != null && blink.connection == connection;
    }

    public static boolean enqueue(Packet<?> packet, Runnable write) {
        GuardBlink blink = ACTIVE.get();
        if (blink == null) return false;
        if (blink.writes.size() >= 24 || !combatPacket(packet)
                || (packet instanceof ServerboundClientTickEndPacket && ++blink.bufferedTicks > MAX_TICKS)) {
            blink.flush();
            return false;
        }
        blink.writes.addLast(write);
        return true;
    }

    private static boolean combatPacket(Packet<?> packet) {
        return packet instanceof ServerboundMovePlayerPacket || packet instanceof ServerboundClientTickEndPacket
                || packet instanceof ServerboundPongPacket
                || packet instanceof ServerboundPlayerInputPacket || packet instanceof ServerboundPlayerCommandPacket
                || packet instanceof ServerboundAttackPacket || packet instanceof ServerboundSwingPacket
                || packet instanceof ServerboundUseItemPacket || packet instanceof ServerboundPlayerActionPacket;
    }

    public void flush() {
        if (!active()) return;
        Connection current = connection;
        ACTIVE.remove();
        connection = null;
        try {
            if (current.isConnected()) {
                while (!writes.isEmpty()) writes.removeFirst().run();
            }
        } finally {
            writes.clear();
            if (current.isConnected()) current.flushChannel();
        }
    }

    public void discard() {
        if (active()) ACTIVE.remove();
        connection = null;
        writes.clear();
    }
}
