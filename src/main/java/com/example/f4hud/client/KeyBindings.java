package com.example.f4hud.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

public class KeyBindings {
    public static final String CATEGORY = "category.f4hud";

    /** F4：打开 / 收起小窗。 */
    public static final KeyMapping TOGGLE_HUD = new KeyMapping(
            "key.f4hud.toggle",
            InputConstants.Type.KEYSYM,
            InputConstants.KEY_F4,
            CATEGORY
    );

    /** F7：把小窗的视角刷新成你现在的视角（冻结/照片模式会重新抓一张画面）。 */
    public static final KeyMapping REFRESH = new KeyMapping(
            "key.f4hud.refresh",
            InputConstants.Type.KEYSYM,
            InputConstants.KEY_F7,
            CATEGORY
    );

    /** R：刷新小窗视角的别名键（1.1.9 的越界提示写的就是“按 R”，但当时只绑了 F7，按 R 没反应）。 */
    public static final KeyMapping REFRESH_ALT = new KeyMapping(
            "key.f4hud.refresh_alt",
            InputConstants.Type.KEYSYM,
            InputConstants.KEY_R,
            CATEGORY
    );

    /** K：打开设置界面。 */
    public static final KeyMapping OPEN_SETTINGS = new KeyMapping(
            "key.f4hud.settings",
            InputConstants.Type.KEYSYM,
            InputConstants.KEY_K,
            CATEGORY
    );

    private KeyBindings() {
    }

    public static void register(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE_HUD);
        event.register(REFRESH);
        event.register(REFRESH_ALT);
        event.register(OPEN_SETTINGS);
    }
}
