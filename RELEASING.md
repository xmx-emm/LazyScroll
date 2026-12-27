# 发布流程

## 一次性准备

1. **签名密钥**：`release.keystore` 与 `keystore.properties` 位于仓库根目录（均已 gitignore，**绝不提交**）。
   请立刻把这两个文件备份到密码管理器/加密盘——丢失后无法对老用户发布升级包。
   如需重新生成：

   ```powershell
   & "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -v -keystore release.keystore `
     -alias shortvideocontrol -keyalg RSA -keysize 2048 -validity 10950
   ```

   然后按下面格式写 `keystore.properties`：

   ```properties
   storeFile=release.keystore
   storePassword=...
   keyAlias=shortvideocontrol
   keyPassword=...
   ```

2. **LICENSE**：已采用 MIT（仓库根目录 `LICENSE`）。公开镜像为 GitHub `xmx-emm/LazyScroll`。
3. **更新检查**：应用同时读取两份清单，地址写在 `app/build.gradle.kts`：
   - GitHub：最新正式 Release 的附件 `latest.json`
   - Gitee：`updates` 分支的 `latest.json`，由同步工作流写入

4. **Gitee 同步**（一次性）：在 Gitee 建空的公开仓库 `mengxin_code/LazyScroll`（不要初始化 README），
   再到 GitHub 仓库 Settings → Secrets and variables → Actions 添加 `GITEE_TOKEN`
   （Gitee 私人令牌，勾选 `projects` 权限）。

## 每个版本

1. 升 `versionCode` / `versionName`（`app/build.gradle.kts`），更新 `CHANGELOG.md` 与 `update.json`。
2. 本地跑门禁：

   ```powershell
   $env:JAVA_HOME = "<完整 JDK 17 路径>"
   .\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
   ```

3. 验证签名与体积：

   ```powershell
   & "$env:ANDROID_HOME\build-tools\35.0.0\apksigner.bat" verify --print-certs `
     app\build\outputs\apk\release\app-release.apk
   ```

4. 提交并推送，打 tag：

   ```powershell
   git tag -a v2.0 -m "v2.0"
   git push origin master --tags
   ```

   GitLab CI 会在 tag 流水线上产出未签名 release 包作参考；对外分发一律使用本机签名的 APK。

5. 发布到 GitHub：把 `update.json` 的 `url` 和 `notes` 改成本版本的，复制一份为 `latest.json`；
   先建草稿 Release，传好 `LazyScroll-vX.Y.Z.apk` 和 `latest.json` 两个附件再发布。

6. 发布后 `Sync release to Gitee` 自动运行：快进推送 `main` 和 tag，镜像附件并逐个校验 SHA-256，
   最后更新 Gitee 清单。失败可在 Actions 里重跑，或用 Run workflow 填 tag 补同步；不会强制覆盖已有内容。
   脚本测试：`node --test scripts/gitee/sync.test.mjs`。

## 渠道约束

- **不上架 Google Play**：基于无障碍 API 的自动化用途难以通过其政策审核；主渠道为
  GitHub Release 与 Gitee 镜像直发 APK。
- 用户问题反馈要求附「导出诊断包」文件（主界面「设置 → 备份与反馈」），模板见 `.gitlab/issue_templates/Bug.md`。
