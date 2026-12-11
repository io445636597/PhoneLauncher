# PhoneLauncher

一个用 Jetpack Compose 写的 Android 桌面启动器，Liquid Glass 风格：烟熏玻璃抽屉、静态预模糊壁纸、跟手手势。

当前版本：**2.0** · [下载](https://github.com/io445636597/PhoneLauncher/releases/tag/v2.0) · [Wiki](https://github.com/io445636597/PhoneLauncher/wiki)

## 功能

- **主屏 + -1 屏**：主屏空白起步，从抽屉长按应用拖入；-1 屏放天气卡、日程、快捷条（乘车码 / 付款码 / 扫一扫）和系统小组件。
- **右侧手势栏**：主屏左滑露出，竖排显示时间、电量、未读消息数，下方是快捷应用入口。
- **下滑展开通知栏**：主屏下滑直接拉起系统通知中心（通过无障碍服务的全局操作实现）。
- **应用抽屉**：上滑拉起、跟手展开；横向分为「常用 / 不常用 / 系统」三页，标签高亮跟随滑动进度。
- **方向仲裁手势**：起手位移里上滑大于横滑才开抽屉，否则交给横滑分页；抽屉内下滑大于横滑则关闭，和 Nova 的手感一致。
- **搜索**：按主页键（停留在主屏时）拉出搜索页。
- **桌面整理**：长按图标拖动换位、建文件夹、移除；固定 20 个槽位。
- **图标包**：可选择已安装的图标包，统一替换图标。
- **天气**：和风天气（QWeather）实时天气、三日预报、空气质量与预警。
- **数据同步**：WebDAV 单文件快照同步主屏布局与偏好（坚果云 / Nextcloud / 群晖均可）。

## 构建

依赖 JDK 21、Gradle 8.9、Android SDK 35；`minSdk 26`。

1. 在项目根目录创建 `local.properties`（**已被 .gitignore 忽略**）：

```properties
sdk.dir=/path/to/Android/Sdk
# 和风天气凭据（可选，不填则天气模块不联网）
qweather.host=your-api-host.qweatherapi.com
qweather.key=your-api-key
# 天气位置（可选，默认北京）
qweather.location=116.41,39.92
qweather.place=北京
```

2. 构建：

```bash
./gradlew assembleDebug
```

`release.sh` / `dev.sh` 是作者本机的快捷脚本（构建、签名并 adb 安装），可以按需修改里面的路径。

## 隐私

仓库里不含任何 API key、个人坐标、账号密码或截图：

- `local.properties`（SDK 路径、天气 key、天气位置）只在本机，已加入 `.gitignore`；
- 天气位置通过 `BuildConfig` 注入，源码里只有中性的默认值；
- WebDAV 账号密码仅保存在设备本地，不写入同步文件，也不进仓库。

## 说明

- 应用包名沿用 `com.he.launcher`。
- 仓库暂未声明开源许可证；如需复用请先联系作者。
