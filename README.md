# 🪁 纸鸢 Paper Kite

一款 Android 剪贴板历史管理器。自动记录你复制过的文字，随时查找、收藏、标签、导出；配合可自定义的悬浮边栏，不用切换应用也能快速取用最近复制的内容。

> 原生 Android（Kotlin）实现 · v1.0.0

## ✨ 功能特性

- **自动捕获剪贴板历史**
  - 前台服务实时监听复制事件
  - 后台受限时自动回退：Shizuku → 悬浮窗焦点 → 无障碍，多通道保证可读
  - 记录数量、捕获间隔、自动清理天数均可配置

- **悬浮边栏（核心体验）**
  - 一条可自由拖动、记忆位置的贴边细线
  - 六种手势：向内滑 / 向上滑 / 向下滑 / 单击 / 双击，每种可自定义动作
  - 动作支持：展开面板 / 复制最新 / 打开应用 / 无动作
  - 展开面板展示最近剪贴记录，点按即复制并收起
  - 面板宽高可调，底部上滑可关闭

- **首页浏览**
  - 列表 / 网格（块）两种视图一键切换
  - 关键词搜索 + 内容高亮
  - 多种排序：最新优先 / 最早优先 / 内容长→短 / 短→长
  - 置顶、收藏、标签管理，批量选择操作

- **数据管理**
  - 详情页完整查看与复制
  - 回收站：误删可恢复，支持彻底删除
  - 导出为文本 / JSON
  - 缓存 / 日志 / 历史一键清理（设置页可查看占用）

- **其他**
  - 开机自启、防杀进程重启守护
  - 权限管理页集中查看五项权限状态
  - 隐藏后台任务（可不出现在最近任务列表）

## 📱 系统要求

- Android 7.0（API 24）及以上
- 悬浮窗权限：**必选**（悬浮边栏 + 后台捕获）
- Shizuku：**可选**（增强后台剪贴板读取能力）

## ⚙️ 权限说明

| 权限 | 用途 | 是否必选 |
|---|---|---|
| 悬浮窗 | 悬浮边栏、后台剪贴板读取 | 必选 |
| 通知 | 前台服务常驻提示 | 必选 |
| 无障碍 | 剪贴板捕获的兜底通道 | 可选 |
| Shizuku | 通过 Shizuku 服务读取剪贴板 | 可选 |
| 忽略电池优化 | 保证后台服务不被系统休眠 | 建议 |

## 🛠 安装与构建

```bash
# Debug 构建
./gradlew assembleDebug

# 安装到已连接的设备
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

> 开发阶段使用 debug 签名即可。正式签名见 `keystore.properties`（不入库）。

## 📂 项目结构

```
app/src/main/java/com/starrynight/paperkite/
├── service/          # 前台捕获、悬浮边栏、多通道回退读取
├── shizuku/          # Shizuku UserService 与客户端管理
├── data/             # SQLite、Repository、SharedPreferences
├── ui/
│   ├── home/         # 首页（列表/网格、搜索、排序、批量）
│   ├── detail/       # 详情页
│   ├── recycle/      # 回收站
│   ├── favorites/    # 收藏夹
│   ├── search/       # 搜索
│   ├── export/       # 导出
│   └── settings/     # 设置（权限管理、存储占用、边栏与手势配置）
├── util/             # 工具类
└── MainActivity.kt
```

技术栈：Kotlin · MVVM · LiveData/ViewModel · RecyclerView · Coroutines · SQLiteOpenHelper · Gson · Shizuku（AIDL）

## 📄 License

本项目基于 [MIT License](LICENSE) 开源。

---

*愿你剪下的每一段文字，都能在需要的时刻被找回。*
