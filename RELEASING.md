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
3. **更新检查**（可选）：确定公开下载页后，把 `update.json` 中的 `url` 换成真实 APK 直链，
   将文件托管到公网可达的固定地址（GitHub raw / Pages 均可），再把该地址填入
   `app/build.gradle.kts` 的 `UPDATE_MANIFEST_URL`。地址留空时应用内不显示「检查更新」。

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

5. 发布渠道：
   - **GitLab（自托管）**：项目页 → Releases → 基于 tag 新建，附上签名 APK 与 CHANGELOG 摘录。
   - **GitHub（公开）**：`gh release create v2.0 app-release.apk --notes-file <节选>`；
     首次需先创建公开仓库并推送（`git remote add github ...`）。
   - APK 命名建议：`LazyScroll-v2.0.apk`，同时附 SHA-256。

6. 发布后：把下载量大的渠道地址回填 `update.json` 并推送，让老版本用户能收到更新提示。

## 渠道约束

- **不上架 Google Play**：基于无障碍 API 的自动化用途难以通过其政策审核；主渠道为
  GitHub/GitLab Release 直发 APK。
- 用户问题反馈要求附「导出诊断包」文件（主界面工具卡），模板见 `.gitlab/issue_templates/Bug.md`。
