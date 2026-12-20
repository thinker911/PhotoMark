<p align="center">
  <img src="branding/ic_launcher_192.png" width="112" alt="PhotoMark">
</p>

<h1 align="center">PhotoMark</h1>

<p align="center">一个能直接在照片上做工程标注的 Android 相机<br>
尺寸、箭头、文字、马赛克，拍完就标，标完就导出</p>

<p align="center">
  <a href="../../releases/latest">下载最新版</a> ·
  <a href="CHANGELOG.md">更新记录</a>
</p>

---

## 这是什么

PhotoMark 不是又一个滤镜相机。它是给「拍下来要跟人讲清楚」这件事做的：现场尺寸、整改位置、故障点、材料清单，拍完在照片上直接画线、拉尺寸、写文字，导出的就是一张能直接发群里的成品图。

拍摄取景框固定 1:1.851 竖版，成片按同一块区域裁切——**看到什么就拍到什么**，不用第二次对构图。

## 功能

**拍摄**

- 优先调系统相机（画质最好），系统相机打不开时退回内置相机（基于 CameraX）
- 取景框 1:1.851，成片与取景一致；支持横竖屏拍摄
- 成片可选另存一份到 `Pictures/PhotoMark`，也可只留在 App 内

**标注**

- 8 种工具：箭头、尺寸线、矩形、圆形、文字标注（圆角框 + 单箭头）、文字、画笔、马赛克
- 颜色与线宽随时切换，粗细滑块常驻底部
- 已标注内容可再次选中：整体拖动、拖控制点缩放、框内点按改文字、✕ 删除
- 撤销 / 重做覆盖所有编辑动作，清空可一键复位

**整理**

- 首页按分组浏览，胶囊横排切换，「全部 / 未分组」常驻
- 首页列数 2 / 3 / 4 / 5 可选（默认 4 列），格子保持 1:1.851，图片不裁切
- 多选：点按、双指滑选、一键全选；支持批量删除、移动到分组、导出到相册
- 分组管理页可改名、排序、批量删除；删除时可选「仅删除分组（照片回未分组）」或「连照片一起删除」

**数据**

- 导出数据包（zip）：照片、原图、标注工程、分组、设置、WebDAV 配置一并打包，换机可完整恢复
- 恢复数据包支持空相册；恢复前会提示清空现有数据
- WebDAV 自动备份，可设间隔天数，也可手动立即备份

**外观**

- 深色 / 浅色 / 跟随系统三档主题
- 设置页可调首页列数，格子圆角与选中圆圈随列数同步缩放

## 下载

到 [Releases](../../releases/latest) 下载最新的 `PhotoMark-vX.Y.Z.apk` 直接安装。

- 最低系统：Android 8.0（API 26）
- 目标版本：Android 13（API 33）
- 签名：自签名，安装时如提示「未知来源」请允许

## 版本号规则

主线从 `1.1.0` 起，补丁位保留两位递增：`1.1.0 → 1.1.01 → 1.1.02 …`，每次 `versionCode` +1。
Release 的 tag 与标题只用 `v` + 版本号，具体改动写在 Release 正文和 [CHANGELOG.md](CHANGELOG.md)。

## 自己构建

不用 Gradle，`app/build.sh` 直接调 SDK 工具链打包：

```bash
# 需要：JDK 17、Android SDK（build-tools 33.0.2、android.jar 33）
export SDK=/path/to/android-sdk
export JDK=/path/to/jdk17
cd app
bash build.sh          # 产出 PhotoMark-v<版本>.apk
```

脚本流程：`aapt2 compile/link` 资源 → `javac` 编译 → `d8` 打包 dex → `zipalign` → `apksigner` 签名。
版本号与 `versionCode` 在 `app/build.sh` 顶部，签名用的 keystore 在 `keystore/`。

## 目录

```
app/
  build.sh                  打包脚本（版本号在这里改）
  AndroidManifest.xml
  java/com/thinker/photomark/
    MainActivity.java       首页：网格、分组、多选、导出恢复
    CameraActivity.java     内置相机（CameraX）：取景框与成片裁切
    EditorActivity.java     标注编辑页：工具面板、颜色、粗细、撤销重做
    AnnoView.java           标注绘制与手势命中
    Anno.java               标注数据模型
    CatActivity.java        分组管理：排序、多选、滑选、删除
    SettingsActivity.java   设置：主题、列数、画质、自动备份
    WebDavActivity.java     WebDAV 配置与备份列表
    PmDialog.java           统一弹窗
    PmToast.java            自绘提示条
    PmUi.java               通用控件（卡片、行、开关、胶囊）
    Icons.java              矢量图标
    Theme.java              配色与明暗主题
    Store.java              照片/分组/缩略图存取
    Backup.java             数据包打包与恢复
    Export.java             导出到相册
    AutoBackup.java         自动备份调度
    WebDav.java             WebDAV 客户端
branding/                   图标与 logo 源文件
keystore/                   签名文件
CHANGELOG.md                逐版更新记录
```

## 致谢

内置相机的取景、对焦、变焦、成片全部由 **[CameraX](https://developer.android.com/media/camera/camerax)** 提供。多设备兼容、横竖屏旋转、闪光灯这些容易踩坑的地方，都是它兜住的——没有 CameraX，这个 App 的内置相机部分基本做不出来。感谢 Android 相机团队与 CameraX 的开源维护者。

## 许可证

[AGPL-3.0](LICENSE) © Thinker。

可以自由使用、修改、分发；但如果你修改后对外提供服务（包括作为网络服务运行），必须把修改后的完整源码以同样的 AGPL-3.0 开放。不提供任何担保。

## 说明

个人自用工具，按自己的使用习惯一路改出来的。有问题欢迎提 Issue，但不保证响应速度。

除 CameraX 外没有第三方依赖；没有统计、没有服务器，照片只存在本机和你自己配置的 WebDAV 上。


## 第三方组件

- CameraX（AndroidX，Apache-2.0）：相机预览与拍照
- jcifs-ng 2.1.10（LGPL-2.1）：SMB/CIFS 备份
- SLF4J 1.7.36（MIT）：jcifs-ng 的日志接口
