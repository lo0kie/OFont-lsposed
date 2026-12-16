# 构建与发版

## 本地构建

需要 JDK 21、Android SDK Platform `37.0` 和 Build Tools `36.0.0`.

```powershell
./gradlew gate :app:assembleRelease
```

产物:

- `app/build/outputs/apk/debug/app-debug.apk`
- `app/build/outputs/apk/release/app-release.apk`

Debug 包保留详细诊断日志. Release 包会移除 `Log.v` 和 `Log.d`, 只保留生命周期、请求结果、降级和错误等必要日志.

## 文案管理

所有用户可见文案统一维护在 `locals/strings.json`. 构建时 `:contract:generateLocals` 会生成共享的 `Locals` 对象和 Android 字符串资源, 不要在 Kotlin 代码或 `res/values/strings.xml` 中重复维护文案.

## 本地正式签名

在仓库根目录创建被 Git 忽略的 `keystore.properties`:

```properties
storeFile=C:/path/to/ofont-release.jks
storePassword=...
keyAlias=ofont-release
keyPassword=...
```

本地文件只用于构建, 不要提交或上传.

## 源码仓库发版

版本号在 `app/build.gradle.kts` 中维护. 推送与 `versionName` 一致的标签后, `Release` workflow 会构建正式签名包并在源码仓库创建 GitHub Release:

```powershell
git tag v1.0.0
git push origin v1.0.0
```

正式发版需要在源码仓库 Secrets 中配置:

- `OFONT_KEYSTORE_BASE64`
- `OFONT_STORE_PASSWORD`
- `OFONT_KEY_ALIAS`
- `OFONT_KEY_PASSWORD`

缺少任意一项都会失败, 不会使用 Debug 签名兜底.

## 上架到 LSPosed

源码仓库的 Release 只作存档. LSPosed 管理器读取的是独立模块仓库中的 Release:

https://github.com/Xposed-Modules-Repo/io.github.lo0kie.ofont

首次上架:

1. 公开源码仓库, 并先完成至少一次正式 Release
2. 在 https://modules.lsposed.org/submission 提交包名 `io.github.lo0kie.ofont`
3. 模块仓库创建并收到协作者邀请后接受邀请
4. 在浏览器中进入模块仓库设置, 将 Description 设为 `OFont`, Homepage 设为源码仓库或支持链接. Description 为空时模块不会显示
5. 创建对模块仓库有写权限的 token, 在源码仓库中添加 Secret `MODULES_REPO_TOKEN`:
   - 优先使用 Fine-grained token. Resource owner 选择 `Xposed-Modules-Repo`, Repository access 仅选择 `io.github.lo0kie.ofont`, Contents 设为 `Read and write`. 如果下拉框选不到该组织, 说明当前账号是外部协作者或组织未允许 Fine-grained token, 不要用个人账号作为 Resource owner
   - 无法使用 Fine-grained token 时, 使用 Classic token 并勾选 `public_repo`
6. 打开 Actions 中的 `Publish to LSPosed`, 手动运行并填写源码 Release 标签, 例如 `v1.0.0`

`Publish to LSPosed` 会校验标签与版本号, 下载源码 Release 中已经签名的 APK 而不重新构建, 然后以 `<versionCode>-<versionName>` 作为模块仓库标签发布. 例如 `versionCode=3`, `versionName=1.0.2` 对应的模块标签是 `3-1.0.2`.

后续发版时, 同时递增 `versionCode` 和 `versionName`, 推送新的源码标签并等待 `Release` 完成, 再手动运行 `Publish to LSPosed`.
