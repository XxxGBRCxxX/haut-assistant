# HAUT Xposed Module

## 模块信息
- 包名：com.haut.assistant.xposed
- 入口类：com.haut.assistant.xposed.XposedHook
- 目标包名：com.haut.assistant

## 构建说明
1. 将本模块作为独立 APK 构建（需添加 Xposed API 依赖）
2. 安装到设备
3. 在 LSPosed/Riru 中启用模块
4. 重启目标应用

## 当前 Hook 点
- MainActivity.onCreate（验证用）