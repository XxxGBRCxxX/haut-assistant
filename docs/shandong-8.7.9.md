# 闪动校园协议升级到 8.7.9（App 侧，2026-10-23）

这轮只动了两件事：**把签名档换到实测能登录的那一版**，以及**在跑步页加一块只读的协议诊断**。
不碰跑步七步的既有逻辑（那部分还没在真活动上验过，见 07 项目的 `docs/协议实测记录.md` 第十二节）。

## 一、为什么要换档

App 里原来的默认档是 `PROFILE_209`，它的 `signKey` 用的是 `F44B0282BEA83557`。
2026-10-23 用真账号在 07 项目上验出来：**那个是字段加密的 key，不是 sign 的 key**。正确的 sign key 按
EasyRun 的 `environmentSignSeed(9)` 取，是 `Z3MDTC9JATA1SSYB`；`channel` 也要从 `other` 改成 `xiaomi`。
两处不改，服务端会回「密码不正确」（`1604`），把人引到错误的方向。

新档 `SdCrypto.PROFILE_879`：

| 字段 | 值 |
| --- | --- |
| appVersion / buildVersion | `8.7.9` / `26101910` |
| signKey | `Z3MDTC9JATA1SSYB`（`k32` 补零到 32 字节） |
| fieldKey / iv | `F44B0282BEA83557` / `01234ABCDEF56789` |
| sliderKey | `Ukp3hmSe7BmMcgbE`（AES-128-ECB） |
| channel | `xiaomi` |

`SdApi` 的 `profile` 默认值改成 `PROFILE_879`；`common()` 的 `channel` 从 `profile.channel` 取。

## 二、表单头

8.7.9 的新接口要这五个头：`app: run-front`、`api: <路径第一段>`、`v: <路径第二段>`、`pv: 2`、`e: 1`、`k: ''`。
`SdApi.post()` 现在统一带上；调用点显式传的 `v`/`api` 优先（登录那几步仍然用 `loginCheck` / `loginPassword`）。

## 三、协议诊断（跑步页新增一块）

两个只读按钮，登录后可见：

| 按钮 | 调什么 | 说人话的规则 |
| --- | --- | --- |
| 查人脸底图 | `/face/getUserFaceImg` | `faceImg` 为空 → 直说「没有底图，开跑必失败」；有则显示阈值 `similarityValue`、`faceAuth`、`faceEnabled`、`faceModelType` |
| 查本学期规则 | `/run/querySunRunAbstractInfoV2` | **没有 data = 学期没开始**（服务端只回 code 0），不当错误；有则显示里程区间、配速区间、步幅上限 |

字段名反直觉，代码里注释写死了：`maxPace` 是**最快**、`minPace` 是**最慢**、`segmentStrideAvg` 单位是**厘米**。

## 四、门禁与产物

- `:app:testDebugUnitTest`：**BUILD SUCCESSFUL**（含 `AboutTextTest`；更新日志里不许出现手抄版本号，所以两条新文案都写成「另有说法」）
- `:app:assembleDebug`：`app-debug.apk` **21,667,152 字节**
- 版本：`versionCode 65` / `versionName 4.14.0`（aapt2 实测）
- 交付：`交付产物\04-工大小助手\gongda-assistant-4.14.0-debug.apk`
  SHA256 `745BB83CFC04FE7110F6D8E70DC80E539AFCADF297CD0289292314BDA14AA527`
  4.13.0 已移到 `归档\旧版本\haut-assistant\`

## 五、没做的

- **滑块自动识别**没搬进 App：`SliderLogin` 仍是手动拖。网页版（07）有完整 NCC 匹配，
  移植进来要真账号反复验，收益不抵成本。所以 App 里仍是「网页版登录后粘 token」，或手动拖滑块。
- 人脸**上传**（`aliyun/oss/getToken` + OSS PUT + `CompareFace`）这一版只查状态、不动账号；
  **2026-10-26 晚（4.46.0）已补齐**，见下面第六节。

## 六、人脸上传与比对（4.46.0 补上的那半条）

链路照 EasyRun 的 `internal/protocol/face.go`（Go 参考实现）与 07 项目的 `lib/face.js`（Node）复刻，
四步一条不改：

```
1) POST run/checkSunRunConfig      → faceAuth / runScene / similarityValue / faceImg / faceCheckConfigList[]
2) aliyun/oss/getToken {tokenType:""} 换 STS 凭据
   PUT https://sd-campus-badge.oss-cn-hangzhou.aliyuncs.com/<Directory>/face/run/<md5>.<ext>
   Authorization: OSS <AK>:base64(hmac-sha1(AKSecret, stringToSign))
3) aliyun/oss/getToken {tokenType:"1"} 换另一套凭据
   POST facebody.cn-shanghai.aliyuncs.com  Action=CompareFace Version=2019-12-30
   ImageURLA=本次图URL  ImageURLB=底图URL  → Data.Confidence（0~100）
4) confidence ≥ similarityValue 才算过；每一次写进 finish 的 faceCheckRecordList
```

App 侧的落点：

| 文件 | 做什么 |
| --- | --- |
| `run/FaceSign.kt` | **纯逻辑**：percentEncode（大写百分号编码）、OSS V1 签名、阿里云 RPC 签名（HMAC key 是 `secret + "&"`）、对象名、`faceCheckRecordList` 条目、阈值与计划距离 |
| `run/SdFace.kt` | 网络：底图下载、OSS PUT、CompareFace、按预检次数逐次跑（`buildRecords`） |
| `run/SdApi.kt` | 新增 `checkRunConfig()` / `ossToken()`；`pushRun(face = …)` 在开跑成功后、传轨迹前做人脸，`faceCheckRecordList` 是真的列表（以前硬写 `emptyList()`） |
| `ui/RunFaceCard.kt` | 四步界面：读底图 → 起跑预检 → 备照片（底图原样或相册）→ 试校验一次 |

几条**必须记住**的判据：

- **签名两处细节**：OSS 的待签名串里 Content-MD5 那一行是空的（`PUT\n\n<content-type>\n…`）；
  阿里云 RPC 的 HMAC key 是 `AKSecret + "&"`，不是 `AKSecret`。写错报的是 `SignatureDoesNotMatch`，
  看起来像「密钥不对」，实际是签名串错了。
- **百分号编码要大写**（`%2F` 不是 `%2f`）—— 小写会和参考实现对不上，签名直接差一位。
- **两套 STS 凭据不能混用**：`tokenType=""` 只用于上传，`tokenType="1"` 只用于调 CompareFace。
- **要不要做人脸看 `faceAuth`**，且场景必须是阳光跑（`runScene` 0 或 20）；
  `faceEnabled` 是账号级旧开关，不能拿它当判据。
- 比对在**阿里云侧**完成、两边都是 URL，所以「底图原样传成 `face/run/` 的一张图再和底图自己比」
  协议上合法（相似度 100）。服务端有没有另做「原图重放」检测是另一层的事，这一层只保证分数够。
- `faceCheckRecordList` 每条的字段（照 EasyRun 的 `FaceCheckRecord`）：
  `checkIndex / randomDistance / popTime / checkDistance / checkLng / checkLat / runFaceImg /
  runFaceUpload / confidence / hasChecked / faceRequestId / finishFaceCheck`。
  **`popTime` 与 `checkDistance` + 经纬度不能省** —— 服务端拿它们跟轨迹对时间。