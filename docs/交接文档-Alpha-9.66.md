# 工大小助手 Alpha 9.66 交接文档

日期：2026-12-13　版本：**Alpha 9.66 / versionCode 552**

用户 m11732（四张截图）+ m11735「继续」要的三件事：

1. 完善学习通**查成绩 / 考试**；
2. 完善闪动校园**查排行榜**（截图里报「缺 satoken」）；
3. 学习通增加**查询收件箱**（给了 `i.chaoxing.com/base?ws=1` 的门牌）。

## 一、先拿真账号把接口问清楚（不是猜的）

用用户给的账号 `15039885824` 实际登录、实际打过这些接口：

| 接口 | 结果 |
| --- | --- |
| `POST passport2.chaoxing.com/fanyalogin` | ✅ `{"status":true}`，Cookie 落到 `/tmp/cj.txt` |
| `POST mooc2-ans.chaoxing.com/mooc2-ans/visit/courselistdata` | ✅ 56,085 字节，拿到 `courseid/clazzid/cpi`（本账号 cpi=568085234） |
| **`GET notice.chaoxing.com/pc/notice/getNoticeList`** | ✅ **98,933 字节 / 20 条**，这就是收件箱的数据接口 |
| `GET mooc1.chaoxing.com/exam-ans/mooc2/exam/exam-list?courseid=&clazzid=&cpi=` | ✅ 33,372 字节真页面（**参数必须全小写**，大驼峰回 1,170 字节空壳） |
| `GET mooc2-ans/mycourse/stu?…&cpi=…` | ❌ 791 字节「无效的参数」——要按账号算的 `enc` |
| `GET stat2-ans.chaoxing.com/stat2/overall-score/stu-score?…` | ❌ 1,567 字节空页（同样缺 `enc`） |

结论：**收件箱与考试能直连；成绩必须先进课程主页抠 `cpi+enc`**，抠不到就是空 —— 这一点写进了界面文案，没有假装「你没有成绩」。

## 二、这一批落地的东西

| 文件 | 内容 |
| --- | --- |
| `xxt/XxtNoticeList.kt`（新） | 收件箱解析：`parse`（跳过无标题）、`attachOf`（`attachment` 是**字符串套 JSON**）、`kindOf`（先看 `examOrWork` 再看标题）、`courseOf`、`deadlineOf`（长/短两种格式，认不出回空串）、`summary`、`line` |
| `net/api/XxtNoticeApi.kt`（新） | `fetch(cookie, lastId)`：手机 UA + 整条 Cookie 头；回 HTML 就说「会话过期」；解析 0 条回「回包 N 字节，可能是接口变了」 |
| `ui/XxtWorkScreen.kt` | 新增「收件箱」块：刷新、汇总行（共 N 条 / 作业 / 考试 / 未读）、最多 8 条、点开看正文与截止、点带地址的行走浏览器；考试页合并「收件箱里的考试通知」并给「打开考试页」 |
| `run/SdSessionFields.kt`（新） | `satokenOf(json, header)`：正文键 `satoken/saToken/sa_token/satokenValue` → 响应头 `satoken`；**取不到回空串，不拿 token 冒充** |
| `run/SdApi.kt` | 请求后记下响应头 `satoken`（三种大小写）；`parseLogin` 走 `SdSessionFields`；回包缺 satoken 时补一次只读请求再捞 |
| `ui/RunDataScreen.kt` | **真正的根因**：查榜与查记录只传了 `token`，`SdApi` 里 `satoken` 默认空 ⇒ 服务端必然回 1516。现在两处都传 `Prefs.shandongSatoken`；satoken 为空时直接给出「去登录一次」的可执行提示 |

## 三、门禁（实测）

| 项 | 结果 |
| --- | --- |
| 单测 | **4091 项 / 302 类 / 0 失败 0 错误**（9.65 是 4069/301，本批 +22：`XxtNoticeListTest` 14 + `SdSessionFieldsTest` 8） |
| lint | **5 error / 562 warning**（与 9.65 相同的 5 条错误，未新增） |
| APK | `haut-assistant-9.66.0.apk` **28,360,460 字节**，SHA256 `C560492F5D8218CA92CB150C378A4639BE76455B35EABFB695FCCB58AF6A79E9` |

## 四、还没做到的（如实记）

1. **成绩**：课程主页不给 `cpi/enc` 时仍然空；只有「重登一次再试」这一条路，没有绕过的办法。
2. **收件箱翻页**：接口支持 `lastId`，界面这一批只拉首屏 20 条。
3. **收件箱已读**：只读，不回写已读状态（避免替用户改服务器数据）。
4. **考试列表**：直连能出页面，但解析规则这批没接（只借收件箱的考试通知补位），原因是要按课程逐门抠参数、代价高。
5. 真机未验：模拟器没有学习通登录态，收件箱走的是「没有会话」这一支（有截图作证）。
