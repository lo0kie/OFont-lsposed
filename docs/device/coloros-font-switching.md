# ColorOS 系统字体切换

## 主题商店侧

主题商店包名为 `com.oplus.themestore`。当前 17.20.8 中，字体写入逻辑位于 `sn.b`（`FontManagerCompat`）、`wn.a`（`FontManager`）和 `wn.b`（`FontWriter`）。

`FontManagerCompat.c(Context, InputStream)` 会把字体写入用户字体目录并刷新配置。FBE 设备的目标路径是：

```text
/data/format_unclear/font/Customized-Regular.ttf
```

恢复默认时会删除该文件和 `ColorOS-Medium.ttf`，再把 `current_typeface` 写回 `com.monotype.android.font.system.default.font`。

字体切换并不是靠字体 ID 生效。`wn.a` 会修改全局 `Configuration` 中的 `mFlipFont` 随机值，再调用 ActivityManager 更新配置。各进程收到配置变化后，`OplusFontUtils` 重新检查字体文件并重建 Typeface。

## 为什么主题商店进程不能直接写

设备运行在 Enforcing 模式，主题商店进程域为 `u:r:priv_app`。SELinux 策略没有给 `priv_app` 对 `oem_font_data_file` 的写权限，而 `platform_app`、`system_app` 和 `system_server` 具备该权限。

因此，LSPosed 模块即使 Hook 并调用主题商店的 `sn.b.c(Context, InputStream)`，兼容层也会返回成功，但 `wn.b.b` 会吞掉写入异常，最终表现为：

```text
error / 字体文件未写入系统目录
```

## 当前实现

模块的 LSPosed 作用域为 `com.android.systemui`。SystemUI 进程域是 `platform_app`，同时拥有 `CHANGE_CONFIGURATION` 权限，可以完成文件写入和全局配置刷新。

模块根据 `com.android.systemui` 的包版本隔离加载 Hook，版本无法读取时回退到 Application / 字体辅助类布局检测：

- ColorOS 16（如 `16.00.12`）：使用 `com.android.systemui.SystemUIApplication` 与 `com.oplus.systemui.common.helper.SystemTypefaceHelper`。
- ColorOS 15（如 `15.99.13`）：使用与 ColorOS 16 相同的 `com.android.systemui.SystemUIApplication` 与 `com.oplus.systemui.common.helper.SystemTypefaceHelper` 布局，复用 ColorOS 16 的字重处理；该版本没有 `getSemiBoldTypeface`，对应 Hook 会跳过。
- ColorOS 17（如 `17.99.02`）：使用 `com.android.systemui.application.impl.SystemUIApplicationImpl` 与 `com.oplusos.systemui.common.typeface.SystemTypefaceHelper`。

1. Hook 对应版本的 SystemUI Application `#onCreate`。
2. 在 SystemUI 进程内注册字体广播桥。
3. 模块界面发送带请求 ID 和私有 token 的应用 / 恢复广播。
4. 字体桥从模块只读 ContentProvider 读取字体和配置。
5. 写入 `/data/format_unclear/font/Customized-Regular.ttf`。
6. 读取当前全局 `Configuration`，修改 `mFlipFont`，调用 `IActivityManager.updateConfiguration`。
7. 在 `Settings.System` 写入状态回执（`state`、`code`、`requestId`、`message`、`time`），模块界面按 `requestId` 轮询并显示结果。

恢复默认时删除自定义字体文件，再走相同的全局配置刷新路径。

## 日志与错误回执

- 所有日志统一通过 `com.lookie.ofont.log.OFontLog` 输出，Tag 固定为 `OFont`。
- 所有操作结果统一使用 `FontOperationCode` 错误码，并写入 `oplus_font_override_code`；请求 ID 写入 `oplus_font_override_request`。
- 有效且已鉴权请求的成功、占位冲突、未知操作和执行失败都会写回执；重复请求复用已有回执，配置读取失败或未授权广播不写回执。
- Release 包会移除 `OFontLog.d` 级别的调试日志，保留 `i/w/e` 级别的生命周期、降级和错误日志。

## 字重处理

ColorOS 的 `OplusFontUtils.createCustomizeFontFamily()` 会把自定义字体固定注册成单个 `FontStyle(400, normal)`。状态栏还会先通过 `SystemTypefaceHelper` 映射字重，但在自定义字体分支返回普通的 `Typeface.SANS_SERIF`，导致映射后的状态栏字重丢失；即时切换后框架里的 `isFlipFontUsed` 状态也可能没有同步，状态栏不会采用重启后的 700 字重。

模块会解析字体 `fvar` 表中的 `wght` 轴，并 Hook `SystemTypefaceHelper` 的字重映射与默认字体、`Typeface.create` 和 `OplusFontUtils.flipTypeface`，让自定义字体立即采用与重启后一致的状态栏字重，并在字体进入控件和 Compose 前保留系统请求的字重：

- ColorOS 16 独立适配 `SystemTypefaceHelper` 的 `getClockTypeface`、`getSemiBoldTypeface`、`getSansTypeface`、`getSansSysEnType`、`getSansSysEnTypefaceFva` 和 `isDefaultTypeface`，不改动 ColorOS 17 的 Hook 路径。
- 普通 400 使用字体声明的默认字重。
- 500、600、700 等强调字重使用 VF 的真实 `wght` 实例，并限制在字体支持的范围内。
- 构建出的 Typeface 按字重和斜体缓存。
- 应用或重置字体时清空缓存，并预构建常用字重。

该处理只作用于 SystemUI，不扩大模块的 LSPosed 作用域。

## 字体容器与网页字体

模块先在本机把输入文件转换为单个 TTF 或 OTF，再写入系统：

- TTC/OTC：解析集合头和各字体面的 `name` 表，列出字体面供选择；选中的字体面会重建为独立 sfnt，并重新计算 `head.checkSumAdjustment`。
- WOFF 1.0：按表解压 zlib 数据并重建 sfnt 目录。
- WOFF2：通过 `woff2-android` 的原生解码器还原为 TTF/OTF 或 TTC，再按 TTC 流程选择字体面。
- 最终写入 `/data/format_unclear/font/Customized-Regular.ttf` 的内容始终是单字体 TTF/OTF，文件名保持系统约定不变。

输入文件和转换后的单字体上限均为 128 MiB。WOFF/WOFF2 内部不保留网页字体元数据，只输出系统可加载的字体数据。

## 兼容性

- ColorOS 16 与 ColorOS 17 使用各自隔离的 Application 类和 `SystemTypefaceHelper` 类。
- 依赖 Oplus `Configuration` 中的 `mFlipFont` 字段。
- 如果系统更新改变 Application 类名或字体刷新字段，需要同步调整实现。
- ColorOS 会阻止 SystemUI 冷启动普通应用的 ContentProvider；从模块界面点击应用时模块进程已在前台，不会触发该限制。
