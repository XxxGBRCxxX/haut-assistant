# 工大小助手 Alpha 9.70 交接文档

日期：2026-12-13　版本：**Alpha 9.70 / versionCode 556**

用户 m12517：**「继续推进其他未完成的地方」**。这一批把 9.69 里「只能跳到网页登录」那一步补成了**真登录**。

## 一、先拿真账号把链路走通（实证）

用 `261070100612 / 114514Agbrc` 直接打学工入口，抓到的完整链路：

```
GET  https://xgxt.haut.edu.cn/xsxt/sys/wjcf/﹡default/index.do
  → 302 https://mapp.haut.edu.cn/cas/login?service=…（wjcf 列表页）
表单：action=/cas/login;jsessionid=…?service=…  username / password / lt / execution=e1s1 / _eventId=submit
POST（password={gilight}_ + Base64）
  → 302 https://xgxt.haut.edu.cn/xsxt/sys/wjcf/﹡default/index.do?ticket=ST-41812-XQEi0TOQHJWARyHp0SSm-jinghua
```

**第一次失败的原因**：只交了 `username/password/execution/_eventId`，**漏了隐藏域 `lt`**，服务器原地弹回登录页。
补上 `lt` 之后一次就过 —— 所以「学工的 CAS 与教务不是同一张票」这个判断是对的，但**表单是同一张**。

## 二、代码落点

| 文件 | 改动 |
| --- | --- |
| `campus/XgxtCas.kt`（新） | `login(studentNo, password, entry)`：用 `LibHttp`（学工自己的罐）+ `LibCas.login`（已处理 `lt`/验证码/错误文案）；成功把罐里的 `haut.edu.cn` 那几条拼成请求头；`headerOf` 是纯函数，域名按点的边界比 |
| `ui/XgxtNativeScreen.kt` | 认证失败时多一颗 **「用保存的学号密码登录」**；一次点击只提交一次密码，失败照抄服务器原话；要验证码就自动改走官方页面 |
| `ui/Shell.kt` | 从 `vm.sessions.session(accountId).studentNo` + `vm.savedPassword(accountId)` 取凭据；取不到就如实说「没保存密码」或「还没登录过教务」 |
| `campus/SchoolCookieStore.kt` | 登录成功后的头走同一张表，网页那条路与原生这条路共用一个存档 |

**为什么不重试**：CAS 撞多了会锁号。`XgxtCas.login` 一次调用只提交一次，失败就把原话交回界面。

## 三、门禁（实测）

| 项 | 结果 |
| --- | --- |
| 单测 | **4111 项 / 306 类 / 0 失败 0 错误 0 跳过**（9.69 是 4106/305，本批 +5：`XgxtCasTest`） |
| lint | **5 error / 569 warning**（错误数与上一版相同） |
| APK | **28,393,228 字节**，SHA256 `77D5EAB56AB3E4D4E2727D2275615EB823F4920CAA39AC46DAEE7778176AA670` |

## 四、没验到什么（如实记）

1. **应用内那颗按钮没在真机上点过**：模拟器里没有学号密码，等效验证是上面那条 curl 链（HTTP 层等价，UI 层没跑）。
2. **学工列表的 JSON 还没解析**：落地页是 WIS 框架（`/xsxt/commoncall/call/<action>-<type>-<model>.do`），
   具体 action 名要进页面点一次列表才能从请求里抄到；这一版只保证「会话拿得到」，不假装读出了违纪记录。
3. itest / U校园 / 学堂在线 三个平台的进度**仍未接**（三套鉴权互不相同）。
4. 场馆预约的**提交**仍未接（只探测、不提交，9.67 起就是这样）。
