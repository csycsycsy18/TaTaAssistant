# 塔塔助手与攻略站

## 安卓版下载

**[下载塔塔小队长 APK](https://github.com/csycsycsy18/TaTaAssistant/releases/download/android-20261227/TaTaCaptain-20261227.apk)** · [发布说明及 SHA-256 校验值](https://github.com/csycsycsy18/TaTaAssistant/releases/tag/android-20261227)

2026-12-27 调试版，约 73 MiB，支持 Android 7.0 及以上。覆盖安装需要新旧版本签名一致，请先备份重要数据。

## 项目简介

安卓端负责攻略录像分析、阵容管理和游戏辅助。网页端支持查询阵容、图鉴检索、玩家投稿、建议反馈与管理员审核。

## 本地启动

- 用 Android Studio 打开 Android 目录，完成 Gradle 同步后运行 app。也可以在该目录执行 gradlew.bat assembleDebug。
- 网页端使用 Vue 3 和 FastAPI。在 course 目录安装 requirements.txt 中的依赖，运行 start.cmd，访问 http://127.0.0.1:8000 。具体配置见 [部署说明](course/README.md)。
- 真机联调使用 course/USB-Android.cmd，端口为 8012。请仅在可信环境演示。

## 数据与测试

首次运行导入第 41 章草稿。管理员核对后发布，游客即可查看。仓库包含安卓内置图鉴和识别模型，不包含个人录像、运行数据库及管理员口令。

[接口说明](course/openapi.json) 与 [回归测试](course/verify.py) 位于网页工程目录。游戏素材仅用于课程演示，相关权利归原权利人所有。
