package com.haut.assistant.assistant

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent

/**
 * 签到前把蓝牙打开（用户 2026-10-15 第二批点名要的：签到 / 自动签到同时自动打开蓝牙）。
 *
 * ## 能做到哪一步（**不许把话说满**）
 * Android 从 6.0 起**应用不能自己把蓝牙打开**：只能拉起系统那个「允许打开蓝牙」的对话框，
 * 由用户点同意。所以这里叫 [ensureOn]（请你打开），不叫 `enable`（替你打开）——
 * 名字说错，后面的人就会以为我们真能替用户开。
 *
 * 平台那侧为什么需要蓝牙：智慧空间的签到位置来源里有一档就是 **beacon**（见
 * `_work/lib/SIGN_NOTES.md` 里 `signin` 的 `positionType`，0 大屏 / 1 beacon / 2 wifi / 3 定位）。
 * **我们没有任何证据说明「不开蓝牙就一定签不上」**，所以界面文案写的是
 * 「顺手把蓝牙打开，定位那一路才有依据」，而不是「不开蓝牙签不了」。
 *
 * ## 读状态要用 BLUETOOTH_CONNECT（Android 12 起）
 * `BluetoothAdapter.isEnabled` 在 API 31+ 需要 `BLUETOOTH_CONNECT` 权限；没给会抛
 * `SecurityException`。这里一律 try/catch，认不出就回 [State.UNKNOWN] 并**照旧拉起那个对话框**
 * —— 「不知道开没开」与「确定没开」对用户该做的事是同一件（去开一下最省事）。
 */
object BluetoothGate {

    /** 蓝牙现在什么状态（读不出来就是 [State.UNKNOWN]，绝不猜） */
    enum class State { ON, OFF, NO_ADAPTER, UNKNOWN }

    fun state(ctx: Context): State {
        val adapter = adapterOf(ctx) ?: return State.NO_ADAPTER
        return try {
            if (adapter.isEnabled) State.ON else State.OFF
        } catch (e: SecurityException) {
            // Android 12 起没给 BLUETOOTH_CONNECT 时读 isEnabled 会抛这个
            State.UNKNOWN
        } catch (e: Exception) {
            State.UNKNOWN
        }
    }

    private fun adapterOf(ctx: Context): BluetoothAdapter? = try {
        val manager = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        manager?.adapter
    } catch (e: Exception) {
        null
    }

    /**
     * 关着（或者读不出来）就把系统那个「允许打开蓝牙」的对话框拉起来。
     *
     * @return 给用户看的一句话；**已经开着**或**这台手机没有蓝牙**时不会拉起任何界面。
     */
    fun ensureOn(ctx: Context): String = when (state(ctx)) {
        State.ON -> "蓝牙已经开着。"
        State.NO_ADAPTER -> "这台手机没有蓝牙，就不折腾它了。"
        State.OFF, State.UNKNOWN -> {
            val asked = request(ctx)
            if (asked) {
                "顺手把蓝牙打开吧，定位那一路才有依据（系统会弹一个确认框，你点允许就行）。"
            } else {
                "没拉起来蓝牙的开关，你自己去系统设置里开一下也行。"
            }
        }
    }

    /** 拉起系统对话框；拉不起来回 false（**不抛异常**，界面照旧能继续签到） */
    private fun request(ctx: Context): Boolean = try {
        val intent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
        true
    } catch (e: Exception) {
        false
    }

    /** 自动签到那一路（没有界面）用的实话：把状态写进通知正文，不假装开过了 */
    fun autoText(ctx: Context): String = when (state(ctx)) {
        State.ON -> "蓝牙当时是开着的。"
        State.NO_ADAPTER -> "这台手机没有蓝牙。"
        State.OFF -> "蓝牙当时没开，签到那一路少了定位依据（自动跑的时候没法弹框让你开）。"
        State.UNKNOWN -> "蓝牙开没开没读到（Android 12 起读它要蓝牙权限）。"
    }
}
