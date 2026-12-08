package com.haut.assistant.ai

/**
 * **工程体检**（2026-12-02，回答用户那句「增加 .NET 和 Android 等编译工具，支持打包项目」）。
 *
 * ## 为什么不是「编译工具」
 * 手机上**没有** JDK / Android SDK / d8 / gradle / .NET SDK —— 真正编译打包在这台设备上
 * 做不到（要有工具链、要几 GB 空间、要几分钟 CPU）。假装「编译成功」比做不到更糟。
 *
 * 能做的是**离线体检**：看一个工程的结构对不对、缺什么、按什么命令在电脑上打。
 * 这恰好是「编译失败」最常见的原因（少 `AndroidManifest.xml`、忘了 `pub get`、
 * `TargetFramework` 写错），而且**纯本地、秒回**。
 *
 * ## 判据从哪来
 * 只看「文件在不在 + 关键字段有没有」，不解析完整语法：
 * - Android：`settings.gradle(.kts)`、app 模块的 `build.gradle`、`AndroidManifest.xml`、`gradlew`
 * - Flutter：`pubspec.yaml`、`lib/main.dart`、`android/` 或 `ios/`、`.dart_tool/`（有没有 `pub get`）
 * - .NET：至少一个 `.csproj`，里面有没有 `<TargetFramework>`
 * - Node：`package.json` 里有没有 `scripts.test`
 * - Python：`pyproject.toml` / `setup.py` / `requirements.txt` 任一
 *
 * 纯逻辑（文件系统由调用方以「查名字 + 读文本」两个函数注入），单测能钉。
 */
object ProjectCheck {

    enum class Kind(val label: String) {
        ANDROID("Android / Gradle"),
        FLUTTER("Flutter"),
        DOTNET(".NET"),
        NODE("Node.js"),
        PYTHON("Python"),
        UNKNOWN("认不出")
    }

    enum class Level { OK, WARN, BAD }

    data class Finding(val level: Level, val text: String)

    /** 按顶层文件名认工程类型（顺序有意义：Flutter 同时有 android/ 与 pubspec）。 */
    fun detect(names: Collection<String>): Kind {
        val set = names.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (set.contains("pubspec.yaml")) return Kind.FLUTTER
        if (set.any { it.endsWith(".csproj") || it.endsWith(".sln") }) return Kind.DOTNET
        if (set.contains("settings.gradle") || set.contains("settings.gradle.kts") ||
            set.contains("gradlew") || set.contains("gradlew.bat")
        ) return Kind.ANDROID
        if (set.contains("package.json")) return Kind.NODE
        if (set.contains("pyproject.toml") || set.contains("setup.py") ||
            set.contains("requirements.txt")
        ) return Kind.PYTHON
        return Kind.UNKNOWN
    }

    /**
     * 体检。
     *
     * @param exists 某个相对路径在不在（`app/src/main/AndroidManifest.xml` 这种）
     * @param read 读一个文本文件的前几 KB；读不到回 null
     */
    fun checks(kind: Kind, exists: (String) -> Boolean, read: (String) -> String?): List<Finding> {
        val out = ArrayList<Finding>()
        when (kind) {
            Kind.ANDROID -> {
                out.add(need(exists, "settings.gradle", "settings.gradle.kts（Gradle 工程入口）"))
                out.add(need(exists, "gradlew", "gradlew（用系统 gradle 也能打，但版本可能对不上）"))
                out.add(need(exists, "app/build.gradle", "app/build.gradle（模块配置）"))
                out.add(need(exists, "app/src/main/AndroidManifest.xml", "AndroidManifest.xml（清单）"))
                val g = read("app/build.gradle") ?: read("app/build.gradle.kts") ?: ""
                if (g.isNotBlank()) {
                    if (!g.contains("applicationId")) out.add(Finding(Level.WARN, "app/build.gradle 里没看到 applicationId"))
                    if (!g.contains("versionCode")) out.add(Finding(Level.WARN, "app/build.gradle 里没看到 versionCode"))
                    if (!g.contains("compileSdk") && !g.contains("compileSdkVersion")) {
                        out.add(Finding(Level.WARN, "app/build.gradle 里没看到 compileSdk"))
                    }
                }
                if (exists("local.properties")) {
                    out.add(Finding(Level.OK, "有 local.properties（本机 SDK 路径；别提交进版本库）"))
                }
            }
            Kind.FLUTTER -> {
                out.add(need(exists, "pubspec.yaml", "pubspec.yaml"))
                out.add(need(exists, "lib/main.dart", "lib/main.dart"))
                if (!exists("android") && !exists("ios")) {
                    out.add(Finding(Level.BAD, "没有 android/ 也没有 ios/ —— 还没 create 平台目录，打不出包"))
                }
                if (!exists(".dart_tool")) out.add(Finding(Level.WARN, "没有 .dart_tool/：还没跑过 flutter pub get"))
                val y = read("pubspec.yaml") ?: ""
                if (y.isNotBlank() && !y.contains("environment:")) {
                    out.add(Finding(Level.WARN, "pubspec.yaml 里没看到 environment:（SDK 版本约束）"))
                }
            }
            Kind.DOTNET -> {
                if (!existsCsproj(exists)) out.add(Finding(Level.BAD, "没找到 .csproj（只有 .sln 也算缺项目文件）"))
                val proj = readCsproj(read, exists)
                if (proj.isBlank()) {
                    out.add(Finding(Level.WARN, "读不到 .csproj 内容，TargetFramework 没法核"))
                } else {
                    if (!proj.contains("<TargetFramework")) {
                        out.add(Finding(Level.BAD, ".csproj 里没有 <TargetFramework>，dotnet build 会直接失败"))
                    }
                    if (proj.contains("WPF") || proj.contains("UseWPF")) {
                        out.add(Finding(Level.OK, "这是 WPF 工程：只能在 Windows 上打，Linux/macOS 打不了"))
                    }
                }
            }
            Kind.NODE -> {
                out.add(need(exists, "package.json", "package.json"))
                val pkg = read("package.json") ?: ""
                if (pkg.isNotBlank() && !pkg.contains("\"test\"")) {
                    out.add(Finding(Level.WARN, "package.json 里没有 test 脚本"))
                }
                if (!exists("package-lock.json") && !exists("pnpm-lock.yaml") && !exists("yarn.lock")) {
                    out.add(Finding(Level.WARN, "没有锁文件（安装出来的依赖版本会漂）"))
                }
            }
            Kind.PYTHON -> {
                out.add(need(exists, "requirements.txt", "requirements.txt 或 pyproject.toml / setup.py 任一"))
                if (!exists("tests") && !exists("test")) {
                    out.add(Finding(Level.WARN, "没看到 tests/ 目录"))
                }
            }
            Kind.UNKNOWN -> out.add(
                Finding(Level.BAD, "认不出这是什么工程：没有 pubspec.yaml / *.csproj / gradlew / package.json / pyproject.toml")
            )
        }
        if (out.isEmpty()) out.add(Finding(Level.OK, "结构看起来是完整的"))
        return out
    }

    /** 在电脑上怎么打（手机不代编，这一步只能给命令）。 */
    fun buildHint(kind: Kind): String = when (kind) {
        Kind.ANDROID -> "在工程目录跑 `./gradlew assembleDebug`（Windows 用 `gradlew.bat`）；产物在 app/build/outputs/apk/。"
        Kind.FLUTTER -> "先 `flutter pub get`，再 `flutter build apk --release`；产物在 build/app/outputs/flutter-apk/。"
        Kind.DOTNET -> "`dotnet build -c Release`，发布用 `dotnet publish -c Release -r win-x64 --self-contained false`（WPF 只能在 Windows）。"
        Kind.NODE -> "`npm ci`（或 pnpm i）之后 `npm test`；打服务端包用项目自己的 package 脚本。"
        Kind.PYTHON -> "`python -m venv .venv` → 装依赖 → `python -m unittest discover -s tests`；打包用 `python -m build` 或项目脚本。"
        Kind.UNKNOWN -> "先确认工程根目录（要能看到构建入口文件），再来体检。"
    }

    /** 一句话汇总：`2 个要修 · 3 个注意 · 5 个正常`。 */
    fun summary(findings: List<Finding>): String {
        val bad = findings.count { it.level == Level.BAD }
        val warn = findings.count { it.level == Level.WARN }
        val ok = findings.count { it.level == Level.OK }
        return bad.toString() + " 个要修 · " + warn + " 个注意 · " + ok + " 个正常"
    }

    fun line(f: Finding): String = when (f.level) {
        Level.OK -> "· ✓ " + f.text
        Level.WARN -> "· ! " + f.text
        Level.BAD -> "· ✗ " + f.text
    }

    // ── 内部 ──

    private fun need(exists: (String) -> Boolean, path: String, label: String): Finding =
        if (exists(path)) Finding(Level.OK, "有 " + label)
        else Finding(Level.BAD, "缺 " + label + "（" + path + "）")

    private fun existsCsproj(exists: (String) -> Boolean): Boolean =
        exists("__any_csproj__")

    private fun readCsproj(read: (String) -> String?, exists: (String) -> Boolean): String =
        read("__any_csproj__") ?: ""
}
