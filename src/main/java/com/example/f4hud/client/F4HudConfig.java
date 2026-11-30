package com.example.f4hud.client;

import com.example.f4hud.F4HudMod;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 客户端配置：保存为 config/f4hud-client.json，参考 CamUtilities 的 Gson 配置做法。
 */
public final class F4HudConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final String ANCHOR_TOP_RIGHT = "TOP_RIGHT";
    public static final String ANCHOR_TOP_LEFT = "TOP_LEFT";
    public static final String ANCHOR_BOTTOM_RIGHT = "BOTTOM_RIGHT";
    public static final String ANCHOR_BOTTOM_LEFT = "BOTTOM_LEFT";
    private static final String[] ANCHORS = {
            ANCHOR_TOP_RIGHT, ANCHOR_TOP_LEFT, ANCHOR_BOTTOM_RIGHT, ANCHOR_BOTTOM_LEFT
    };

    /** 光影（Iris）开着时的显示方式。 */
    public static final String SHADER_PHOTO = "PHOTO";
    public static final String SHADER_FOLLOW = "FOLLOW";
    public static final String SHADER_LIVE = "LIVE";
    private static final String[] SHADER_MODES = {SHADER_PHOTO, SHADER_FOLLOW, SHADER_LIVE};

    private static F4HudConfig instance;

    /** 小窗位置。 */
    public String anchor = ANCHOR_TOP_RIGHT;
    /** 小窗宽度：占屏幕 GUI 宽度的百分比（10~90），默认 30%。改成百分比是为了适配不同 GUI 缩放/分辨率。 */
    public int widthPercent = 30;
    /** 距离屏幕边缘的偏移。 */
    public int offsetX = 12;
    public int offsetY = 12;
    /** 是否绘制外边框。 */
    public boolean border = true;
    /** 不透明度 0.15 ~ 1.0。 */
    public float opacity = 1.0f;
    /** 小窗画面的视野角度。 */
    public float fov = 70.0f;
    /**
     * false = 冻结快照：按 F4 只渲染一帧，之后画面完全不动。
     * true  = 实时快照：相机位姿仍固定在按 F4 那一刻，但每隔 updateIntervalMs 毫秒用同一固定位姿重渲染，
     *         所以世界里的变化（生物、方块、机器）会实时反映到小窗里，但小窗不会跟着玩家当前视角走。
     *         注意：这条路径要求没有装 Iris；装了 Iris 的实例请改用 shaderMode（见下）。
     */
    public boolean live = false;
    public int updateIntervalMs = 100;
    /** 按 F1 隐藏界面时一起隐藏。 */
    public boolean hideWithGui = true;
    /**
     * 小窗里是否画出自己的角色（实验性，默认关）。
     * 小窗相机就在你按 F4 那一刻的眼睛位置：离得近（<2.5 格）时不画，
     * 走开以后才会画自己。原版对“相机本体”的渲染有额外处理，
     * 自己模型的位置会偏高约 1.6 格，所以默认关闭。
     */
    public boolean showPlayer = false;
    /**
     * 装有 Iris（光影模组）的实例里小窗怎么显示。只要装了 Iris，哪怕光影关着，
     * 也不能在 renderLevel 内部再嵌套一次 renderLevel（Iris 的生命周期状态会被破坏，1.1.4 的崩溃原因），
     * 所以这时只能走 GUI 阶段通道：
     *   PHOTO  = 照片快照（默认）：按 F4 / F7 时把合成好的画面拍一张，稳定、一定正确；
     *   FOLLOW = 实时跟随视角：每帧（按刷新间隔）把小窗更新成你当前看到的画面（会跟随视角）；
     *   LIVE   = 实验：在 GUI 阶段用固定位姿重跑一遍完整渲染，失败会自动退回 PHOTO。
     */
    public String shaderMode = SHADER_PHOTO;

    private F4HudConfig() {
    }

    public static F4HudConfig get() {
        if (instance == null) {
            instance = load();
        }
        return instance;
    }

    public static String[] anchors() {
        return ANCHORS.clone();
    }

    public String nextShaderMode() {
        for (int i = 0; i < SHADER_MODES.length; i++) {
            if (SHADER_MODES[i].equals(this.shaderMode)) {
                this.shaderMode = SHADER_MODES[(i + 1) % SHADER_MODES.length];
                return this.shaderMode;
            }
        }
        this.shaderMode = SHADER_PHOTO;
        return this.shaderMode;
    }

    public String nextAnchor() {
        for (int i = 0; i < ANCHORS.length; i++) {
            if (ANCHORS[i].equals(this.anchor)) {
                this.anchor = ANCHORS[(i + 1) % ANCHORS.length];
                return this.anchor;
            }
        }
        this.anchor = ANCHOR_TOP_RIGHT;
        return this.anchor;
    }

    public void sanitize() {
        boolean known = false;
        for (String a : ANCHORS) {
            if (a.equals(this.anchor)) {
                known = true;
                break;
            }
        }
        if (!known) {
            this.anchor = ANCHOR_TOP_RIGHT;
        }
        this.widthPercent = clampInt(this.widthPercent, 10, 90);
        this.offsetX = clampInt(this.offsetX, 0, 400);
        this.offsetY = clampInt(this.offsetY, 0, 400);
        if (Float.isNaN(this.opacity)) {
            this.opacity = 1.0f;
        }
        this.opacity = Math.max(0.15f, Math.min(1.0f, this.opacity));
        if (Float.isNaN(this.fov)) {
            this.fov = 70.0f;
        }
        this.fov = Math.max(30.0f, Math.min(110.0f, this.fov));
        this.updateIntervalMs = clampInt(this.updateIntervalMs, 33, 2000);
        boolean knownShaderMode = false;
        for (String m : SHADER_MODES) {
            if (m.equals(this.shaderMode)) {
                knownShaderMode = true;
                break;
            }
        }
        if (!knownShaderMode) {
            this.shaderMode = SHADER_PHOTO;
        }
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static Path configPath() {
        Minecraft mc = Minecraft.getInstance();
        Path dir = mc.gameDirectory.toPath().resolve("config");
        return dir.resolve("f4hud-client.json");
    }

    private static F4HudConfig load() {
        F4HudConfig cfg = new F4HudConfig();
        try {
            Path path = configPath();
            if (Files.exists(path)) {
                try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                    F4HudConfig loaded = GSON.fromJson(reader, F4HudConfig.class);
                    if (loaded != null) {
                        cfg = loaded;
                    }
                }
            }
        } catch (Throwable t) {
            F4HudMod.LOGGER.warn("[F4Hud] failed to read config, using defaults", t);
        }
        cfg.sanitize();
        instance = cfg;
        return cfg;
    }

    public static void save() {
        try {
            Path path = configPath();
            Files.createDirectories(path.getParent());
            try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                GSON.toJson(get(), writer);
            }
        } catch (Throwable t) {
            F4HudMod.LOGGER.warn("[F4Hud] failed to write config", t);
        }
    }
}
