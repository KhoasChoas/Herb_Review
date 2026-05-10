# 中草药智能复核 · Android 客户端

技术选型：**Kotlin**、**Jetpack Compose**、**Material 3**。与 `herb_review_system/database/schema.sql` 及后续后端 API 对接。

## 环境要求

- [Android Studio](https://developer.android.com/studio) Hedgehog (2023.1.1) 或更高（自带 JDK 17）
- Android SDK：compileSdk 34，minSdk 26

## 打开工程

1. Android Studio → **Open**，选择本目录 `herb_review_android`。
2. 首次同步后，若缺少 `local.properties`，IDE 会提示配置 SDK；或手动创建：

   ```properties
   sdk.dir=C\:\\Users\\<你>\\AppData\\Local\\Android\\Sdk
   ```

3. 运行 **app** → 设备或模拟器。

### 连接本机 FastAPI（可选）

在 `local.properties` 中增加 `herbApi.*` 项（示例见 `local.properties.example`）。**`herbApi.baseUrl` 在编译时写入 `BuildConfig`**，改 IP 后必须 **Sync / 重新编译** 再安装，否则仍会连旧地址。

- **`herbApi.baseUrl`**：真机填电脑在 **当前 Wi‑Fi 网卡** 上的 IPv4（在 PowerShell 执行 `ipconfig`，看「无线局域网适配器」的 IPv4，勿误用 Hyper-V 虚拟交换机地址）。
- **`herbApi.baseUrlEmulator`**（可选）：填 `http://10.0.2.2:8000/`；应用在 **检测到模拟器** 时会优先使用该地址访问宿主机上的 Uvicorn，与真机局域网 IP 可同时保留。

配置 `herbApi.baseUrl` 后，**复核**页会拉取处方并创建会话，**科主任 · 工作分析**会拉取 `director_work_overview` 与时间线；未配置时仍使用内置 Kotlin 演示数据。

若 `POST /auth/login` 返回 401，可临时配置 `herbApi.devPharmacistId=<药师ID>`，客户端会自动走 `X-Dev-Pharmacist-Id` 头（要求后端 `DEV_ALLOW_HEADER_AUTH=1`，仅本地开发使用）。

## 命令行构建（可选）

已包含 `gradlew.bat` 与 `gradle-wrapper.jar`。需 **JDK 17**（或 11+）作为 `JAVA_HOME`，并配置好 `local.properties` 中的 `sdk.dir`：

```bat
gradlew.bat assembleDebug
```

若报错提示 Android Gradle Plugin 与 Java 版本不兼容，请将 `JAVA_HOME` 指向 Android Studio 自带的 JBR（例如 `…\Android Studio\jbr`）。

## 实机安装与联调（内测）

1. **准备 `local.properties`**（可复制 `local.properties.example`）：  
   - `sdk.dir=…`（Android SDK 路径）。  
   - **真机 + 本机后端**：`herbApi.baseUrl` 填电脑的 **局域网地址**，例如 `http://192.168.1.10:8000/`（不要用 `10.0.2.2`，那是模拟器访问宿主机用的）。  
   - 手机与电脑 **同一 Wi‑Fi**；后端需监听 `0.0.0.0`（例如 `uvicorn app.main:app --host 0.0.0.0 --port 8000`），防火墙放行端口。

2. **生成 APK**（二选一）：  
   - 调试包：`gradlew.bat assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk`  
   - 内测 release（已与 debug 同证书签名，便于安装）：`gradlew.bat assembleRelease` → `app/build/outputs/apk/release/app-release.apk`

3. **安装到手机**：  
   - **Android Studio**：连接 USB，手机开启「开发者选项 → USB 调试」，菜单 **Run** 运行 `app`。  
   - **命令行**（需 [adb](https://developer.android.com/tools/releases/platform-tools)）：  
     `adb install -r app\build\outputs\apk\debug\app-debug.apk`

4. **仅 Wi‑Fi、无 USB**：把 APK 发到手机（网盘/微信文件助手等），在文件管理器中打开并允许「安装未知应用」。

### 手机端仍连不上（电脑与模拟器浏览器都正常）

常见原因与处理顺序：

1. **「开热点」的手机与「要测浏览器」的是同一台**  
   不少机型上，**作为热点 AP 的本机**访问「已连上的电脑在热点网段的 IP」（如 `http://172.20.10.4:8000`）时，流量**不会**按你想象走热点→电脑，浏览器/App 可能走 **蜂窝或其它接口**，结果 **超时**。  
   **处理**：用 **第二部手机或平板** 连该热点再访问；或改为 **Windows 移动热点**（由 **电脑** 开热点，**手机只连 Wi‑Fi**），再在手机浏览器里访问 `ipconfig` 里 **电脑 WLAN** 的 IPv4。

2. **防火墙规则未作用在当前网络配置文件**  
   入站规则若只勾了「专用」，热点网卡有时被识别为「公用」。在「高级安全 Windows Defender 防火墙 → 入站规则」里编辑 **`HerbReview API 8000 TCP`**，勾选 **域、专用、公用** 全部允许。

3. **手机「私人 DNS」**  
   设置 → 网络和互联网 → **私人 DNS** 设为 **关闭** 后再试（避免异常解析或策略拦截）。

4. **USB 调试 + 端口反向（仅开发机）**  
   手机 USB 连接电脑并开启调试后执行：  
   `adb reverse tcp:8000 tcp:8000`  
   将 `local.properties` 中 **`herbApi.baseUrl` 临时改为 `http://127.0.0.1:8000/`** 并重新编译安装，则 **真机 App 访问本机 127.0.0.1:8000** 会通过 adb 转到电脑的 8000 端口（不依赖 Wi‑Fi 是否互通）。调试结束可改回局域网 IP。

5. **上架商店前**：应使用 **独立 release 签名**、**HTTPS** 与网络安全策略，并去掉对明文 HTTP 的依赖（当前主清单为联调方便开启了 `usesCleartextTraffic`）。

若 `assembleRelease` 报 `compileReleaseKotlin` /「临时 .class 不存在」类错误：先执行 `gradlew.bat clean assembleRelease --no-build-cache`；仍失败时请暂时关闭杀毒对工程目录的实时扫描，或排除 `herb_review_android\\app\\build`。

## 当前原型范围

- 登录页（原型：不校验密码；提供「演示：科主任账号」）
- 底部导航：工作台、复核、报错台、我的
- 科主任在「我的」中进入「工作分析」占位页

后续可接入：Room（复制/同步 SQLite）、相机与相册、Retrofit + 流式识别接口等。
