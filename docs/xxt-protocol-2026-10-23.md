# 学习通协议：2026-10-23 这轮验到什么（2.0.9 不是它，闪动才是；这份只讲学习通）

> 结论先行：**登录、课程、活动列表都用真账号（150****5824）跑通了**；
> **签到链（预签到 → stuSignajax）按公开实现写好了，但还没在真实签到活动上点过一次**。
> 下面每条都写了「怎么验的」，下次接着做不用重来。

## 一、登录：三条路，只有一条通

| 打法 | 结果 | 说明 |
| --- | --- | --- |
| `POST passport2.chaoxing.com/fanyalogin`，password = AES/ECB+hex | `{"msg2":"参数为空"}` | 服务器根本没把 password 解析出来 |
| 同上，password = **DES/ECB/PKCS7 + Base64，key `u2oh6Vu^`** | `{"msg2":"用户名或密码错误"}` | 参数被认了，密码却没对上（DES 这层是对的） |
| **`GET passport2-api.chaoxing.com/v11/loginregister?code=<明文密码>&cx_xxt_passport=json&uname=<手机号>&loginType=1&roleSelect=true`** | **`{"mes":"验证通过","status":true}`** | **可用**。Set-Cookie 里下发 `_uid` / `fid` / `vc3` / `uf` |

所以 `XxtApi.login()` 现在走 v11，失败才退 fanyalogin（DES）。
`XxtCrypto.desEcbBase64()` 就是给兜底那条用的；`XxtCrypto` 仍然零 android 依赖（用 `java.util.Base64`，minSdk 26 够）。

## 二、课程与活动列表（真账号实测）

```
GET mooc1-api.chaoxing.com/mycourse/backclazzdata?view=json&rss=1
    → channelList[].content = { id: 班级id, course.data[0] = { id: 课程id, name, teacherfactor } }
GET mobilelearn.chaoxing.com/v2/apis/active/student/activelist?fid=0&courseId=&classId=&showNotStartedActive=0
    → data.activeList[]（含 id / nameOne / startTime / activeType / status）
```

实测拉了 17 门课；`材料专业导论A` 的活动列表回 3 条、`大学体育-篮球（2026级）` 回 1 条，都是真 JSON。

## 三、签到链（未在真实签到上验证）

按 [MetaQiu/xxtSignApi](https://github.com/MetaQiu/xxtSignApi) 的公开分析实现，`XxtSignApi` 里已有：

1. **预签到**（所有签到前必须先打）：
   `/newsign/preSign?courseId=&classId=&activePrimaryId=&general=1&sys=1&ls=1&appType=15&tid=&uid=&ut=s`
2. **通用签到**：`/pptSign/stuSignajax?activeId=<id>`
   - 位置签到再加 `address` / `latitude` / `longitude` / `fid=0` / `appType=15` / `ifTiJiao=1`
   - 照片签到再加 `objectId`（先 `pan-yz.chaoxing.com/api/token/uservalid` 拿 token，
     再 `pan-yz.chaoxing.com/upload` 传图换 objectId）
3. **签到要求**：`/v2/apis/active/getPPTActiveInfo?activeId=` → `signcode` / `locationText` / 经纬度

**要验的那一步**：等有一个真的签到活动，用「活动」页点进去 → 「签到」页点「预签到 + 签到」，
看回包是不是 `{"result":1,...}`；如果回 HTML 或含糊错误，先把预签到那条的回包记下来。

## 四、这轮 UI 侧动了什么

- 学习通页从「一长页」改成 **四格子导航**：账号 / 活动 / 签到 / 说明（共用 `GdSubBar`，与图书馆一致）。
- 账号页：账号可改、密码填新的再登录即换会话；「换账号」只清会话不清偏好。
- 活动页：列出课程 → 「查签到活动」→ 点一条自动带到签到页。
- 签到页：普通 / 定位 / 照片三种；定位支持「取签到要求」自动填经纬度与地址，也可点校门/教学楼/图书馆预设。
- 照片：从相册选图 → 先传网盘拿 objectId → 再签。
- 另外两件跨页的事：**分享图功能整块删除**（更多页与关于页都删了入口，`AboutTextTest` 改成反向断言）；
  **左上角与左下角重复的返回按钮去重**（删掉 Shell 里那颗 `NeedBack` 浮动按钮，14 处调用摊平）。

## 五、还没做（下一轮接着来）

1. 真实签到活动上的端到端验证（现在只能到「活动列表」这一步）。
2. 手势 / 签到码两种签到在真实活动上的验证（代码已写，走同一个 `stuSignajax`）。
3. 其它「冗长页面」拆子导航：设置页、校园跑、胖乖、统计、教务菜单、传文件 —— 这批只改了学习通一页。
4. 更多页布局的进一步重构（现在已是三格 + 两列方形卡，用户还想要「更合理」的排布，方向待定）。
