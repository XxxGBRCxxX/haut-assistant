package com.haut.assistant.xposed

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage

class XposedHook : IXposedHookLoadPackage {
    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        // 只 hook 本应用包名，避免影响其他进程
        if (lpparam.packageName != "com.haut.assistant") return

        XposedBridge.log("HAUT Xposed: loaded in ${lpparam.packageName}")

        // 示例：hook MainActivity.onCreate 以验证模块生效
        XposedHelpers.findAndHookMethod(
            "com.haut.assistant.MainActivity",
            lpparam.classLoader,
            "onCreate",
            android.os.Bundle::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    XposedBridge.log("HAUT Xposed: MainActivity.onCreate intercepted")
                }
            }
        )
    }
}