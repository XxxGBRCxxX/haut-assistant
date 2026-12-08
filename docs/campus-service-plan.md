# 工大小助手 · 校园服务同步方案（水电 / 学习通 / 校园跑）

对应机器人侧已完成的实现（`astrbot_plugin_haut_jwc` v1.4.1）。
Android 侧**尚未开始改代码**：这一批要动 Compose 页面 + 路由 + 两个网络客户端，并且必须
重新出 APK、用真账号在手机上点一遍。先定方案，避免半成品塞进你们的 App。

---

## 一、要加的三项（只读）

| 功能 | 接口 | 密码处理 | 备注 |
|---|---|---|---|
| 水电查询 | `POST https://xqh5.17wanxiao.com/smartWaterAndElectricityService/SWAEServlet`<br>`?param={"cmd":"getbindroom","account":"<学号>"}&customerCode=43&method=getbindroom` | **不需要密码**，只要学号 | 河南工大 `customerCode=43`；回包 `body` 里还是 JSON 字符串，要再解一层 |
| 学习通签到查询 | 登录 `passport2-api.chaoxing.com/v11/loginregister` → 课程 `mooc1-api.chaoxing.com/mycourse/backclazzdata` → 活动 `mobilelearn.chaoxing.com/v2/apis/active/student/activelist` | 账号密码**只在内存**，用完即丢 | **只查询，不签到**；不实现 preSign / stuSignajax |
| 校园跑 | 社区协议（闪动校园 8.6.8） | — | 登录要过滑块验证码 + AES 签名；**只读**（记录/围栏），不做模拟跑步 |

**重点修正（机器人侧刚踩到的）**：水电那个 Servlet **只认 POST**，GET 直接 405。
参数放 query，body 空；若仍 405，再把参数放表单 body 重试一次。

---

## 二、要动的文件（预估）

```
data/campus/WanxiaoApi.kt      ~120 行  水电查询（OkHttp + org.json，POST）
data/campus/XxtApi.kt          ~140 行  学习通只读（CookieJar + 三段接口）
ui/CampusServiceScreen.kt      ~260 行  Compose 一页三卡：水电 / 学习通 / 校园跑
ui/Nav.kt                      +1 行    data object CampusService : Route
ui/Shell.kt                    +1 行    Route.CampusService -> CampusServiceScreen(vm)
ui/MoreScreen.kt               +1 行    Entry(...,"校园服务","水电、学习通（只读）") { nav.push(...) }
```

## 三、验收步骤

1. `gradle :app:assembleDebug`（本机约 2–4 分钟）
2. 装到手机 → 更多 → 校园服务
3. 水电：输学号 → 应列出绑定房间；点一间 → 余额
4. 学习通：输账号密码 → 应列出课程数 + 进行中的签到活动；**不应有任何“签到”按钮**
5. 明文检查：密码输入框用 `PasswordVisualTransformation`，页面不显示学号全称（打码）

## 四、风险

- 学习通登录接口可能是 DES 版（`fanyalogin`），老接口 `loginregister` 可能已弃用 → 先按老的写，报错再切
- 水电 `customerCode` 目前写死 43，别的学校要改成参数
- 校园跑若内置协议，需要把 Python 的 AES/签名逻辑翻成 Kotlin，维护成本高 → **建议先留入口指向“用机器人查”**