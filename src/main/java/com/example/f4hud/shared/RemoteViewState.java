package com.example.f4hud.shared;

/**
 * 小窗「独立镜头」的共享状态（1.1.11 起）。
 *
 * <p>单人存档里客户端与服务端在同一个 JVM：客户端每 tick 把 F4 冻结下来的位姿写进这里，
 * 服务端（{@code RemoteViewStreamer}）读到后，把那一带当成「另一名玩家站在那里」来加载区块
 * 并推给客户端，于是小窗可以真的从远处机位渲染，而不是被夹回玩家附近。
 *
 * <p>联机时服务端在别人的机器上，这里永远不会有数据，客户端自动退回 1.1.9 的冻帧行为。
 */
public final class RemoteViewState {

    /**
     * 一份不可变快照：active 为 false 时其余字段无意义。
     * radius 是小窗机位周围要加载的半径（区块）。
     */
    public record View(boolean active, String dimension, double x, double y, double z,
                       float yaw, float pitch, int radius) {
    }

    private static final long[] EMPTY = new long[0];

    private static volatile View current = new View(false, "", 0.0D, 0.0D, 0.0D, 0.0F, 0.0F, 0);

    /**
     * 1.1.15：客户端每秒报一次「机位那一片里我手上还没有的区块」（{@code ChunkPos.toLong()}）。
     *
     * <p>服务端照着这份清单补发。为什么不让服务端自己记账：客户端的 {@code ClientChunkCache}
     * 会随渲染距离变化重建存储、Sodium 也会自己丢区块，服务端无从得知；让客户端说话，
     * 丢多少补多少，不用维护「已发送」集合。
     */
    private static volatile long[] missing = EMPTY;

    private RemoteViewState() {
    }

    public static View current() {
        return current;
    }

    /** 客户端每 tick 调用；内容没变时不会触发服务端重建。 */
    public static void update(View view) {
        View old = current;
        if (old.equals(view)) {
            return;
        }
        current = view;
    }

    public static void clear() {
        if (!current.active()) {
            return;
        }
        current = new View(false, "", 0.0D, 0.0D, 0.0D, 0.0F, 0.0F, 0);
        missing = EMPTY;
    }

    /** 客户端报上来的「还缺哪些区块」快照（只读，服务端每次 tick 读一遍）。 */
    public static long[] missing() {
        return missing;
    }

    public static void publishMissing(long[] keys) {
        missing = keys;
    }

    public static void clearMissing() {
        if (missing.length != 0) {
            missing = EMPTY;
        }
    }
}
