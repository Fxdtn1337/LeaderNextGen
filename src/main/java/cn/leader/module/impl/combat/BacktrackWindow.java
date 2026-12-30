package cn.leader.module.impl.combat;

import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.function.Consumer;

/** Main-thread position decoder and FIFO. The live entity's codec remains untouched until replay. */
final class BacktrackWindow<T> {
    static final int CAPACITY = 256;
    private record Entry<T>(T value, long received, long due) {}
    private final ArrayDeque<Entry<T>> pending = new ArrayDeque<>();
    private final VecDeltaCodec position = new VecDeltaCodec();
    private Vec3 latestPosition;

    BacktrackWindow(Vec3 base) {
        this(base, base);
    }

    BacktrackWindow(Vec3 base, Vec3 latestPosition) {
        position.setBase(base);
        this.latestPosition = latestPosition;
    }

    Vec3 position() {
        return latestPosition;
    }

    Vec3 move(short x, short y, short z) {
        Vec3 next = position.decode(x, y, z);
        position.setBase(next);
        latestPosition = next;
        return next;
    }

    void sync(Vec3 absolute) {
        position.setBase(absolute);
        latestPosition = absolute;
    }

    void teleport(Vec3 resolvedPosition) {
        // In 26.2 teleport changes the interpolation target but leaves the delta codec alone.
        latestPosition = resolvedPosition;
    }

    boolean offer(T value, long received, long delay) {
        if (pending.size() >= CAPACITY) return false;
        long due = received + Math.max(0L, delay);
        // An adaptive delay must never let a newer relative delta overtake an older one.
        if (!pending.isEmpty()) due = Math.max(due, pending.getLast().due());
        pending.addLast(new Entry<>(value, received, due));
        return true;
    }

    void release(long now, long maximumAge, Consumer<T> consumer) {
        while (!pending.isEmpty()) {
            Entry<T> first = pending.getFirst();
            if (now < first.due() && now - first.received() < maximumAge) break;
            consumer.accept(pending.removeFirst().value());
        }
    }

    void flush(Consumer<T> consumer) {
        while (!pending.isEmpty()) consumer.accept(pending.removeFirst().value());
    }

    boolean isEmpty() {
        return pending.isEmpty();
    }

    int size() {
        return pending.size();
    }

    void clear() {
        pending.clear();
    }

    static AABB boxAt(AABB clientBox, Vec3 clientPosition, Vec3 serverPosition) {
        return clientBox.move(serverPosition.subtract(clientPosition));
    }

    static double distance(Vec3 eye, AABB box) {
        double x = Math.clamp(eye.x, box.minX, box.maxX) - eye.x;
        double y = Math.clamp(eye.y, box.minY, box.maxY) - eye.y;
        double z = Math.clamp(eye.z, box.minZ, box.maxZ) - eye.z;
        return Math.sqrt(x * x + y * y + z * z);
    }

    static boolean useful(double visible, double previous, double server, double min, double max,
                          double reach, boolean holding) {
        double low = Math.min(min, max), high = Math.max(min, max);
        return Double.isFinite(server) && server >= low && server <= high
                && visible <= reach && server > visible + 0.03
                && (holding ? server + 1.0E-7 >= previous : server > previous + 0.003);
    }

    static boolean shouldCatchUp(double visible, double previous, double server,
                                 double visiblePositionSq, double serverPositionSq) {
        // Use hitbox reach and ordinary player-position distance. Either reversing is enough
        // to prefer the latest server position; do not tolerate centimetres of approach.
        return server + 1.0E-7 < visible || server + 1.0E-7 < previous
                || serverPositionSq + 1.0E-7 < visiblePositionSq;
    }

    static long delayNanos(double milliseconds, double advantage, boolean adaptive) {
        double factor = adaptive ? Math.clamp(advantage / 0.6, 0.25, 1.0) : 1.0;
        return (long) (milliseconds * factor * 1_000_000.0);
    }
}
