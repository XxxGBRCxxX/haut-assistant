package com.haut.assistant.ai

import android.content.Context
import com.haut.assistant.data.prefs.Prefs

/**
 * **插件注册表**（2026-12-02）：启动时读一次偏好，之后由增删改的入口负责刷新。
 *
 * 为什么不把 `ctx` 塞进 `AgentSpec.availableTools`：那个函数被十几处调用（提示词、白名单、悬浮球…），
 * 加参数会牵一片；这里用一个进程内单例，`availableTools()` 与 `AgentTools.run` 都直接读它。
 */
object PluginRegistry {

    @Volatile
    private var cache: List<ToolPlugin.Plugin> = emptyList()

    fun reload(ctx: Context) {
        cache = runCatching { ToolPlugin.decode(Prefs.toolPlugins(ctx)) }.getOrDefault(emptyList())
    }

    fun set(list: List<ToolPlugin.Plugin>) {
        cache = list.take(ToolPlugin.MAX)
    }

    fun all(): List<ToolPlugin.Plugin> = cache

    fun enabled(): List<ToolPlugin.Plugin> = cache.filter { it.enabled }

    fun find(name: String): ToolPlugin.Plugin? = cache.firstOrNull { it.name == name }

    /** 增或改（同名覆盖），返回刷新后的列表。 */
    fun upsert(ctx: Context, p: ToolPlugin.Plugin): List<ToolPlugin.Plugin> {
        val list = (cache.filterNot { it.name == p.name } + p).take(ToolPlugin.MAX)
        cache = list
        Prefs.setToolPlugins(ctx, ToolPlugin.encode(list))
        return list
    }

    fun remove(ctx: Context, name: String): List<ToolPlugin.Plugin> {
        val list = cache.filterNot { it.name == name }
        cache = list
        Prefs.setToolPlugins(ctx, ToolPlugin.encode(list))
        return list
    }

    fun setEnabled(ctx: Context, name: String, on: Boolean): List<ToolPlugin.Plugin> {
        val list = cache.map { if (it.name == name) it.copy(enabled = on) else it }
        cache = list
        Prefs.setToolPlugins(ctx, ToolPlugin.encode(list))
        return list
    }
}
