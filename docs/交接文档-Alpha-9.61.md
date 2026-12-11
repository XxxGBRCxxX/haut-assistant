# 工大小助手 Alpha 9.61 交接文档

日期：2026-12-11　版本：**Alpha 9.61 / versionCode 547**

这一批对应用户 m10968：附了 9 条真机网络日志（图书馆检索、教务、CAS、座位预约），
要求「**完善学习通签到，搜索网页与 GitHub，完善签到算法**」。

## 一、参考了什么（都是公开仓库，读完再改）

| 仓库 | 拿到的关键信息 |
| --- | --- |
| [lihe-he/xuexitong](https://github.com/lihe-he/xuexitong) | 完整协议表、**反作弊上报链**、类型判定（`otherId`/`activeSort`）、位置抖动、签到回执解析 |
| [cxOrz/chaoxing-signin](https://github.com/cxOrz/chaoxing-signin) | 老一代实现（1840 星，已归档）：普通/拍照/手势/位置/二维码五种的参数形状 |
| [supermandiao/cx-signin-tool](https://github.com/supermandiao/cx-signin-tool) | Android 端的整体流程（位置/签到码/自动签到） |
| [liixnglinb/Superstar-checkin](https://github.com/liixnglinb/Superstar-checkin) | 2026-12 仍在更新的实现，多个账号 + 扫码签到的调度 |

**只做协议层该做的事**：不复制它们的 UI，也不引入它们的依赖。

## 二、这一批改了什么

### 1. 补上「反作弊上报链」（最重要的一条）

`net/api/XxtSignApi.kt`：

```
preSign → GET /pptSign/analysis?vs=1&DB_STRATEGY=RANDOM&aid=<id>
        → 从回包 JS 里抠 code（两种写法都认）
        → GET /pptSign/analysis2?DB_STRATEGY=RANDOM&code=<code>
        → 等 500ms → 才提交 stuSignajax
```

参考实现的注释写得很直白：跳过这段，签到可能回 `success` 但**不计入**。
之前我们只做了 `preSign`，这是「看着成功、其实没签上」最可能的来源。

`submitDelayMs` 做成可写的常量（默认 500ms），单测里能置 0，不用真等。

### 2. 参数补齐

`stuSignUrl(...)` 新增 `courseId / classId / name` 三个可选参数：

- 有就拼进 query，没有就**一个字都不多加**（老调用点行为不变，单测钉着）；
- 四个调用点都补上了：单签、多账号批量、自动签到、AI 工具。

### 3. 回执判定更细

`parseSignResult` / `SignResult.human` 新增三种说法：

- **未登录**（200 + 「请先登录再进行签到」）→ `NetResult.NeedLogin`，界面引导去重登，不再算「这次失败」；
- **距离**（「距离签到位置 37 米」）→ 单独拎出来说还差多少米；
- **滑块**（回包含 `validate`）→ 直说要先过学习通的人机验证。

### 4. 类型判定补 `activeSort` 与「人脸」

`ActiveInfo.detectKind(otherId, ifPhoto, activeSort)`：

- `otherId` 2/3/4/5 → 二维码/手势/位置/签到码；
- `otherId == 0` 时**必须看 `ifphoto`**（普通 vs 拍照，最容易翻车的一处）；
- 都认不出才退回 `activeSort`（5 人脸、6~8 二维码、9 签到码）；
- 两个都认不出 → **回 null，不猜**。

新增 `Kind.FACE`：识别出来只为「别让人以为点了没反应」，`sign()` 直接拒绝并说明要去学习通刷脸。

### 5. 二维码 `enc` 复用（`xxt/EncCache.kt`）

全班是同一张码。第一个账号签成功后把 enc 存 **120 秒**（只在内存），
其余账号/重试直接复用；过期当没有，绝不用过期 enc 硬试。

### 6. 位置签到抖 8 米（`xxt/LocJitter.kt`）

固定六位小数在服务端看来像机器；在 8 米内随机挪一点，经度按 `cos(lat)` 收缩。
种子可复现（单测），半径 0 时原样返回。**不做坐标系转换**（传进来就是 BD-09）。

### 7. 图书馆那条日志的修复

日志 #1/#3/#7 里，`libspace` 的检索接口回的是「统一认证中心跳转中...」那一页 ——
它没有密码框，原来的判据认不出，于是被报成「格式看不懂」。
现在 `OpacJson.LOGIN_MARKS` 加了这句原文，会正确说「要重新登录」。

## 三、门禁（实测）

| 项 | 结果 |
| --- | --- |
| 单测 | **4031 项 / 295 类 / 0 失败 0 错误 0 跳过**（9.60 是 4008/293：+23 例、+2 类） |
| lint | **5 error / 560 warning**（与 9.60 相同，没有新增错误） |
| APK | `haut-assistant-9.61.0.apk` **28,327,692 字节** |

新增测试：`XxtSignApiTest`（code 提取两种写法、未登录识别、课程参数、`detectKind` 六种、
距离文案）、`EncCacheTest`（7 条）、`LocJitterTest`（6 条）、`OpacJsonTest` 加 1 条 CAS 跳转页。

## 四、没做的 / 没验到的（如实记）

1. **没有真机签成功一次**：手上账号是老师（`roletype=3`），看不到学生视角的签到；
   所有路径只能保证「参数与顺序对齐公开实现」，不能保证学校这一版服务端买账。
2. **人脸签到不能代签**：要活体，协议层没有路径 —— 只识别、不假装。
3. **滑块验证不能自动过**：回执里认得出 `validate`，但过验证要人。
4. **座位预约 401**（日志 #9）：`wslib` 的 `mybooking` 说「认证失败」，是 token 过期；
   这一批没动它（属于图书馆会话，不是签到）。
5. **CAS 登录 POST 404**（日志 #6）：这台网络到不了统一认证登录端点，代码里已有专门话术，
   这批判定**不是我们拼错了参数**（同地址 GET 是 200）。
