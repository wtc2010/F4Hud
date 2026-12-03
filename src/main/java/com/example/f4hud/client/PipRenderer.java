package com.example.f4hud.client;

import com.example.f4hud.F4HudMod;
import com.example.f4hud.shared.RemoteViewState;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.lang.reflect.Method;

/**
 * 画中画渲染器（NeoForge 1.21.1）。
 *
 * 工作方式：
 * 1. 在 RenderLevelStageEvent(AFTER_PARTICLES) 里把世界用“第二台相机”渲染到 320x180 的离屏 FBO；
 * 2. 立即把 FBO 的颜色纹理读回 NativeImage，转成 DynamicTexture 上传；
 * 3. 在 RenderGuiEvent(Post) 里用原版 GuiGraphics.blit 把这张纹理画到屏幕角落。
 *
 * 之所以不用“直接把 FBO 纹理绑给自定义材质”的写法：那样在不同显卡/光影下采样容易全黑，
 * 而 DynamicTexture + 原版 blit 是原版自己一直在用的路径，最稳。
 */
@EventBusSubscriber(modid = F4HudMod.MOD_ID, value = Dist.CLIENT)
public final class PipRenderer {
    public static final int PIP_W = 320;
    public static final int PIP_H = 180;

    /** 0.05 ~ 2000：和主视角一致的近远平面。 */
    private static final float NEAR = 0.05f;
    private static final float FAR = 2000.0f;

    private static TextureTarget target;
    private static TextureTarget saveTarget;
    private static DynamicTexture texture;
    private static NativeImage image;
    private static ResourceLocation textureLocation;

    private static boolean rendering;
    private static boolean failed;
    private static boolean hasFrame;
    private static boolean frameRequested = true;
    /** 冻结快照：直接拷贝主画面（世界渲染完、GUI 之前）到小窗，完全不依赖第二次世界渲染。 */
    private static boolean pendingCopyCapture;
    private static long lastFrameMillis;

    /** 冻结位姿已经超出「玩家自己区块视野」能渲染的范围。只有联机 / 没装 Sodium 时才会保持为 true
     *  （那时拿不到远处区块，只能保留最后一帧并角标提示）。 */
    private static boolean poseOutOfRange;
    /** 小窗机位到玩家的格数（越界时即用于日志/提示的值）。 */
    private static double poseOutOfRangeBlocks;
    /** 当前本地可渲染半径（格），只用于日志。 */
    private static double poseRangeLimit;
    /** 远处机位正在由服务端流送区块、按原位姿正常渲染中（只用来打一次日志）。 */
    private static boolean poseFarStreaming;

    /** 上一次检查到的「是否装有 Iris」：装的瞬间切到 GUI 阶段通道并重画。 */
    private static boolean lastIrisLoaded;
    /** 光影模式的实验性实时渲染失败过（Iris 的管线不允许在 GUI 阶段再跑一遍），之后退回照片快照。
     *  失败后按退避间隔重试：世界加载时的一次性失败不该永久关掉实时模式。 */
    private static boolean shaderLiveBroken;
    private static long shaderLiveRetryAt;
    private static int shaderLiveAttempts;

    /** 按 F4 后的“预热”期：这期间每帧都重画，等 Sodium/区块网格准备完再定格，避免小窗里出现半张黑图。 */
    private static final long WARMUP_MS = 800L;
    /** 小窗独立镜头在服务端要加载/推送的区块半径（单人才生效）。 */
    private static final int REMOTE_VIEW_RADIUS = 12;
    private static final long WARMUP_MAX_MS = 3000L;
    private static long warmupStartMillis = -1L;
    private static long warmupUntilMillis;

    private static boolean sodiumChecked;
    private static java.lang.reflect.Method sodiumInstanceMethod;
    private static java.lang.reflect.Method sodiumTerrainCompleteMethod;

    private static long lastDebugMillis;
    /** 远处机位的诊断日志节流（1.1.13 起；确认远处区块到底有没有到客户端）。 */
    private static long lastFarProbeMillis;
    private static long lastMissingMillis;

    private static Method methodSetPosition;
    private static Method methodSetRotation;

    private PipRenderer() {
    }

    /** 请求尽快重绘一帧（按 F4 打开、改设置时调用）。 */
    public static void requestFrame() {
        frameRequested = true;
    }

    /** 请求把主画面重新拷一张（冻结快照/光影照片模式下按 F7 时用）。 */
    public static void requestCopyCapture() {
        pendingCopyCapture = true;
        frameRequested = true;
    }

    /** 关闭小窗时调用：上一帧保留着也没关系，重新打开会重画。 */
    public static void onToggled() {
        frameRequested = true;
        failed = false;
        hasFrame = false;
        shaderLiveBroken = false;
        shaderLiveAttempts = 0;
        shaderLiveRetryAt = 0L;
        poseOutOfRange = false;
        poseOutOfRangeBlocks = 0.0;
        poseFarStreaming = false;
        // 冻结模式走 AFTER_LEVEL 的拷贝；装 Iris 时那条通道根本不会跑，交给 GUI 阶段的照片快照
        pendingCopyCapture = !F4HudConfig.get().live && !irisMode();
        long now = System.currentTimeMillis();
        warmupStartMillis = now;
        warmupUntilMillis = now + WARMUP_MS;
    }

    /** 小窗机位到玩家的距离，以及「玩家自己的区块视野」能覆盖的半径（格）。
     *  这里只做本地估算（renderDistance × 16 − 32，再留 48 格下限）；真正能不能画远处由 canRenderFar 决定。 */
    private static boolean poseIsFar(Minecraft mc, float partialTick, double camX, double camY, double camZ) {
        if (mc.player == null) {
            return false;
        }
        Vec3 eye = mc.player.getEyePosition(partialTick);
        double distSqr = eye.distanceToSqr(camX, camY, camZ);
        int rd = Math.max(4, mc.options.renderDistance().get());
        double limit = Math.max(48.0, rd * 16.0 - 32.0);
        poseRangeLimit = limit;
        poseOutOfRangeBlocks = Math.round(Math.sqrt(distSqr) * 10.0) / 10.0;
        return distSqr > limit * limit && !Boolean.getBoolean("f4hud.debugIgnoreRange");
    }

    /** 远处机位能不能真的被画出来：
     *  ① 单人存档——远处区块由同一 JVM 的服务端按 RemoteViewStreamer 推过来（联机时服务端在别人机器上）；
     *  ② 必须有 Sodium——原版 LevelRenderer 的区块网格永远以玩家为中心（setupRender 用的是 mc.player 的 X/Z），
     *     而 Sodium 的 setupTerrain 用的是我们传进去的 Camera，才能按小窗机位建地形。
     *  两条不满足就退回 1.1.9 的行为：保留最后一帧 + 角标。 */
    private static boolean canRenderFar(Minecraft mc) {
        return mc.hasSingleplayerServer() && SodiumChunks.available();
    }

    /** 把当前冻结位姿写进共享状态：单人存档的服务端会把那一带的区块当成「另一名玩家」加载并推过来。
     *  窗口关闭 / 位姿没捕获 / 联机时清空，服务端那边会自动撤票。 */
    public static void publishRemoteView() {
        Minecraft mc = Minecraft.getInstance();
        if (!PipState.active || !PipState.poseCaptured || mc.level == null || mc.player == null
                || PipState.camDimension.isEmpty() || !mc.hasSingleplayerServer()) {
            RemoteViewState.clear();
            return;
        }
        RemoteViewState.update(new RemoteViewState.View(true, PipState.camDimension,
                PipState.camX, PipState.camY, PipState.camZ, PipState.camYaw, PipState.camPitch,
                REMOTE_VIEW_RADIUS));
        publishMissingChunks(mc);
    }

    /**
     * 1.1.15：每秒报一次「机位那一片我还没有的区块」。
     *
     * <p>1.1.14 的教训：服务端以为推过了、客户端其实早就丢了（渲染距离一改，{@code ClientChunkCache}
     * 会重建存储并把范围外的区块扔掉，服务端毫不知情），所以永远补不回来。这里以客户端的实际库存为准，
     * 缺多少报多少，服务端照着补。
     */
    private static void publishMissingChunks(Minecraft mc) {
        long now = System.currentTimeMillis();
        if (now - lastMissingMillis < 1000L) {
            return;
        }
        lastMissingMillis = now;
        try {
            var source = mc.level.getChunkSource();
            int cx = SectionPos.blockToSectionCoord(PipState.camX);
            int cz = SectionPos.blockToSectionCoord(PipState.camZ);
            int ownRadius = Math.max(1, mc.options.renderDistance().get());
            int ownX = mc.player.chunkPosition().x;
            int ownZ = mc.player.chunkPosition().z;
            long[] buffer = new long[REMOTE_VIEW_RADIUS * 4 * REMOTE_VIEW_RADIUS];
            int count = 0;
            for (int dx = -REMOTE_VIEW_RADIUS; dx <= REMOTE_VIEW_RADIUS; dx++) {
                for (int dz = -REMOTE_VIEW_RADIUS; dz <= REMOTE_VIEW_RADIUS; dz++) {
                    if (dx * dx + dz * dz > REMOTE_VIEW_RADIUS * REMOTE_VIEW_RADIUS) {
                        continue;
                    }
                    int x = cx + dx;
                    int z = cz + dz;
                    if (Math.abs(x - ownX) <= ownRadius && Math.abs(z - ownZ) <= ownRadius) {
                        // 玩家自己视野里的区块由原版负责收发
                        continue;
                    }
                    if (source.getChunk(x, z, ChunkStatus.FULL, false) != null) {
                        continue;
                    }
                    if (count == buffer.length) {
                        break;
                    }
                    buffer[count++] = ChunkPos.asLong(x, z);
                }
            }
            long[] keys = count == buffer.length ? buffer : java.util.Arrays.copyOf(buffer, count);
            RemoteViewState.publishMissing(keys);
        } catch (Throwable t) {
            RemoteViewState.clearMissing();
            F4HudMod.LOGGER.debug("[F4Hud] cannot report missing camera chunks", t);
        }
    }

    /** 诊断（每 2 秒一次，只在远处机位时打）：远处区块到底有没有到客户端、Sodium 有没有把它当成可画的 section。 */
    private static void logFarProbe(Minecraft mc, double camX, double camY, double camZ) {
        long nowMs = System.currentTimeMillis();
        if (nowMs - lastFarProbeMillis < 2000L) {
            return;
        }
        lastFarProbeMillis = nowMs;
        try {
            int cx = SectionPos.blockToSectionCoord(camX);
            int cz = SectionPos.blockToSectionCoord(camZ);
            int cy = SectionPos.blockToSectionCoord(camY);
            boolean loaded = mc.level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false) != null;
            F4HudMod.LOGGER.info("[F4Hud] far probe: {} blocks from player, chunkAtCam=({}, {}) loaded={},"
                            + " sectionReady={}, blockAtCam={}, remoteChunks={} (accepted={}, dropped={}),"
                            + " clientChunks={}, playerChunk={}",
                    poseOutOfRangeBlocks, cx, cz, loaded, SodiumChunks.sectionReady(cx, cy, cz),
                    mc.level.getBlockState(BlockPos.containing(camX, camY, camZ)),
                    RemoteChunks.size(), RemoteChunks.putCount(), RemoteChunks.dropCount(),
                    mc.level.getChunkSource().getLoadedChunksCount(), mc.player.chunkPosition());
        } catch (Throwable t) {
            F4HudMod.LOGGER.warn("[F4Hud] far probe failed", t);
        }
    }


    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        // 装有 Iris 时（无论光影开关）：Iris 在 renderLevel 返回时才合成主画面，这里既拷不到成品，
        // 二次渲染还会污染它的 G-Buffer；更致命的是嵌套调用结束时 Iris 把自己的 pipeline 字段置 null，
        // 外层 renderLevel 的 weather/translucents 处理器随后 NPE 直接崩溃（1.1.4 的崩溃原因）。
        // 所以只要装了 Iris，整个 RenderLevelStage 通道都让给 RenderGuiEvent.Pre。
        if (irisMode()) {
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            // 冻结快照：世界全部画完（此时主画面里就是玩家看到的视角，还没画 GUI），直接把它缩放到小窗纹理。
            if (PipState.active) {
                Minecraft mc = Minecraft.getInstance();
                if (mc.level != null && mc.player != null) {
                    if (pendingCopyCapture) {
                        try {
                            ensureTargets(mc);
                            copyMainFramebuffer(mc);
                            pendingCopyCapture = false;
                            hasFrame = true;
                            failed = false;
                            poseOutOfRange = false;
                        } catch (Throwable t) {
                            pendingCopyCapture = false;
                            failed = true;
                            F4HudMod.LOGGER.error("[F4Hud] frozen frame capture failed", t);
                        }
                    }
                }
            }
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        if (pendingCopyCapture || !F4HudConfig.get().live) {
            // 冻结模式只走上面 AFTER_LEVEL 的拷贝路径
            return;
        }
        if (!PipState.active || rendering || failed) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        F4HudConfig cfg = F4HudConfig.get();
        long now = System.currentTimeMillis();
        boolean shouldRender;
        if (cfg.live) {
            shouldRender = hasFrame ? (now - lastFrameMillis >= Math.max(33, cfg.updateIntervalMs)) : true;
        } else {
            shouldRender = frameRequested || !hasFrame || now < warmupUntilMillis;
            if (shouldRender && now < warmupUntilMillis && sodiumTerrainIncomplete()
                    && now - warmupStartMillis < WARMUP_MAX_MS) {
                // Sodium 还没把当前相机附近的区块网格准备好：继续预热，最多 3 秒
                warmupUntilMillis = now + 100L;
            }
        }
        if (!shouldRender) {
            return;
        }
        renderFrame(mc, event);
    }

    /** 光影（Iris）开启时的渲染通道：Iris 要等 LevelRenderer.renderLevel 返回时才把世界合成进主画面，
     *  所以小窗的所有工作都挪到 RenderGuiEvent.Pre（成品已就绪、GUI 还没开始画）来做。 */
    @SubscribeEvent
    public static void onRenderGuiPre(RenderGuiEvent.Pre event) {
        if (!PipState.active || rendering) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        if (!irisMode()) {
            return;
        }
        if (mc.screen != null) {
            // 打开任意界面（ESC 菜单、设置、物品栏……）时不再在 GUI 阶段做整帧重渲染：
            // ① 界面里的文字/图标最密，任何渲染状态泄漏都会被放大成“字在闪”；
            // ② 默认 hideWithGui=true 时小窗本来就看不见，这一趟重渲染纯属浪费。
            return;
        }
        try {
            onShaderFrame(mc, event.getPartialTick());
        } catch (Throwable t) {
            failed = true;
            hasFrame = false;
            F4HudMod.LOGGER.error("[F4Hud] shader-mode frame failed", t);
        }
    }

    private static void onShaderFrame(Minecraft mc, DeltaTracker delta) {
        F4HudConfig cfg = F4HudConfig.get();
        long now = System.currentTimeMillis();
        if (F4HudConfig.SHADER_FOLLOW.equals(cfg.shaderMode)) {
            // 实时跟随视角：每帧（按刷新间隔）把当前光影画面缩进小窗
            if (hasFrame && now - lastFrameMillis < Math.max(33, cfg.updateIntervalMs)) {
                return;
            }
            captureMainScreen(mc);
            return;
        }
        if (F4HudConfig.SHADER_LIVE.equals(cfg.shaderMode) && (!shaderLiveBroken || now >= shaderLiveRetryAt)) {
            // 实验：在 GUI 阶段（主画面已由 Iris 合成完毕、GUI 还没开始画，是顶层调用、
            // 不是嵌套 renderLevel）用固定位姿再跑一遍完整渲染，含 Iris 管线。
            // 失败不永久放弃：按 5s/10s/20s/40s/60s 退避重试，避免世界加载期的一次性失败废掉实时模式。
            boolean due = !hasFrame || frameRequested || shaderLiveBroken
                    || now - lastFrameMillis >= Math.max(33, cfg.updateIntervalMs);
            if (!due) {
                return;
            }
            shaderLiveBroken = false;
            try {
                renderSecondPass(mc, mc.levelRenderer, delta, false);
                shaderLiveAttempts = 0;
            } catch (Throwable t) {
                shaderLiveBroken = true;
                shaderLiveAttempts++;
                shaderLiveRetryAt = System.currentTimeMillis()
                        + Math.min(60000L, 5000L << Math.min(shaderLiveAttempts - 1, 4));
                frameRequested = true;
                hasFrame = false;
                failed = false;
                if (shaderLiveAttempts == 1) {
                    F4HudMod.LOGGER.warn("[F4Hud] shader-mode realtime render failed; falling back to photo snapshot"
                            + " (settings -> shader mode, K). Detail:", t);
                } else {
                    F4HudMod.LOGGER.warn("[F4Hud] shader-mode realtime render still failing ({} attempt(s)): {}",
                            shaderLiveAttempts, String.valueOf(t));
                }
            }
            return;
        }
        // 默认：照片快照。光影下没法用固定位姿重渲染，就在按 F4 / F7 时把合成后的画面拍一张。
        if (frameRequested || !hasFrame) {
            captureMainScreen(mc);
        }
    }

    /** 光影模式下的小窗内容：直接把 Iris 合成好的主画面缩放拷进小窗纹理。 */
    private static void captureMainScreen(Minecraft mc) {
        try {
            ensureTargets(mc);
            copyMainFramebuffer(mc);
            hasFrame = true;
            failed = false;
            frameRequested = false;
            // 照片/跟随模式拷贝的就是玩家当前画面，没有“机位被夹”这回事，别挂越界角标
            poseOutOfRange = false;
            lastFrameMillis = System.currentTimeMillis();
        } catch (Throwable t) {
            failed = true;
            hasFrame = false;
            F4HudMod.LOGGER.error("[F4Hud] photo capture failed", t);
        }
    }

    /** 是否走 Iris 兼容通道。判据是「有没有装 Iris」而不是「光影开没开」：
     *  即便光影关着，Iris 的 mixin 仍会在 renderLevel 里管理 pipeline，嵌套第二次 renderLevel
     *  同样会把外层状态搞坏（NPE 崩溃）。状态变化时自动请求重画。 */
    private static boolean irisMode() {
        boolean loaded = IrisCompat.isIrisLoaded();
        if (loaded != lastIrisLoaded) {
            lastIrisLoaded = loaded;
            frameRequested = true;
            failed = false;
            hasFrame = false;
            shaderLiveBroken = false;
            shaderLiveAttempts = 0;
            shaderLiveRetryAt = 0L;
            F4HudMod.LOGGER.info("[F4Hud] Iris {}; PiP uses the {}",
                    loaded ? "detected" : "not present",
                    loaded ? "GUI-stage path (photo / follow / experimental live)" : "second-pass path");
        }
        return loaded;
    }

    private static void renderFrame(Minecraft mc, RenderLevelStageEvent event) {
        try {
            renderSecondPass(mc, event.getLevelRenderer(), event.getPartialTick(), true);
        } catch (Throwable t) {
            failed = true;
            hasFrame = false;
            F4HudMod.LOGGER.error("[F4Hud] PIP render failed; the overlay will show a hint instead", t);
        }
    }

    /** 用固定位姿把世界重新渲染一遍，渲染进主帧缓冲再缩到小窗（原版/Sodium 路径）。 */
    private static void renderSecondPass(Minecraft mc, LevelRenderer levelRenderer, DeltaTracker delta,
                                          boolean insideFramePass) throws Throwable {
        if (insideFramePass && IrisCompat.isIrisLoaded()) {
            // 兜底：Iris 存在时绝不在 RenderLevelStage 内部「嵌套」调用 renderLevel（1.1.4 崩溃根因）。
            // 注意：GUI 阶段（RenderGuiEvent.Pre）那一次是顶层调用、不是嵌套，必须放行，
            // 否则“实时快照(实验)”永远退回照片快照（1.1.5 的 bug）。
            throw new IllegalStateException("nested second-pass render skipped: Iris is installed");
        }
        float partialTick = delta.getGameTimeDeltaPartialTick(false);
        F4HudConfig cfg = F4HudConfig.get();

        // 两种模式用的都是「按 F4 那一刻捕获的固定位姿」：
        //   冻结快照 = 只渲染一帧；实时快照 = 按间隔持续用同一固定位姿重渲染，
        //   所以画面会随世界变化（生物移动、方块改动、机器运转）刷新，但永远不会跟着玩家当前视角走。
        double camX;
        double camY;
        double camZ;
        float camYaw;
        float camPitch;
        if (PipState.poseCaptured) {
            camX = PipState.camX;
            camY = PipState.camY;
            camZ = PipState.camZ;
            camYaw = PipState.camYaw;
            camPitch = PipState.camPitch;
        } else {
            Camera mainCamera = mc.gameRenderer.getMainCamera();
            Vec3 mainPos = mainCamera.getPosition();
            camX = mainPos.x;
            camY = mainPos.y;
            camZ = mainPos.z;
            camYaw = mainCamera.getYRot();
            camPitch = mainCamera.getXRot();
        }

        // 机位在你自己的区块视野之外时：
        //   单人存档 + Sodium → 服务端已经把机位那一带的区块当成「另一名玩家」推过来了（RemoteViewStreamer），
        //                        照原样从固定机位渲染，这就是真·独立镜头；
        //   联机 / 没装 Sodium → 远处区块拿不到（原版渲染器只按玩家位置建区块网格），保留最后一帧并角标提示。
        if (PipState.poseCaptured) {
            boolean far = poseIsFar(mc, partialTick, camX, camY, camZ);
            int rd = Math.max(4, mc.options.renderDistance().get());
            if (far && !canRenderFar(mc)) {
                if (!poseOutOfRange) {
                    poseOutOfRange = true;
                    poseFarStreaming = false;
                    shaderLiveBroken = false;
                    shaderLiveAttempts = 0;
                    shaderLiveRetryAt = 0L;
                    F4HudMod.LOGGER.info("[F4Hud] PiP pose is {} blocks away from the player (render distance {} chunks);"
                                    + " far chunks are only streamed in singleplayer with Sodium, keeping the last frame",
                            poseOutOfRangeBlocks, rd);
                }
                return;
            }
            if (!far) {
                if (poseOutOfRange || poseFarStreaming) {
                    F4HudMod.LOGGER.info("[F4Hud] PiP pose back inside render distance ({} blocks, limit {});"
                            + " rendering from the original pose again", poseOutOfRangeBlocks, Math.round(poseRangeLimit));
                }
                poseOutOfRange = false;
                poseFarStreaming = false;
            } else if (!poseFarStreaming) {
                poseFarStreaming = true;
                poseOutOfRange = false;
                F4HudMod.LOGGER.info("[F4Hud] PiP pose is {} blocks away from the player; streaming that area"
                                + " (singleplayer, render distance {} chunks)", poseOutOfRangeBlocks, rd);
            }
            if (poseFarStreaming) {
                logFarProbe(mc, camX, camY, camZ);
            }
        }

        RenderTarget mainTarget = mc.getMainRenderTarget();
        // 主画面被我们清屏后如果渲染中途抛异常，必须保证主画面被还原，否则这一帧的 GUI/世界会花掉
        boolean[] mainRestored = {false};
        rendering = true;
        try {
            ensureTargets(mc);

            // 第二台相机：先让原版 Camera.setup 填好内部状态，再把位姿强制覆盖成我们捕获的位姿。
            // （CamUtilities 等模组会 mixin 改写 setup 的位姿，所以覆盖必须放在 setup 之后。）
            // 关键：detached 必须传 false。
            // detached=true 会让 LevelRenderer 把「本地玩家模型」也渲染出来（第三人称下就是你自己站在画面里，
            // 还会随动作闪烁）；只有 camera.getEntity()==玩家 且 !isDetached() 时原版才会跳过本地玩家。
            // 位姿本来就是下面强制覆盖的，所以 detached 参数不影响小窗看向哪里。
            Camera camera;
            if (Boolean.getBoolean("f4hud.debugMainCamera")) {
                // 调试：直接用主视角相机（应与主画面完全一致），用来验证矩阵/剔除调用是否正确
                camera = mc.gameRenderer.getMainCamera();
            } else {
                camera = new Camera();
                // 原版只有在“相机不是玩家本人视角”（detached）时才会渲染本地玩家模型。
                // 相机刚按 F4 时就在玩家脑袋里，画自己只会看到头内部，所以离得近时不画，
                // 玩家走开 2.5 格以后就能在小窗里看到自己了。
                double eyeDistSq = mc.player.getEyePosition(partialTick).distanceToSqr(camX, camY, camZ);
                boolean showSelf = cfg.showPlayer && eyeDistSq > 6.25;
                camera.setup(mc.level, mc.player, showSelf, false, partialTick);
                setCameraPose(camera, camX, camY, camZ, camYaw, camPitch);
                if (Boolean.getBoolean("f4hud.debugLog")) {
                    long nowMs = System.currentTimeMillis();
                    if (nowMs - lastDebugMillis > 1000L) {
                        lastDebugMillis = nowMs;
                        F4HudMod.LOGGER.info("[F4Hud] pip cam: showSelf={} eyeDist={} camEntity={} detached={} camPos={} player={}",
                                showSelf, Math.round(Math.sqrt(eyeDistSq) * 100) / 100.0,
                                camera.getEntity(), camera.isDetached(),
                                mc.player.getEyePosition(partialTick), mc.player.position());
                    }
                }
            }

            Matrix4f projection = new Matrix4f().setPerspective(
                    (float) Math.toRadians(cfg.fov), (float) PIP_W / (float) PIP_H, NEAR, FAR);
            // 与原版 GameRenderer 一致：modelView 只含旋转（共轭四元数），平移由 renderLevel 内部用
            // Camera.getPosition() 处理；矩阵顺序必须是 (modelView, projection)。
            Matrix4f modelView = new Matrix4f().rotation(camera.rotation().conjugate(new Quaternionf()));
            Vec3 cameraPos = camera.getPosition();

            // 渲染到主画面再拷走，最后把主画面恢复：
            // 这样区块渲染仍然走“主帧缓冲 + 主渲染管线”，Sodium 才不会画歪（直接画到自定义 FBO 会错位）。
            RenderTarget main = mc.getMainRenderTarget();
            ensureSaveTarget(main.width, main.height);
            // 颜色和深度一起备份：GUI 阶段主画面的深度已经画完，别的模组/光影后处理可能还要读，
            // 我们清屏重画会把深度冲掉，所以渲染完必须连深度一起还原。
            blitFramebuffer(main.frameBufferId, saveTarget.frameBufferId, main.width, main.height,
                    saveTarget.width, saveTarget.height);
            blitDepthFramebuffer(main.frameBufferId, saveTarget.frameBufferId, main.width, main.height);
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, main.frameBufferId);
            // 清屏前先把“能不能写”的状态强制成正常值：GUI 阶段可能残留 scissor（上一个界面元素
            // 留下的裁剪框）和 colorMask/depthMask，残留的 scissor 会让这次 clear 只清一小块，
            // 旧画面就会露在小窗里；depthMask=false 则深度根本清不掉，第二次渲染全被旧深度挡住。
            RenderSystem.disableScissor();
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.depthMask(true);
            // 颜色+深度一起清：主画面此刻还是玩家当前视角的内容，只要第二次渲染有没覆盖到的像素
            // （云、雾、透明方块、没被区块覆盖的边角），不清颜色就会“透出”主视角的方块。
            RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT, true);
            Object cullState = null;
            // 关键：原版 renderLevel 只会把自己拿到的 modelView 乘到「当前模型视图矩阵栈顶」上，
            // 而此刻栈顶还留着主视角那一帧的旋转。不先清掉的话，第二次渲染里所有用栈顶矩阵画的东西
            // （生物、方块实体、掉落物……）都会被再转一次，于是小窗里看不到它们、或者位置乱飞。
            // 同时把投影也换成小窗的投影（原版是用 RenderSystem 里的投影画实体的）。
            Matrix4f previousProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
            // 投影排序也必须原样还原：GUI 阶段原版用的是 VertexSorting.ORTHOGRAPHIC_Z，而文字类
            // RenderType（sortOnUpload=true）在 flush 时会用 RenderSystem.getVertexSorting() 给自己
            // 的四边形排序。以前这里硬写成 DISTANCE_TO_ORIGIN，排序就泄漏到同一帧后面的 GUI 绘制上；
            // 实时模式每 updateIntervalMs(默认 100ms) 才重渲染一次，于是“泄漏帧 / 正常帧”交替出现，
            // 屏幕上的字与它的阴影/背景板顺序来回颠倒，看起来就是以 10Hz 闪烁。
            VertexSorting previousSorting = RenderSystem.getVertexSorting();
            Matrix4fStack modelViewStack = RenderSystem.getModelViewStack();
            modelViewStack.pushMatrix();
            modelViewStack.identity();
            try {
                RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);
                RenderSystem.applyModelViewMatrix();
                // 用第二相机的位姿重建剔除视锥，否则会用主视角的视锥把区块全部剔除掉
                if (!Boolean.getBoolean("f4hud.debugNoCullFrustum")) {
                    levelRenderer.prepareCullFrustum(cameraPos, modelView, projection);
                }
                // EntityCulling 按“主视角”缓存每个生物/方块实体的可见性：第二次渲染里它会把
                // 只有小窗才看得见的东西（箱子、木桶、生物）剔掉，转视角时它们就会突然出现/消失。
                // 这里只在本帧的第二次渲染期间临时关掉它的剔除，渲染完立刻恢复。
                cullState = Boolean.getBoolean("f4hud.debugNoEcCompat") ? null : EntityCullingCompat.suppress();
                levelRenderer.renderLevel(delta, false, camera, mc.gameRenderer,
                        mc.gameRenderer.lightTexture(), modelView, projection);
            } finally {
                EntityCullingCompat.restore(cullState);
                modelViewStack.popMatrix();
                RenderSystem.setProjectionMatrix(previousProjection, previousSorting);
                RenderSystem.applyModelViewMatrix();
            }

            // 主画面 -> 小窗纹理（缩放）
            blitFramebuffer(main.frameBufferId, target.frameBufferId, main.width, main.height, PIP_W, PIP_H);
            // 恢复主画面
            blitFramebuffer(saveTarget.frameBufferId, main.frameBufferId, saveTarget.width, saveTarget.height,
                    main.width, main.height);
            blitDepthFramebuffer(saveTarget.frameBufferId, main.frameBufferId, main.width, main.height);
            mainRestored[0] = true;
            captureFrame();

            hasFrame = true;
            frameRequested = false;
            lastFrameMillis = System.currentTimeMillis();
        } finally {
            rendering = false;
            if (!mainRestored[0] && saveTarget != null) {
                // 中途失败：把主画面（颜色+深度）还回去，避免这一帧出现花屏
                try {
                    blitFramebuffer(saveTarget.frameBufferId, mainTarget.frameBufferId,
                            saveTarget.width, saveTarget.height, mainTarget.width, mainTarget.height);
                    blitDepthFramebuffer(saveTarget.frameBufferId, mainTarget.frameBufferId,
                            mainTarget.width, mainTarget.height);
                } catch (Throwable ignored) {
                }
            }
            try {
                target.unbindWrite();
            } catch (Throwable ignored) {
            }
            try {
                mainTarget.bindWrite(false);
            } catch (Throwable ignored) {
            }
            // 把世界渲染留下的 GL 状态恢复成 GUI 阶段期望的状态
            RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
        }
    }


    /** 把主画面（当前世界渲染结果）缩放到小窗 FBO，再读回上传。GPU 缩放,不经过第二次世界渲染。 */
    private static void copyMainFramebuffer(Minecraft mc) {
        RenderTarget main = mc.getMainRenderTarget();
        try {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target.frameBufferId);
            GL30.glBlitFramebuffer(0, 0, main.width, main.height, 0, 0, PIP_W, PIP_H,
                    GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
        } finally {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, main.frameBufferId);
        }
        RenderSystem.bindTexture(target.getColorTextureId());
        image.downloadTexture(0, false);
        image.applyToAllPixels(color -> color | 0xFF000000);
        image.flipY();
        texture.upload();
    }

    /** 把离屏颜色纹理读回 CPU 并上传为 DynamicTexture。 */
    private static void captureFrame() {
        RenderSystem.bindTexture(target.getColorTextureId());
        image.downloadTexture(0, false);
        // 世界渲染会把天空/半透明部分的 alpha 写成 0，GUI 的 blit 是带 alpha 混合的，
        // alpha=0 会让小窗整块透明，所以这里统一强制 alpha=255。
        image.applyToAllPixels(color -> color | 0xFF000000);
        image.flipY();
        texture.upload();
    }

    /** 在 GUI 阶段把纹理画到屏幕角落。 */
    public static void draw(GuiGraphics graphics) {
        if (!PipState.active) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        F4HudConfig cfg = F4HudConfig.get();
        if (cfg.hideWithGui && mc.options.hideGui) {
            return;
        }
        int screenW = graphics.guiWidth();
        int screenH = graphics.guiHeight();
        // 宽度按屏宽百分比算（默认 30%），左上角小窗口在 GUI 缩放变化时也不会突然占满屏
        int width = Math.max(48, Math.min(Math.round(screenW * cfg.widthPercent / 100.0f), screenW - 8));
        int height = Math.max(27, Math.round(width * 9.0f / 16.0f));
        boolean left = cfg.anchor.endsWith("LEFT");
        boolean top = cfg.anchor.startsWith("TOP");
        int x = left ? cfg.offsetX : screenW - cfg.offsetX - width;
        int y = top ? cfg.offsetY : screenH - cfg.offsetY - height;

        if (failed || texture == null || !hasFrame) {
            drawHint(mc, graphics, x, y, width, height);
            return;
        }
        if (cfg.border) {
            graphics.fill(x - 2, y - 2, x + width + 2, y + height + 2, 0xFF000000);
            graphics.fill(x - 1, y - 1, x + width + 1, y + height + 1, 0xFF1A1A1A);
        }
        graphics.setColor(1.0f, 1.0f, 1.0f, cfg.opacity);
        graphics.blit(textureLocation, x, y, width, height, 0.0f, 0.0f, PIP_W, PIP_H, PIP_W, PIP_H);
        graphics.setColor(1.0f, 1.0f, 1.0f, 1.0f);
        if (poseOutOfRange) {
            // 这一帧是“跟随玩家视野”的降级画面：标一下，免得以为固定机位还活着
            drawOutOfRangeBadge(mc, graphics, x, y, width, height);
        }
    }

    /** 越界降级提示：小窗顶部一条半透明白带 + 橙色文字（1.1.9 引入，1.1.10 改为「已切跟随」口径）。 */
    private static void drawOutOfRangeBadge(Minecraft mc, GuiGraphics graphics, int x, int y, int width, int height) {
        try {
            Component message = Component.translatable("f4hud.hint.out_of_range", Math.round(poseOutOfRangeBlocks * 10.0) / 10.0);
            graphics.fill(x, y, x + width, y + 12, 0x66FFFFFF);
            graphics.drawString(mc.font, message, x + 4, y + 2, 0xFFCC00, false);
        } catch (Throwable t) {
            F4HudMod.LOGGER.error("[F4Hud] out-of-range badge draw failed", t);
        }
    }

    private static void drawHint(Minecraft mc, GuiGraphics graphics, int x, int y, int width, int height) {
        try {
            graphics.fill(x - 1, y - 1, x + width + 1, y + height + 1, 0xFF000000);
            graphics.fill(x, y, x + width, y + height, 0x80000000);
            Component message = Component.translatable(failed ? "f4hud.hint.failed" : "f4hud.hint.waiting");
            graphics.drawString(mc.font, message, x + 6, y + 6, 0xFFFFFF, false);
        } catch (Throwable t) {
            F4HudMod.LOGGER.error("[F4Hud] hint draw failed", t);
        }
    }

    /** 软性探测 Sodium：它的区块网格是否已经渲染完成（没装 Sodium 时恒为 true）。 */
    private static boolean sodiumTerrainIncomplete() {
        if (!sodiumChecked) {
            sodiumChecked = true;
            try {
                Class<?> cls = Class.forName("net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer");
                sodiumInstanceMethod = cls.getMethod("instanceNullable");
                sodiumTerrainCompleteMethod = cls.getMethod("isTerrainRenderComplete");
            } catch (Throwable ignored) {
                sodiumInstanceMethod = null;
                sodiumTerrainCompleteMethod = null;
            }
        }
        if (sodiumInstanceMethod == null) {
            return false;
        }
        try {
            Object renderer = sodiumInstanceMethod.invoke(null);
            if (renderer == null) {
                return false;
            }
            return !((Boolean) sodiumTerrainCompleteMethod.invoke(renderer));
        } catch (Throwable t) {
            sodiumInstanceMethod = null;
            return false;
        }
    }

    private static void ensureSaveTarget(int width, int height) {
        if (saveTarget == null || saveTarget.width != width || saveTarget.height != height) {
            if (saveTarget != null) {
                saveTarget.destroyBuffers();
            }
            saveTarget = new TextureTarget(width, height, true, false);
            saveTarget.createBuffers(width, height, false);
        }
    }

    /** 同尺寸之间拷深度缓冲（glBlitFramebuffer 拷深度要求源和目标尺寸一致）。 */
    private static void blitDepthFramebuffer(int readFbo, int drawFbo, int width, int height) {
        try {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFbo);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo);
            GL30.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height,
                    GL11.GL_DEPTH_BUFFER_BIT, GL11.GL_NEAREST);
        } catch (Throwable ignored) {
            // 深度附件格式不一致时 GL 会拒绝；不足以让整帧失败
        } finally {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
        }
    }

    private static void blitFramebuffer(int readFbo, int drawFbo, int readW, int readH, int drawW, int drawH) {
        try {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFbo);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo);
            GL30.glBlitFramebuffer(0, 0, readW, readH, 0, 0, drawW, drawH,
                    GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
        } finally {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
        }
    }

    private static void ensureTargets(Minecraft mc) {
        if (target == null) {
            target = new TextureTarget(PIP_W, PIP_H, true, false);
            target.setClearColor(0.0f, 0.0f, 0.0f, 1.0f);
            target.createBuffers(PIP_W, PIP_H, false);
        }
        if (image == null) {
            image = new NativeImage(PIP_W, PIP_H, false);
        }
        if (texture == null) {
            texture = new DynamicTexture(image);
            texture.setFilter(false, false);
            textureLocation = ResourceLocation.fromNamespaceAndPath(F4HudMod.MOD_ID, "pip");
            mc.getTextureManager().register(textureLocation, texture);
        }
    }

    private static void setCameraPose(Camera camera, double x, double y, double z, float yaw, float pitch) {
        try {
            if (methodSetPosition == null) {
                methodSetPosition = Camera.class.getDeclaredMethod("setPosition", double.class, double.class, double.class);
                methodSetPosition.setAccessible(true);
            }
            if (methodSetRotation == null) {
                methodSetRotation = Camera.class.getDeclaredMethod("setRotation", float.class, float.class);
                methodSetRotation.setAccessible(true);
            }
            methodSetPosition.invoke(camera, x, y, z);
            methodSetRotation.invoke(camera, yaw, pitch);
        } catch (Throwable t) {
            throw new IllegalStateException("cannot set PiP camera pose", t);
        }
    }
}