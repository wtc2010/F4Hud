# F4Hud 1.1.17 —— 基于 Vantage / CamUtilities 的参考改造

## 这是什么

本目录是从 `f4hud-1.0.5.jar` 反解出来、并参考 `新建文件夹` 里的两个模组
（**Vantage**：客户端 HUD/设置界面；**CamUtilities**：相机缩放 / 分离相机 / 自定义视角）
重写后的 F4Hud 源码工程，产物在 `dist/`，最新到 `dist/f4hud-1.1.17.jar`。

> **1.1.9 的源码当时没回收**（只把成品拷进了整合包 `机械动力：航空学/mods/f4hud-1.1.9.jar`），
> 下面那条 1.1.9 记录是拿 `f4hud-1.1.8.jar` 与该 jar 逐类对比常量池 + javap 反汇编还原的。
> **1.1.10 已回到本目录的源码上**（在 1.1.8 源码基础上改，见版本记录），可直接 `python build.py` 重新打包。

## 改了什么

| # | 改动 | 说明 |
|---|------|------|
| 1 | **修复小窗黑屏（核心）** | 1.0.5 里第二次世界渲染呼叫 `LevelRenderer.renderLevel` 时把 **projection / modelView 两个矩阵传反了**，而且没有用第二相机重建剔除视锥，所以离屏画面只有天空/雾色。1.1.0 按原版 `GameRenderer` 的调用方式传 `(modelView, projection)`，并先 `prepareCullFrustum(相机位置, modelView, projection)`。 |
| 2 | 修复小窗透明 | 世界渲染会把颜色纹理 alpha 写成 0，GUI 的 `blit` 带 alpha 混合 → 小窗整块透明。现在读回纹理后统一强制 alpha=255。 |
| 3 | **游戏内设置界面**（参考 Vantage） | 按 **K** 打开（也可从 模组列表 → 配置 进入）：位置四角、小窗宽度（**占屏宽的百分比，默认 30%**）、视野 FOV、不透明度、边框、冻结/实时快照、刷新间隔、F1 隐藏、水平/垂直边距。 |
| 4 | **配置持久化** | `config/f4hud-client.json`（Gson，参考 CamUtilities 的配置做法），带范围校验。 |
| 5 | **CamUtilities 联动** | 软依赖（反射探测，没装也不影响）：开着它的“分离相机”时，按 F4 捕获的是分离相机的位姿；同时我们是在 `Camera.setup` 之后强制覆盖位姿，所以它的 CameraMixin 不会把小窗相机改花。 |
| 6 | **实时快照**模式 | 相机位姿永远固定在按 F4 那一刻，绝不跟随玩家当前视角；开启后按设定间隔（默认 100ms）用同一固定位姿重渲染，所以生物移动、方块改动、机器运转都会实时反映到小窗里。默认仍是冻结快照（只渲染一帧，性能友好）。 |
| 7 | 去掉刷屏日志和 glReadPixels 诊断 | 1.0.5 每帧打印几十行 `stage event`，一次测试刷出 6000+ 行日志，已清理。 |
| 8 | 渲染路径改为 CPU 回读 + DynamicTexture + 原版 blit | 不再把 FBO 纹理直接绑给自定义材质（那是最容易全黑的写法），改成“读回像素 → 上传 DynamicTexture → 原版 `GuiGraphics.blit`”。 |

## 版本记录

- **1.1.17（关窗不再让主画面闪一下）**
  - 现象（你的反馈）：「按下F4之后再按F4，大窗口会闪一下」。
  - 根因：关窗那一 tick 一次性给客户端发几百个 `ClientboundForgetLevelChunkPacket`（机位那一片区块），Sodium 在同一帧把整套区块网格重建成空，主画面缺一帧。
  - 修法：`CameraTracking.restore()` 只置「收尾中」状态，`drainPendingDrops()` 每 tick 只丢 `DROPS_PER_TICK = 24` 个，全丢完才 `install()` 原版视图并交还。期间 `ChunkMapMixin` 继续取消原版 `updateChunkTracking`，所以原版不会抢着一次性丢。
  - 日志：`camera chunk view released back to vanilla (... radius N)`。

- **1.1.16（关键：机位区块终于真的送到客户端，远景不再是天空）**
  - 现象：1.1.15 的日志长期是 `387 missing on the client, 0 queued last tick`——客户端一直缺三百多个机位区块，服务端却一个都不排。
  - 根因（javap 反编译 `client-1.21.1-20240808.144430-srg.jar` 确认）：`ChunkHolder.getChunkToSend()` = `sendSync.isDone() ? getTickingChunk() : null`，只有 **BLOCK_TICKING** 等级的区块才返回；`PlayerChunkSender.collectChunksToSend` 把返回 null 的过滤掉**但不从 `pendingChunks` 移除**。机位原来用半径 0 的票据（等级 33，只到 FULL），于是永远发不出去、还一直占着 `isPending()`。
  - 修法：机位只挂**一张**区域票据，`ticketRadius = 机位半径 + TICKET_MARGIN(2)`，最外圈等级也落在 BLOCK_TICKING 以内，剩下的交给原版 `PlayerChunkSender`；顺带比原来「每区块一张票」更省。
  - 验证（真机）：`remote view: 0 missing on the client, 0 queued last tick, ticket level 19 ... (ticket radius 14)` + `far probe: ... loaded=true, remoteChunks=51`（1.1.15 及以前 `remoteChunks` 恒 0）。
  - 附带事故：这一版第一次打包时 `neoforge.mods.toml` 的 `description='''` 少写了收尾三引号（PowerShell 单引号串尾 `'''` 被吃成一个 `'`），FML 报 `File mods\f4hud-1.1.16.jar is not a valid mod file` + `ParsingException: Not enough data available`，Sodium 跟着报 `Sodium's config could not be found`。`f1ce7af` 已修；**改 toml 一律用 python 写，别用 PowerShell 拼字符串**。

- **1.1.15（客户端说话：缺什么就报什么）**
  - 1.1.14 的服务端记账（`sent` 集合）必然错：客户端 `ClientChunkCache` 的存储半径是 `max(2, 渲染距离) + 3`，渲染距离一变就重建存储、把范围外区块扔掉，服务端却以为「发过了」，于是永不补发。
  - 改为 `PipRenderer.publishMissingChunks()` 每秒遍历机位圆，把客户端 `getChunkSource().getChunk(x, z, FULL, false) == null` 的区块 key 写进 `RemoteViewState.publishMissing(...)`；服务端 `RemoteViewStreamer.pushChunks()` 照单补发（每 tick 上限 `PUSH_PER_TICK = 32`）。

- **1.1.14（补齐远处区块）**
  - 并集视图装得早，机位那一片区块当时还没加载完，`onChunkReadyToSend` 也补不上；改为每 tick 主动把「机位圆内、已加载、不在待发队列」的区块 `markChunkPendingToSend`。

- **1.1.13（诊断版，结论：区块根本没到客户端）**
  - 加 `far probe`（每 2 秒）：打印机位所在区块 `loaded=`、Sodium `sectionReady=`、`blockAtCam=`、`remoteChunks=N (accepted, dropped)`、`clientChunks=`；`chunk view installed` 里加 `pushed=/dropped=`。
  - 结论：`clientChunks` 始终≈玩家自己视野量、`remoteChunks=0`，说明是**服务端没发出去**，不是 Sodium 不画。

- **1.1.12（并集区块视图）**
  - 不再手工 `connection.send(ClientboundLevelChunkWithLightPacket)`（绕过 `PlayerChunkSender` 会被原版 `ChunkTrackingView.difference` 判成视野外而 Forget），改为把玩家的 `ChunkTrackingView` 换成 `CameraTrackingView`（玩家圆 ∪ 机位圆，`shared/CameraTrackingView`，服务端/客户端都能用），收发交给原版。
  - `ChunkMapMixin` 在 `updateChunkTracking` 的 HEAD 接管；`TrackedEntityMixin` 用 `@ModifyVariable(method="updatePlayer", at=@At("STORE"), index=10)` 放宽实体可见性判定，机位附近的生物也会被推给客户端。
  - `RemoteViewStreamer` 只保留票据职责。

- **1.1.11（关键：单人存档里小窗变成「另一名玩家」那样的真·独立镜头；联机退回 1.1.9 的冻帧）**
  - 现象（你的反馈）：1.1.10 的「把机位夹到最近的可渲染处」不对味——「不是让镜头卡在范围外，而是让镜头跟另外一位玩家一样有独立的，唯一一个区别是窗口像旁观模式的」。
  - 根因：客户端区块加载中心**永远是玩家自己**（服务端按玩家位置算跟踪范围、只发那一片区块），所以原版 `LevelRenderer.setupRender` 里 `viewArea.repositionCamera(playerX, playerZ)` 只给玩家周围建区块网格；而 Sodium 是按**传进去的 Camera** 建地形的（`LevelRendererMixin.setupRender → SodiumWorldRenderer.setupTerrain(camera, …)`）。要让小窗像第二名玩家，就得有人把机位那一带的区块真的加载并推给客户端。
  - 修法一（服务端，单人存档）：`HudOverlay` 每 tick 调 `PipRenderer.publishRemoteView()`，把冻结位姿（含维度、`REMOTE_VIEW_RADIUS = 12`）写进 `RemoteViewState`；`RemoteViewStreamer` 在 `ServerTickEvent.Post` 里给机位那一带加 `TicketType.PLAYER` 区域票据（半径 0 → 等级 33，只加载不 tick；机位区块额外加半径 2 的票据，让那里的实体也跑），再用 `ClientboundLevelChunkWithLightPacket` 每 tick 限量（3 个）推给客户端——等于服务端把这台「摄像机」当成了第二名玩家。
  - 修法二（客户端接收）：mixin `ClientChunkCache.replaceWithPacketData`（HEAD）拦下视野外的区块，自己 `new LevelChunk(level, pos)` + `replaceWithPacketData` 解析后塞进 `RemoteChunks` 旁路表，调 `level.onChunkLoaded(pos)` 再返回；`getChunk` 只对 `ChunkStatus.FULL` 查旁路表；`drop` 同步清理。装了 Sodium 还要显式调它的 `ChunkTracker.onChunkStatusAdded(x, z, 1)` / `onChunkStatusRemoved(x, z, 3)`（`SodiumChunks`），否则 Sodium 不会给这些区块建 section。
  - 修法三（渲染判定）：`poseIsFar` 仍用 `max(48, renderDistance×16 − 32)` 判断机位在不在你的视野外；只要「单人 + 装了 Sodium」就**按原机位、原朝向**渲染（`canRenderFar`），不再往近处夹；不满足（联机 / 没 Sodium）就完全回到 1.1.9——保留最后一帧 + 顶部橙字角标 `f4hud.hint.out_of_range`。
  - 日志（进出边界、开始/停止推流各一次，不刷屏）：
    - `[F4Hud] PiP pose is 5200.0 blocks away from the player; streaming that area (singleplayer, render distance 12 chunks)`
    - `[F4Hud] remote view: streaming the fixed camera area around chunk (325, 325)`
    - `[F4Hud] remote view: 300/300 chunks streamed around chunk (325, 325)`
    - `[F4Hud] remote view: stopped streaming 300 chunks`
  - 已知限制：远距独立镜头只在**单人存档 + Sodium** 下成立（联机时区块在别人服务器上推不过来；不装 Sodium 时原版渲染器的区块网格以玩家为中心，远处没 section 可画）；推流半径 12 区块、每 tick 最多 3 个，走远后要几秒补齐；机位区块有半径 2 的区域票据，会带来少量实体 tick 开销。
  - **未真机验证**（你说不用进游戏验证）：`python build.py` 编译通过；mixin 目标方法签名/描述符按 `client-1.21.1-20240808.144430-srg.jar` 校过（`getChunk` 的 `ChunkStatus` 在 `net.minecraft.world.level.chunk.status` 包下）。

- **1.1.10（关键：R 键真的能刷新了；越界不再冻结，而是把机位夹到可渲染边界继续出图）**
  - 现象（你的反馈）：「按 R 不刷新啊，另外能不能让窗口也像玩家一样，超出这个区块后，还能染？」
  - 根因一：刷新键从头到尾只有 **F7**（`KeyBindings.REFRESH`，`InputConstants.KEY_F7`），1.1.9 的越界提示文案却写「按 R 重新取景」——文案骗人，代码里没有 R 键位。日志里 `PiP view refreshed from the current camera` 一次都没出现，说明这局确实一次没触发过。
  - 根因二：客户端区块加载中心**永远是玩家**（服务端按玩家位置发区块，`renderDistance` 只是那个半径），位姿到玩家 8595 格外时那里一个区块都没有，任何渲染都只能画天空。所以 1.1.9「冻结 + 提示」是唯一的保守做法，但窗口就没内容了。
  - 修法一（键位）：新增 `KeyBindings.REFRESH_ALT`（`InputConstants.KEY_R`）与 F7 并存并一起注册；`HudOverlay` 的 tick 里两个键的 `consumeClick()` 都收，同一次按键只触发一次 `refreshView`。lang 两条键位文案各自标出 (R) / (F7)，照片模式选项写成「按 R / F7 重拍」。
  - 修法二（越界不再切玩家画面，而是夹机位）：`PipRenderer.clampPoseToRenderRange(...)` —— 沿「玩家眼睛 → 原机位」的向量，超过 `limit = max(48, renderDistance×16 − 32)` 就等比缩到 `limit` 上，**yaw/pitch 原样不动**：
    ```java
    double scale = limit / Math.sqrt(distSqr);
    double cx = eye.x + dx * scale, cy = eye.y + dy * scale, cz = eye.z + dz * scale;
    return new Vec3(cx, liftOutOfSolid(mc, cx, cy, cz), cz);   // 埋进山体就沿 y 顶到第一个空气格
    ```
    于是小窗仍是**它自己的机位、看原来的方向**，只是站得近一点；画面不会变成空天空，也不是播放玩家视角。回到范围内立刻恢复原始机位。
  - 调用点：`renderSecondPass` 解析完位姿后统一夹取，所以原版/Sodium 通道和 Iris 的实验实时通道吃同一套逻辑；`captureMainScreen`（照片/跟随模式拷主画面）与冻结拷贝路径都会把 `poseOutOfRange` 置回 false。
  - 日志（只在进出边界各一次，不刷屏）：
    - `[F4Hud] PiP pose is 8595.4 blocks away from the player (render distance 12 chunks); clamping the camera to 160 blocks so the window stays renderable`
    - `[F4Hud] PiP pose back inside render distance (150.0 blocks, limit 160); rendering from the original pose again`
  - 角标：小窗顶部 12px 半透明白带 + 橙字（`0xFFCC00`），文案 `f4hud.hint.out_of_range` = 「机位已夹到 %s 格内（仍看原方向）」；绘制仍包在 try/catch 里，异常只记 `[F4Hud] out-of-range badge draw failed`。
  - 调试开关：`-Df4hud.debugIgnoreRange` 跳过夹取（按原机位硬渲染，用来看「到底有没有数据」）。
  - 已知限制：夹取只能保证「画得出东西」，画出来的不是 8595 格外那片地形，而是同方向上 160 格内的地形；真要画几千格外只有 Distant Horizons 的 LOD 能办到，而 DH 的渲染器不支持任意相机二次渲染。

- **1.1.9（关键：冻结视角跑到渲染距离之外，小窗不再刷新成空白/花画面）**
  - 现象（你的反馈）：按 F4 冻结视角后往外走远，或者传送到别的维度、坐火箭离开一段距离，小窗里那一帧就不再更新，画面发黑、错乱。
  - 根因：`PipRenderer` 每 `updateIntervalMs` 用固定位姿重渲染一遍，但**没检查这个位姿还在不在客户端能渲染的范围内**。位姿落到渲染距离之外时那块区块根本没加载，重渲染只能画到天空或残留缓冲，于是小窗变成空白/花画面。
  - 修法：新增越界判定 `outOfRange`（javap 反汇编确认的原文逻辑）：
    ```java
    double distSqr = mc.player.getEyePosition(partialTick).distanceToSqr(camX, camY, camZ);
    int rd = Math.max(4, mc.options.renderDistance().get());        // 渲染距离，下限 4 区块
    double limit = Math.max(48.0, rd * 16.0 - 32.0);                // 可渲染半径（格）
    if (!Boolean.getBoolean("f4hud.debugIgnoreRange") && distSqr > limit * limit) {
        if (!outOfRange) LOGGER.info("[F4Hud] PiP pose is {} blocks away from the player (render distance {} chunks); keeping the last frame", ...);
        outOfRange = true;
        outOfRangeBlocks = Math.round(Math.sqrt(distSqr) * 10) / 10.0;
        frameRequested = false;
        lastFrameMillis = System.currentTimeMillis();
        return;                                                     // 跳过这一帧重渲染，保留上一帧
    }
    outOfRange = false;                                             // 未越界：照常重渲染
    ```
    距离取**三维**欧氏距离（`Vec3.distanceToSqr` 含 Y），所以飞高离开也会触发；阈值取 `max(48, 渲染距离×16 − 32)` 格（渲染距离 12 区块 → 160 格）。
  - 越界角标 `drawOutOfRangeBadge(mc, g, x, y, w, h)`：`g.fill(x, y, x+w, y+12, 0x66FFFFFF)` 在小窗顶部铺一条 12px 高的半透明白条，再 `g.drawString(font, 提示文案, x+4, y+2, 0xFFCC00)` 写橙字；整段包在 `catch (Throwable)` 里，角标画失败只记 `[F4Hud] out-of-range badge draw failed`，不影响小窗画面。
  - 相机位姿来源：冻结时用 `PipState.camX/camY/camZ/camYaw/camPitch`，否则用 `gameRenderer.getMainCamera()` 的 `getPosition()/getYRot()/getXRot()`。
  - 新提示：`f4hud.hint.out_of_range` —— 中文「F4Hud: 视角超出渲染范围，按 R 重新取景」，英文 “viewpoint is outside render distance, press R to re-aim”。按 R 重新取景（或走回范围内）即恢复刷新。
  - 调试开关：`-Df4hud.debugIgnoreRange` 跳过越界判定，想复现旧行为或做对比测试时用。
  - 其他改动：`F4HudConfig` 的读写从 `Files.newBufferedReader/newBufferedWriter` 走了（javap 确认：`Files.newBufferedReader(Path, Charset)` → `GSON.fromJson(Reader, Class)`；`Files.newBufferedWriter(Path, Charset, OpenOption)` → `GSON.toJson(Object, Appendable)`，两边都显式 `close()`），也就是加了缓冲 + 明确关流；`GSON` 仍是 `new GsonBuilder().setPrettyPrinting().create()`，**配置键、JSON 结构、校验逻辑都没变**。渲染路径、按键、设置界面、Iris / CamUtilities / EntityCulling 三个兼容层与 1.1.8 **逐类常量池比对完全一致**，没有改动。
  - 验证方式：按 F4 冻结视角后往外走/飞 48 格以上（渲染距离 ≤5 区块时阈值恒为 48 格），小窗应保留上一帧并在顶部显示橙色越界提示；按 R 重新取景（或走回范围内）即恢复刷新。想复现旧行为加 `-Df4hud.debugIgnoreRange`。**2026-11-30 已在 `F4模组测试` 实例里跑通前半段**（越界 → 保留上一帧，日志见下方「说明」），只差确认角标与恢复刷新。
  - 说明：本条目依据 `dist/f4hud-1.1.8.jar` 与 `机械动力：航空学/mods/f4hud-1.1.9.jar` 的类常量池对比 + `javap -p -c -constants` 反汇编整理。**越界分支已进游戏实测**：2026-11-30 18:49:05 在 `F4模组测试` 实例（Iris 1.8.14-beta.1 + Sodium 0.8.13 + Create 6.0.10，渲染距离 12 区块，实时模式 49ms）里触发，日志原文 `[F4Hud] PiP pose is 8595.4 blocks away from the player (render distance 12 chunks); keeping the last frame`（阈值 12×16−32=160 格），且没有 `out-of-range badge draw failed`。角标是否真的画出来尚未截图确认；1.1.9 其余渲染行为仍沿用 1.1.8 的结论。

- **1.1.8（关键：光影模式下按下 F4 后屏幕上的字在闪）**
  - 现象（你的反馈）：光影实例里按下 F4 打开小窗后，屏幕上的文字看起来在闪；按 Esc 进设置界面时更明显。
  - 根因：光影下小窗走 GUI 阶段（`RenderGuiEvent.Pre`）通道，用固定位姿把世界重渲染一遍。重渲染结束时 `PipRenderer` 把投影矩阵还原了，但**投影排序被硬写成 `VertexSorting.DISTANCE_TO_ORIGIN`**，而 GUI 阶段原版用的是 `VertexSorting.ORTHOGRAPHIC_Z`。文字类 RenderType 的 `sortOnUpload` 是 **true**（`RenderType.text` 构造参数 `iconst_0, iconst_1`，javap 已确认），`MultiBufferSource$BufferSource.endBatch` 刷新批次时会调 `MeshData.sortQuads(..., RenderSystem.getVertexSorting())` —— 于是泄漏的排序让整帧所有文字四边形按“到原点距离”重排，字和它的阴影、背景板的叠放顺序被打乱。实时模式每 `updateIntervalMs`（默认 100ms）才重渲染一次，于是“泄漏帧 / 正常帧”以 10Hz 交替，肉眼就是闪烁；界面打开时字更多、背景更静，所以更明显。
  - 修法：① 进入第二遍渲染前把 `RenderSystem.getVertexSorting()` 原样保存，结束时用 `setProjectionMatrix(previousProjection, previousSorting)` 还原（不再硬编码排序）；② 清屏前强制 `disableScissor()` + `colorMask(true,true,true,true)` + `depthMask(true)`，避免 GUI 阶段残留的裁剪框/写掩码让 `clear` 只清一小块、深度清不掉；③ ESC 菜单、设置等任意界面打开时，GUI 阶段直接跳过整帧重渲染（界面里字最密、且默认 `hideWithGui=true` 时小窗本来就看不见）。
  - 说明：按你的要求没有进游戏实测，结论来自客户端 1.21.1 srg jar 的字节码（`GameRenderer` 里 GUI 前设 `ORTHOGRAPHIC_Z`、`BufferSource.endBatch` 读 `RenderSystem.getVertexSorting()`、`RenderType.text` 的 `sortOnUpload=true`）与 1.1.7 的 `PipRenderer` 对照。

- **1.1.7（模组图标）**
  - 给模组加了图标：`assets/f4hud/icon.png`（256×256，画中画小窗），`neoforge.mods.toml` 里加 `logoFile="assets/f4hud/icon.png"`，模组列表 / 模组详情页会显示它。
  - 玩法、渲染路径、配置项都没动，1.1.6 的所有行为保持一致。

- **1.1.6（关键：光影下“实时快照(实验)”永远退回照片）**
  - 现象：在 `机械动力：航空学` 里把“光影下的显示方式”切成实时快照后，小窗内容不跟着世界更新（等效于照片），日志里每次开窗都是 `WARN ... shader-mode realtime render failed; falling back to photo snapshot`，异常 `IllegalStateException: second-pass render skipped: Iris is installed`。
  - 根因：1.1.5 那道“装了 Iris 就拒绝第二次渲染”的兜底守卫写得过宽——它连 GUI 阶段（`RenderGuiEvent.Pre`）那一次**顶层**调用也拦了。那次调用并不嵌套在 renderLevel 里，正是 1.1.5 设计的安全通道，结果实时模式永远跑不起来。
  - 修法：守卫只在“真的嵌套在 RenderLevelStage 内部”时生效（`renderSecondPass(..., insideFramePass=true)` 才检查），GUI 阶段传 `false` 放行；实时渲染失败后按 5s/10s/20s/40s/60s 退避重试，不再一次失败就永久放弃；同时把主画面的**颜色 + 深度**一起备份/还原，渲染中途抛异常也会还原主画面，避免闪一帧花屏。
  - 说明：1.1.6 同样**没有进游戏实测**（按你的要求），Iris 管线在 GUI 阶段的行为依据是 `MixinLevelRenderer` / `PipelineManager.preparePipeline` 的字节码（pipeline 按维度缓存、prepare 不禁止重复调用、end 时无条件 `finalizeLevelRendering` 后置 null）。若实时模式仍失败，日志里会出现真正的 Iris 异常栈，直接把它发我即可定位。

- **1.1.5（关键：装 Iris 的实例里开“实时快照”会崩溃）**
  - 崩溃现场：`机械动力：航空学` 实例 `crash-reports/crash-2026-11-10_16.56.13-client.txt`，`java.lang.NullPointerException: Cannot invoke "net.irisshaders.iris.pipeline.WorldRenderingPipeline.setPhase(...)" because "this.pipeline" is null`，栈顶是 `LevelRenderer.handler$bak000$iris$beginWeather` ← `LevelRenderer.renderLevel(LevelRenderer.java:1227)`。
  - 根因：1.1.4 的实时快照在 `RenderLevelStageEvent.AFTER_PARTICLES` 里**嵌套调用**了一次 `LevelRenderer.renderLevel`。Iris 的 `MixinLevelRenderer` 在 `renderLevel` 的 HEAD 准备自己的 pipeline、在 RETURN 里合成完再把私有字段 `pipeline` 置 null —— 嵌套调用结束时就把**外层**的 pipeline 清掉了，外层接着跑 weather / 半透明阶段，解引用 `this.pipeline` 直接 NPE 崩溃。这跟光影开没开无关：只要装了 Iris，连 `VanillaRenderingPipeline` 也会走这些处理器。
  - 修法：**只要检测到 Iris，就绝不嵌套 renderLevel**。整个 `RenderLevelStageEvent` 通道让给 `RenderGuiEvent.Pre`（此时 Iris 已把世界合成进主画面、GUI 还没开始画）。检测用两条独立判据，任一命中即视为装了 Iris：① 反射 `net.irisshaders.iris.api.v0.IrisApi`；② 直接看 `LevelRenderer` 上有没有 Iris mixin 合进来的 `WorldRenderingPipeline pipeline` 字段（IrisApi 探测失败也不会漏判）。`renderSecondPass` 里还有最后一道兜底：装了 Iris 就抛异常拒绝执行，绝不嵌套。
  - 装 Iris 时小窗的三种显示方式（K → “光影下的显示方式”）：**照片快照**（默认，按 F4 拍一张、F7 重拍，稳定且一定正确）/ **实时跟随视角**（每帧把小窗更新成你当前看到的画面）/ **实时快照（实验）**（在 GUI 阶段用固定位姿重跑一遍完整渲染，失败自动退回照片）。不装 Iris 的实例行为与 1.1.4 完全一致，仍然是真正的固定位姿实时快照。
  - 说明：按你的要求 1.1.5 **没有进游戏实测**，结论来自 Iris 1.8.14-beta.1 的 mixin 字节码分析（`MixinLevelRenderer` 的 `pipeline` 字段与 HEAD/RETURN 注入点）和崩溃栈回溯；1.1.4 的真机验证结论（无 Iris 实例）依然有效。

- **1.1.4（关键：小窗里看不到生物/玩家、晃视角时方块忽隐忽现）**
  - 根因：原版 `LevelRenderer.renderLevel` 只是把拿到的 modelView **乘到当前模型视图矩阵栈顶**上，而第二次渲染发生时栈顶还留着主视角那一帧的变换，投影也还是主视角的。于是第二次渲染里所有**走 RenderSystem 矩阵绘制的东西**（生物、玩家、掉落物等）都被套了错误的变换——小窗里完全看不到它们，或者位置乱飞；区块因为 Sodium 用的是自己传进去的矩阵，反而是对的。这就是“窗口没看到玩家/生物”“晃视角时窗口里出现方块”的来源。
  - 修法：第二次渲染前把矩阵栈清空（`pushMatrix + identity`）、把投影换成小窗自己的（`setProjectionMatrix`），渲染完再整栈还原；另外第二次渲染**先清颜色再清深度**，避免主视角画面从没覆盖到的像素透出来。
  - 同时兼容 **EntityCulling**：它按主视角缓存生物/方块实体的可见性，第二次渲染里会把只有小窗看得见的东西剔掉；现在只在小窗那一遍渲染期间临时暂停它的剔除，渲染完立刻恢复（没装则完全无感）。
  - 新增设置项 **“画面里显示自己”**（默认关，实验性）：走开 2.5 格后小窗里会画出自己的角色模型。原版对“相机本体”的渲染用的是相机位置（没有减眼睛高度），所以自己模型会比实际站位高约 1.6 格，默认关着，想拍到自己建议下一步做成第三人称机位。
  - 验证：在带 Sodium + EntityCulling 的实例里搭了一个 13×5×29 的测试房间，放木桶/箱子/僵尸/盔甲架：
    - 小窗里生物、木桶、箱子**都在**，僵尸投影位置与主视角一致（预期 y 88–111，实测 87–111）；
    - 主视角转到 180°/300°、玩家传送到 60 格以外，小窗画面逐像素平均差 < 1/255（不再随主视角闪方块）。

- **1.1.3（关键：Sodium 下画面错位/黑块）**
  - 发现：装 **Sodium 0.8** 时，把世界“重新渲染到自定义 FBO”那条路会被 Sodium 的区块渲染器画歪——小窗里是错位的近景/黑块（关掉 Sodium 用原版渲染就正常）。这是“实时快照窗口画面不太对”的真正原因。
  - **冻结快照**改为：不再渲染第二台相机，而是在世界渲染完、GUI 之前，用 GPU 把**主画面**缩放拷贝进小窗纹理。所见即所得，Sodium 下正确（1.1.5 进一步发现：装 Iris 时 AFTER_LEVEL 还没合成，这条路在 Iris 下无效，改为 GUI 阶段拍照）。
  - **实时快照**改为：保存主画面 → 用固定位姿把世界渲染进**主帧缓冲**（走主渲染管线，Sodium 才不会画歪）→ GPU 缩放拷到小窗 → 恢复主画面。因此画面正确，且玩家走远后小窗仍是按下 F4 那一刻的固定视角。
  - 验证：实时快照纹理与冻结快照纹理逐像素平均差异 **0.84/255**（几乎完全一致）。

- **1.1.1**
  - 修复：第三人称按 F4 时，小窗里会渲染出**你自己的玩家模型**（站在画面里、随动作闪烁、挡住视野）。原因：第二台相机 `Camera.setup(..., detached=true, ...)` 会让原版 `LevelRenderer` 不再跳过本地玩家；改成 `detached=false`（位姿本来就是之后强制覆盖的）后小窗只渲染世界。
  - 小窗宽度从「GUI 像素」改为「**占屏宽的百分比**」，默认 30%（之前 320px 在 GUI 缩放 2 下等于 75% 屏宽，太大）。
- **1.1.0**：修复黑屏/alpha（矩阵顺序 + 剔除视锥 + alpha=255）；新增设置界面、配置文件、CamUtilities 联动、实时快照模式。

## 已验证（在 F4模组测试 实例里真机跑过）

- 用自动化自测模组进世界、开设置界面、开小窗、截图：
  - [01-settings.png](screenshots/01-settings.png) —— 设置界面正常（位置/宽度/视野/不透明度/边框/画面模式/刷新间隔/边距）；
  - [02-pip-frozen.png](screenshots/02-pip-frozen.png) —— 冻结快照：小窗显示真实画面（不再是黑/空白，默认占屏宽 30%）；
  - [04-size-comparison.png](screenshots/04-size-comparison.png) —— 小窗尺寸 20% / 30%（默认）/ 40% 屏宽对照；
  - [06-third-person-no-self.png](screenshots/06-third-person-no-self.png) —— 第三人称按 F4：主画面里是玩家自己，小窗里只有世界；
  - [07-frozen-correct.png](screenshots/07-frozen-correct.png) —— 1.1.3 冻结快照：小窗画面与主视角完全一致（Sodium 下也正确）；
  - [08-realtime-fixed-pose.png](screenshots/08-realtime-fixed-pose.png) —— 1.1.3 实时快照：玩家已传送到远处（主画面变样），小窗仍是按 F4 时的固定视角且渲染正确；
  - [03-pip-realtime.png](screenshots/03-pip-realtime.png) —— **实时快照验证**：开了实时快照后把玩家传送到远处（主画面变成夜晚地表），小窗仍然是原来的固定视角（不跟随当前视角）；清掉夜视后再截图，小窗亮度明显下降，证明画面确实在持续刷新；
  - [09-pip-entities.png](screenshots/09-pip-entities.png) —— 1.1.4：实时快照的小窗纹理（3 倍放大）：木桶、箱子、盔甲架都在，位置正确；
  - [10-pip-entities-ingame.png](screenshots/10-pip-entities-ingame.png) / [11-pip-window-crop.png](screenshots/11-pip-window-crop.png) —— 1.1.4 真机截图：主视角盯着房间另一侧时，小窗里固定视角的木桶/箱子/盔甲架仍然完整（不再闪）。
- 装了 CamUtilities 1.8.2 再跑一遍：无崩溃，小窗照常渲染。
- 以上都是 1.1.4 及更早的真机结果。**1.1.5 / 1.1.6 未进游戏验证**（1.1.7 只是加图标）（按要求），Iris 通道的结论来自字节码分析与崩溃栈回溯，不是实测。
- **1.1.9 唯一一次真机记录**（`F4模组测试`，2026-11-30 18:49:05）：`PiP pose is 8595.4 blocks away from the player (render distance 12 chunks); keeping the last frame` —— 越界分支触发过，但没有 `PiP view refreshed`，说明刷新键当时一次没按到。
- **1.1.10 未进游戏验证**：只做到 `python build.py` 编译通过 + javap 确认 `REFRESH_ALT`（id 82 = R）已注册、`clampPoseToRenderRange` / `liftOutOfSolid` / `drawOutOfRangeBadge` 已进字节码。进游戏要点：按 R 应出现 `[F4Hud] PiP view refreshed from the current camera`；`/tp 5000 5000 5000` 应出现 `clamping the camera to 160 blocks`，且小窗仍有画面 + 顶部橙字角标。
- **1.1.11 未进游戏验证**（按要求）：`python build.py --deps-only` 编译通过、jar 31 个条目、`f4hud.mixins.json` 已打进包、`neoforge.mods.toml` 无 BOM；mixin 曾在真机启动时报告过两次错误（`ChunkStatus` 描述符旧包名、`ChunkCacheAccess` 在 mixin 包内被直接引用），都已修掉，但最终这版没有进世界跑过。

- 1.1.16 / 1.1.17 真机（`机械动力` 实例，只启用 f4hud + Sodium 0.8.13）：开窗后 `0 missing on the client, 0 queued last tick`、`far probe` 里 `remoteChunks=51`、`loaded=true`——远景进窗口不再是天空；关窗时主画面不再闪一下。

## 目录

```
f4hud/
  src/main/java/com/example/f4hud/...   源码
  src/main/resources/...                资源（neoforge.mods.toml / lang）
  build.py                              构建脚本（javac + 打 jar）
  dist/f4hud-1.1.11.jar                 构建产物（本目录最新；1.1.9 只有整合包里的 jar）
  backups/                              旧版本 jar 副本（工作区备份，原 mods 目录里的备份已被清掉）
  screenshots/                          真机验证截图
```

## 构建（整合包实例不在也能跑）

```powershell
python build.py              # 找得到实例就直连；找不到自动用 .deps 缓存（108 个 jar，93 MB）
python build.py --sync-deps  # 实例在的时候跑一次，把 classpath 冻结进 .deps/
python build.py --deps-only  # 强制只用缓存，验证「不插盘也能编」
python build.py --mc-home=D:\某个位置\.minecraft --version-id=F4模组测试
```

1. classpath 来源按顺序判定：实例存在 → 直连实例；否则 → `.deps/`（`--sync-deps` 从实例拷来的冻结快照，108 个 jar + 两个关键 jar，共 93 MB，已在 `.gitignore` 里）；
2. 实例位置不写死：`--mc-home=` 显式指定 > 环境变量 `F4HUD_MC_HOME` > 自动扫 `D:`–`Z:` 的 `<盘>:\0\<整合包名>\.minecraft` 与 `<盘>:\<整合包名>\.minecraft`（`我的世界重度机械症整合包`、`机械动力：航空学`），用 `versions\<version-id>\<version-id>.json` 是否存在做校验 ⇒ 换盘、换盘符、换目录都不用改代码；
3. 用 `jdk-21.0.13` 的 javac（`--release 21`）编译，找不到就退回 PATH 里的 `javac`；
4. 打包 `dist/f4hud-<version>.jar`，版本号取自 `neoforge.mods.toml`；打包时会把 `neoforge.mods.toml` 的 UTF-8 BOM 去掉，打完再读回来核对一次 `TOML_HEAD`。

（JDK 路径在 build.py 顶部的 `JDK` 常量里，需要时改成自己的 JDK 21 即可。`python` 必须是真 Python，别用 WindowsApps 那个 store stub，否则报 `EXIT=9009`。）

### 坑：`neoforge.mods.toml` 不能带 BOM

FML 4.0.45 的 TOML 解析器不认开头的 `EF BB BF`。带 BOM 的 jar 进游戏会直接死在预加载阶段：

```
[Render thread/FATAL] [net.neoforged.fml.ModLoader/CORE]:
Error during pre-loading phase: File mods\f4hud-1.1.10.jar is not a valid mod file
```

debug.log 里对应的线索是 `Found META-INF/neoforge.mods.toml mod of type null` —— `modLoader` 键被 BOM 吃掉了，所以读不出 loader 类型。

1.1.10 第一次就是这么挂的：改版本号时用 PowerShell 的 `Set-Content -Encoding UTF8` 重写了 toml，PS 5.1 会自动加 BOM。**以后改 toml 用无 BOM 的方式写**（`[System.IO.File]::WriteAllText($p, $t, (New-Object System.Text.UTF8Encoding($false)))`，或直接用编辑工具），build.py 里那层兜底只保证打进 jar 的那份干净，源码文件还是会带着 BOM 进 git。

## 发版流程

```powershell
python build.py                  # 改了代码就重打包
git add -A
git commit -m "F4Hud x.y.z：<一句话>"
git push origin main             # https://gitee.com/low-budget-masterpiece/f4hud
```

- 远端默认分支 `main`，HTTPS 推送用的是本机已存的 Gitee 凭据（无 SSH key）；
- `dist/` 下所有 jar 都入**库**（`.gitignore` 不再按版本号写例外），旧版本留在历史里；
- `screenshots/` 与 `cover/` 目前不入库，README 里的图片链接在 Gitee 上会 404；要补就删 `.gitignore` 里那两行。

## 按键

| 按键 | 作用 |
| --- | --- |
| F4 | 打开 / 收起画中画小窗（可在“按键设置 → F4Hud”里改） |
| K | 打开 F4Hud 设置界面 |
| F7 | 重拍小窗画面 / 重新对齐视角（照片模式下就是重拍） |
| R | 同上（1.1.10 起加的别名键，`f4hud.refresh_alt`） |

## 注意

- 默认是**冻结快照**模式：按 F4 冻结“按下那一刻”的视角。
- **实时快照**模式：视角同样冻结在按 F4 那一刻，但不跟着你现在的视角走，只是按“刷新间隔”不断重画这个固定视角的画面——所以能看到固定视角里生物移动、方块改动、机器运转；代价是每 100ms 多渲染一次世界，低配机建议把刷新间隔调到 200–300ms。
- 想要“跟着我现在视角走”的效果请告诉我，那是另一种模式，目前没有（按你说的去掉了）。
- “画面里显示自己”默认关：小窗相机就在你按 F4 那一刻的眼睛位置，正常拍不到你自己；打开后走开 2.5 格能看见自己，但位置会偏高约 1.6 格（原版对相机本体的特殊处理），要真正“拍到自己”建议改成第三人称机位。
- **装了 Iris（光影模组）的实例**：不能再走“嵌套 renderLevel”那条路（会让 Iris 状态错乱并崩溃，见 1.1.5），所以小窗改走 GUI 阶段通道（主画面已合成、GUI 还没画）。默认是**照片快照**——按 F4 拍下当前画面后固定不动，F7 重拍；想要固定位姿的实时更新，在设置里把“光影下的显示方式”切成 **实时快照（实验）**，1.1.6 起这条路才真正生效（1.1.5 的守卫把它拦死了）。实时模式每帧要把世界多画一遍（含 Iris 阴影/后处理），开销明显，建议把“刷新间隔”调到 150–300ms。
- 已知兼容：**Sodium**（第二次渲染走主帧缓冲）、**EntityCulling**（小窗渲染期间暂停其剔除）、**CamUtilities**（分离相机位姿）；这些模组都没装时同样正常工作。
- 单人存档不需要额外设置。**联机服务器要注意**：1.1.11 起「真·独立镜头」靠服务端把机位附近的区块当成另一名玩家推送，服务端也得装同一版本的 F4Hud；服务端没装时自动退回「保留最后一帧 + 角标提示」的旧行为，不会崩。
- 客户端与服务端版本号必须一致，否则 `f4hud` 的网络通道握手会失败。