package com.example.f4hud.client;

import com.example.f4hud.F4HudMod;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Locale;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;

/**
 * F4Hud 设置界面（参考 Vantage 的“每个功能都能在游戏内开关/微调”做法）。
 */
public class F4HudConfigScreen extends Screen {
    private static final int ROW = 24;
    private static final int WIDGET_W = 150;
    private static final int GAP = 8;

    private final Screen parent;
    private final F4HudConfig config = F4HudConfig.get();

    public F4HudConfigScreen(Screen parent) {
        super(Component.translatable("f4hud.screen.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int totalW = WIDGET_W * 2 + GAP;
        int x1 = this.width / 2 - totalW / 2;
        int x2 = x1 + WIDGET_W + GAP;
        int y1 = 36;
        int y2 = 36;

        // 左列：外观
        addRenderableWidget(Button.builder(anchorLabel(), button -> {
            this.config.nextAnchor();
            button.setMessage(anchorLabel());
            PipRenderer.requestFrame();
        }).bounds(x1, y1, WIDGET_W, 20).build());
        y1 += ROW;

        addRenderableWidget(new ValueSlider(x1, y1, WIDGET_W, 20, "f4hud.option.width", 10, 90, 1, 0,
                () -> this.config.widthPercent, value -> this.config.widthPercent = (int) Math.round(value)) {
            @Override
            protected String suffix() {
                return "%";
            }
        });
        y1 += ROW;

        addRenderableWidget(new ValueSlider(x1, y1, WIDGET_W, 20, "f4hud.option.fov", 30, 110, 1, 0,
                () -> this.config.fov, value -> this.config.fov = (float) value) {
            @Override
            protected String suffix() {
                return "\u00B0";
            }
        });
        y1 += ROW;

        addRenderableWidget(new ValueSlider(x1, y1, WIDGET_W, 20, "f4hud.option.opacity", 15, 100, 1, 0,
                () -> this.config.opacity * 100.0f, value -> this.config.opacity = (float) (value / 100.0f)) {
            @Override
            protected String suffix() {
                return "%";
            }
        });
        y1 += ROW;

        addRenderableWidget(Button.builder(toggleLabel("f4hud.option.border", this.config.border), button -> {
            this.config.border = !this.config.border;
            button.setMessage(toggleLabel("f4hud.option.border", this.config.border));
            PipRenderer.requestFrame();
        }).bounds(x1, y1, WIDGET_W, 20).build());
        y1 += ROW;

        addRenderableWidget(Button.builder(toggleLabel("f4hud.option.show_player", this.config.showPlayer), button -> {
            this.config.showPlayer = !this.config.showPlayer;
            button.setMessage(toggleLabel("f4hud.option.show_player", this.config.showPlayer));
            PipRenderer.requestFrame();
        }).bounds(x1, y1, WIDGET_W, 20).build());
        y1 += ROW;

        // 右列：行为
        addRenderableWidget(Button.builder(modeLabel(), button -> {
            this.config.live = !this.config.live;
            button.setMessage(modeLabel());
            PipRenderer.requestFrame();
        }).bounds(x2, y2, WIDGET_W, 20).build());
        y2 += ROW;

        if (IrisCompat.isIrisLoaded()) {
            addRenderableWidget(Button.builder(shaderModeLabel(), button -> {
                this.config.nextShaderMode();
                button.setMessage(shaderModeLabel());
                PipRenderer.requestFrame();
            }).bounds(x2, y2, WIDGET_W, 20).build());
            y2 += ROW;
        }

        addRenderableWidget(new ValueSlider(x2, y2, WIDGET_W, 20, "f4hud.option.interval", 33, 500, 1, 0,
                () -> this.config.updateIntervalMs, value -> this.config.updateIntervalMs = (int) Math.round(value)) {
            @Override
            protected String suffix() {
                return " ms";
            }
        });
        y2 += ROW;

        addRenderableWidget(Button.builder(toggleLabel("f4hud.option.hide_gui", this.config.hideWithGui), button -> {
            this.config.hideWithGui = !this.config.hideWithGui;
            button.setMessage(toggleLabel("f4hud.option.hide_gui", this.config.hideWithGui));
        }).bounds(x2, y2, WIDGET_W, 20).build());
        y2 += ROW;

        addRenderableWidget(new ValueSlider(x2, y2, WIDGET_W, 20, "f4hud.option.offset_x", 0, 200, 1, 0,
                () -> this.config.offsetX, value -> this.config.offsetX = (int) Math.round(value)) {
            @Override
            protected String suffix() {
                return " px";
            }
        });
        y2 += ROW;

        addRenderableWidget(new ValueSlider(x2, y2, WIDGET_W, 20, "f4hud.option.offset_y", 0, 200, 1, 0,
                () -> this.config.offsetY, value -> this.config.offsetY = (int) Math.round(value)) {
            @Override
            protected String suffix() {
                return " px";
            }
        });

        int doneY = Math.min(y1 + ROW + 6, this.height - 28);
        addRenderableWidget(Button.builder(Component.translatable("f4hud.done"), button -> this.onClose())
                .bounds(this.width / 2 - 60, doneY, 120, 20).build());
    }

    private Component anchorLabel() {
        String key;
        switch (this.config.anchor) {
            case F4HudConfig.ANCHOR_TOP_LEFT -> key = "f4hud.anchor.top_left";
            case F4HudConfig.ANCHOR_BOTTOM_RIGHT -> key = "f4hud.anchor.bottom_right";
            case F4HudConfig.ANCHOR_BOTTOM_LEFT -> key = "f4hud.anchor.bottom_left";
            default -> key = "f4hud.anchor.top_right";
        }
        return Component.translatable("f4hud.option.anchor", Component.translatable(key));
    }

    private Component modeLabel() {
        return Component.translatable("f4hud.option.mode",
                Component.translatable(this.config.live ? "f4hud.mode.live" : "f4hud.mode.frozen"));
    }

    private Component shaderModeLabel() {
        String key;
        switch (this.config.shaderMode) {
            case F4HudConfig.SHADER_FOLLOW -> key = "f4hud.shader.follow";
            case F4HudConfig.SHADER_LIVE -> key = "f4hud.shader.live";
            default -> key = "f4hud.shader.photo";
        }
        return Component.translatable("f4hud.option.shader_mode", Component.translatable(key));
    }

    private static Component toggleLabel(String key, boolean value) {
        return Component.translatable(key, Component.translatable(value ? "f4hud.value.on" : "f4hud.value.off"));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics, mouseX, mouseY, partialTick);
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 14, 0xFFFFFF);
    }

    @Override
    public void removed() {
        this.config.sanitize();
        F4HudConfig.save();
        PipRenderer.requestFrame();
        super.removed();
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    /** 带后缀、可步进的通用滑条。 */
    private static class ValueSlider extends AbstractSliderButton {
        private final String key;
        private final double min;
        private final double max;
        private final double step;
        private final double decimals;
        private final DoubleSupplier getter;
        private final DoubleConsumer setter;

        ValueSlider(int x, int y, int width, int height, String key, double min, double max, double step,
                    int decimals, DoubleSupplier getter, DoubleConsumer setter) {
            super(x, y, width, height, Component.empty(),
                    (Math.max(min, Math.min(max, getter.getAsDouble())) - min) / (max - min));
            this.key = key;
            this.min = min;
            this.max = max;
            this.step = step;
            this.decimals = decimals;
            this.getter = getter;
            this.setter = setter;
            this.updateMessage();
        }

        protected String suffix() {
            return "";
        }

        private double current() {
            double raw = this.min + this.value * (this.max - this.min);
            if (this.step > 0) {
                raw = Math.round(raw / this.step) * this.step;
            }
            return Math.max(this.min, Math.min(this.max, raw));
        }

        @Override
        protected void updateMessage() {
            if (this.key == null) {
                return;
            }
            double value = current();
            String text = this.decimals > 0
                    ? String.format(Locale.ROOT, "%." + (int) this.decimals + "f", value)
                    : Long.toString(Math.round(value));
            this.setMessage(Component.translatable(this.key, text + suffix()));
        }

        @Override
        protected void applyValue() {
            if (this.getter == null) {
                return;
            }
            this.setter.accept(current());
            this.updateMessage();
            PipRenderer.requestFrame();
        }
    }
}
