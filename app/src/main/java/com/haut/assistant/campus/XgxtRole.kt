package com.haut.assistant.campus

import org.json.JSONObject

/**
 * 学工系统（金智 WIS）的「应用角色切换」（2026-12-14 真账号实证后补上）。
 *
 * ## 为什么每个应用调用前都要切一次角色
 *
 * 学工系统按「账号在某个应用里的角色（学生端 / 教师端 / 管理员）」校验接口权限。
 * 刚跟着 CAS 落地时，会话里还没有这个应用的角色，直接调业务接口一律回
 * **HTTP 403**（就是那张 403 页面，不是参数错）。前端页面加载后会自己走一遍：
 *
 * 1. `GET  /xsxt/sys/<app>/<星号>default/index.do`（路径里那段是通配段） —— 落地页 HTML 里的 `WIS_CONFIG`
 *    带着 `APPID` 与 `APPNAME`；
 * 2. `POST /xsxt/sys/swpubapp/indexmenu/getAppConfig.do?appId=<APPID>&appName=<APPNAME>`
 *    —— 回包 `HEADER.dropMenu[0].id` 就是这个账号在该应用下的角色 id
 *    （**随账号变，不能写死**）；
 * 3. `POST /xsxt/sys/funauthapp/api/changeAppRole/<APPNAME>/<roleId>.do`
 *    —— 回 `{"success":true}` 才算切好；
 * 4. 之后才能调业务接口。
 *
 * **每切一次只对一个应用有效**：切到 `xsqjapp`（请假）之后调 `wjcf`（违纪）又会 403，
 * 反之亦然 —— 所以两个客户端都是「先切自己的角色，再调自己的接口」。
 *
 * 只做角色切换，**不调任何写业务接口**（`changeAppRole` 只换读数据用的角色）。
 */
object XgxtRole {

    /** 取应用配置的接口（POST，空体）。 */
    const val CONFIG_PATH = "/xsxt/sys/swpubapp/indexmenu/getAppConfig.do"

    /** 切角色的接口前缀：后面接 `<appName>/<roleId>.do`。 */
    const val ROLE_PATH = "/xsxt/sys/funauthapp/api/changeAppRole/"

    /** 切角色这一步的三种结局。 */
    enum class State { OK, NEED_LOGIN, FAILED }

    /**
     * 从应用首页 HTML 里抠 `APPID` 与 `APPNAME`。
     *
     * 页面里就是 `APPID: "4810794463325921",`、`APPNAME:"xsqjapp",` 这种写法
     * （键名带不带引号、冒号两边有没有空格都认）。抠不到回 null，不猜。
     */
    fun appOf(html: String): Pair<String, String>? {
        val id = Regex("""APPID["']?\s*:\s*["']([^"']+)["']""").find(html)?.groupValues?.get(1)?.trim().orEmpty()
        val name = Regex("""APPNAME["']?\s*:\s*["']([^"']+)["']""").find(html)?.groupValues?.get(1)?.trim().orEmpty()
        if (id.isEmpty() || name.isEmpty()) return null
        return id to name
    }

    /** 从 getAppConfig 的回包里取 `HEADER.dropMenu[0].id`（角色 id）。 */
    fun roleIdOf(configJson: String?): String? {
        val text = configJson?.trim().orEmpty()
        if (text.isEmpty()) return null
        val obj = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val menu = obj.optJSONObject("HEADER")?.optJSONArray("dropMenu") ?: return null
        val first = menu.optJSONObject(0) ?: return null
        val id = first.optString("id").trim()
        return id.ifEmpty { null }
    }

    fun configUrl(appId: String, appName: String): String =
        XgxtClient.ORIGIN + CONFIG_PATH + "?appId=" + appId + "&appName=" + appName

    fun roleUrl(appName: String, roleId: String): String =
        XgxtClient.ORIGIN + ROLE_PATH + appName + "/" + roleId + ".do"

    /** changeAppRole 的回包是不是成功（`{"success":true}`，空白不敏感）。 */
    fun isSuccess(body: String?): Boolean =
        body != null && Regex(""""success"\s*:\s*true""").containsMatchIn(body)

    /**
     * 把当前会话切到 [pageUrl] 所属应用的默认角色。
     *
     * 步骤：GET 应用首页（也顺便确认会话没过期）→ getAppConfig → changeAppRole。
     * 任一步拿不到东西就回 [State.FAILED]；页面是登录页回 [State.NEED_LOGIN]。
     */
    fun ensure(session: XgxtClient.Session, pageUrl: String): State {
        session.setReferer(pageUrl)
        val html = session.get(pageUrl) ?: return State.FAILED
        if (XgxtWjcf.isLoginPage(html)) return State.NEED_LOGIN
        val app = appOf(html) ?: return State.FAILED
        val cfg = session.post(configUrl(app.first, app.second), "") ?: return State.FAILED
        val role = roleIdOf(cfg) ?: return State.FAILED
        val done = session.post(roleUrl(app.second, role), "")
        return if (isSuccess(done)) State.OK else State.FAILED
    }
}
