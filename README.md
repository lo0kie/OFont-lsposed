# OFont

OFont 是一个面向 ColorOS 17 / Android 17 的 LSPosed 模块, 使用 ColorOS 系统接口切换系统字体. 字体应用后立即生效, 不需要重启设备.

## 功能

- 支持 TTF、OTF、TTC、OTC、WOFF 和 WOFF2 字体文件
- TTC / OTC 可选择具体字体面, WOFF / WOFF2 会自动转换
- 最多保存 5 条字体历史, 可删除并重新应用
- 支持可变字体的不同字重
- 添加字体后选中再应用, 应用成功后自动置顶
- 一键重置当前字体、历史记录和本地字体文件
- 可在关于卡片中隐藏桌面图标, 仍可从 LSPosed 管理器打开
- 不依赖主题商店入口, 无需 root
- 在 LSPosed 管理器中通过模块右侧按钮打开界面

## 支持范围

- OnePlus PLK110 / PJD110
- Android 15 / ColorOS 15（系统界面 `15.99.13`，一加 PJZ110）
- Android 16 / ColorOS 16（系统界面 `16.00.12`）
- Android 17 / ColorOS 17
- LSPosed 作用域仅需 `com.android.systemui`
- `arm64-v8a`

## 安装

1. 下载并安装 APK
2. 在 LSPosed 管理器中启用 `OFont`
3. 作用域只勾选 `系统界面`
4. 重启一次系统界面进程, 让模块进入 SystemUI
5. 从 LSPosed 管理器打开模块, 添加字体并选中后点击 `应用字体`

安装或更新模块后需要重载一次 SystemUI. 日常切换字体不需要重启设备.

## 使用

- 点击 `添加字体` 选择字体文件; 导入不会自动应用
- 选择 TTC / OTC 时, 再选择需要使用的字体面
- 在字体列表中点击条目选中, 再点击 `应用字体` 立即切换
- 字体条目右侧的 `删除` 会删除应用内保存的历史记录和字体副本; 若正在使用, 会恢复系统默认字体, 但不会删除手机里的源文件
- 点击右上角重置图标可恢复系统默认字体, 并清空当前字体、历史记录和本地字体文件
- 在关于卡片中可切换 `隐藏桌面图标`

## 故障排查

如果切换后没有效果, 依次确认:

1. LSPosed 中已启用 `OFont`
2. 作用域只勾选了 `系统界面`
3. 安装或更新模块后已经重载 SystemUI

查看模块日志:

```powershell
adb logcat -s OFont:*
```

模块日志统一通过 `OFontLog` 输出，跨进程错误回执会附带错误码和请求 ID。

## 项目

- 源码: https://github.com/lo0kie/OFont-lsposed
- LSPosed 模块仓库: https://github.com/Xposed-Modules-Repo/io.github.lo0kie.ofont

## 许可证

[MIT](LICENSE). 第三方依赖遵循各自许可证.
