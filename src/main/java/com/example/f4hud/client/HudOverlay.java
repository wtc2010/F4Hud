package com.example.f4hud.client;

import com.example.f4hud.F4HudMod;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

import static com.example.f4hud.F4HudMod.MOD_ID;

@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public class HudOverlay {

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        while (KeyBindings.TOGGLE_HUD.consumeClick()) {
            togglePip(mc);
        }
        // 刷新键有两个：F7（原有）与 R（别名）。同一次 tick 里两个都吃掉，避免连按丢键。
        boolean refresh = false;
        while (KeyBindings.REFRESH.consumeClick()) {
            refresh = true;
        }
        while (KeyBindings.REFRESH_ALT.consumeClick()) {
            refresh = true;
        }
        if (refresh) {
            refreshView(mc);
        }
        while (KeyBindings.OPEN_SETTINGS.consumeClick()) {
            if (mc.screen == null) {
                mc.setScreen(new F4HudConfigScreen(null));
            }
        }
        // 把冻结位姿交给单人存档的服务端：它会像对待另一名玩家那样，把机位那一带的区块加载并推过来。
        PipRenderer.publishRemoteView();
    }

    /** F7：把小窗的视角重新对齐到你现在的视角，并立刻重画。 */
    private static void refreshView(Minecraft mc) {
        if (!PipState.active || mc.player == null || mc.level == null) {
            return;
        }
        if (!CamCompat.captureDetachedPose()) {
            Camera camera = mc.gameRenderer.getMainCamera();
            PipState.capture(camera.getPosition(), camera.getYRot(), camera.getXRot());
        }
        PipRenderer.requestFrame();
        PipRenderer.requestCopyCapture();
        F4HudMod.LOGGER.info("[F4Hud] PiP view refreshed from the current camera");
    }

    private static void togglePip(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            PipState.deactivate();
            return;
        }
        boolean open = !PipState.active;
        PipState.active = open;
        if (open) {
            F4HudConfig cfg = F4HudConfig.get();
            // 两种模式都在按 F4 的这一刻捕获固定位姿；实时快照只是之后按间隔重渲染同一个位姿。
            // CamUtilities 的“分离相机”开着时，捕获的是分离相机的视角。
            if (!CamCompat.captureDetachedPose()) {
                Camera camera = mc.gameRenderer.getMainCamera();
                PipState.capture(camera.getPosition(), camera.getYRot(), camera.getXRot());
            }
            PipRenderer.onToggled();
            String mode = IrisCompat.isIrisLoaded()
                    ? "iris/" + cfg.shaderMode.toLowerCase(java.util.Locale.ROOT)
                    : (cfg.live ? "realtime-snapshot" : "frozen");
            F4HudMod.LOGGER.info("[F4Hud] PiP opened (mode={})", mode);
        } else {
            PipState.deactivate();
            F4HudMod.LOGGER.info("[F4Hud] PiP closed");
        }
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (PipState.active) {
            try {
                PipRenderer.draw(event.getGuiGraphics());
            } catch (Throwable t) {
                F4HudMod.LOGGER.error("[F4Hud] overlay draw failed", t);
            }
        }
    }
}
