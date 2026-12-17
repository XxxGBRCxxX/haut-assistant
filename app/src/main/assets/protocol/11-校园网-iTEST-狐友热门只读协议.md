# 11 · 校园网、iTEST 与狐友热门只读协议

更新日期：2026-12-17  
适用版本：工大小助手 Alpha 9.78.29  
状态说明：本批完成了代码与离线单测，没有在真机、真账号上逐条联网复核；以下把接口来源和边界写清楚，不能把「已实现」当成「已验通」。

## 1. 深澜 srun 校园网一键登录

**可达范围**：校园网内网门户 `http://172.16.154.130`，`ac_id=1`。不在校园网时连接会失败，界面明确提示，不把失败说成密码错误。

### 1.1 在线状态

```
GET /cgi-bin/rad_user_info?callback=<jsonp>&_=<毫秒时间戳>
Referer: http://172.16.154.130/srun_portal_pc?ac_id=1&theme=gongda
```

- 返回 JSONP，先剥掉回调函数名再用 JSON 解析。
- `error == "ok"` 视为在线，本机认证 IP 取 `online_ip` 或 `client_ip`。
- 其他值表示不在线或门户返回错误原文；`online_ip`、`client_ip` 都为空时不能继续登录。

### 1.2 获取 challenge

```
GET /cgi-bin/get_challenge?callback=<jsonp>&username=<账号>&ip=<认证IP>&_=<毫秒时间戳>
```

- `challenge` 即 token，同时作为后续 HMAC-MD5 的密钥、SRBX1 加密密钥与 chksum 拼接字段。
- 账号如需域名后缀，由 `domain` 参数追加，默认空。
- 取不到 challenge 时显示门户返回的 `error`，不伪造登录结果。

### 1.3 登录

```
GET /cgi-bin/srun_portal?callback=<jsonp>&action=login&username=<账号>&password=<{MD5}hmd5>&ac_id=1&ip=<IP>&chksum=<sha1>&info=<SRBX1>&n=200&type=1&os=Android&name=HAUT+Assistant&double_stack=0&_=<时间戳>
```

- `hmd5 = HMAC-MD5(key=challenge, msg=明文密码)`，`password` 字段为 `{MD5}` 后接 `hmd5`。
- `info` 明文为 `{username, password, ip, acid, enc_ver:"srun_bx1"}`，用 challenge 做 `SRBX1`（XXTEA 变体）加密后再 Base64，前缀 `{SRBX1}`。
- `chksum = SHA1(token + username + token + hmd5 + token + ac_id + token + ip + token + n + token + type + token + info)`。
- 成功仅认返回 `error == "ok"`；否则显示 `error`、`error_msg` 或 `ploy_msg` 原话。
- 账号与密码只在内存中使用；界面可另存账号，密码保存在本机加密存储中，不打印、不上传。

**验证边界**：`SrunCrypto` 的加密步骤有离线单测；本批未在校园网真账号上验证成功码和错误码，门户可能调整参数或风控。

## 2. iTEST 只读概览

### 2.1 统一身份认证登录

```
GET  https://sso.unipus.cn/sso/login?service=<URL 编码后的 service>
POST https://sso.unipus.cn/sso/0.1/sso/cip/login
Content-Type: application/json; charset=utf-8
Referer: <统一登录页>
```

- `service` 指向 `https://itestcloud.unipus.cn/utest/itest/login?_rp=%2Fitest%2Fx%3D1797498094772`。
- POST JSON 字段：`username`、`password`、`service`；用户名和密码先在客户端加密为 `ue`、`pe`，再放入 JSON。
- 先访问登录页拿 SSO 会话 Cookie，再提交登录，部分风控要求这一步。
- 返回 JSON 中 `code` 或 `status` 为 `0` 或 `200` 才视为登录接口通过；`1506` 或文案含「验证码」时为平台要求图形验证码，界面提示到官方网页登录后再读。
- 拿到 ticket 后跟随 `service + &ticket=...` 换 iTEST 会话；JSON 未直接给票时，尝试从登录跳转的 Location 中取票。
- 登录是否真正成功以 iTEST 域名下会话 Cookie 和概览接口结果为准，不以统一登录页的跳转地址单独判定。

### 2.2 只读概览

```
GET https://itestcloud.unipus.cn/utest/itest-mobile-api/student/summary?requestType=3
Referer: https://itestcloud.unipus.cn/utest/itest/s/exam
```

- 只请求汇总字段，用于展示考试待办与练习概览；不调用答题、提交或修改类接口。
- 会话 Cookie 存在本机，按账号隔离。
- 失败必须区分未登录、平台拒绝、空包、字段变更、网络失败。字段识别不出来时不显示为 0 条。
- **验证边界**：接口路径与流程按既有实测与客户端代码整理；本批没有重新用真号运行，平台改版或验证码策略变化时可能失败。

## 3. 狐友热门（免登录只读）

Base：`https://cs-ol.sns.sohu.com`  
公共查询参数：`appid`、`app_key_vs`、`flyer`（毫秒时间戳）、`sig`；`sig` 由客户端 `HuyouBrush.sign` 对排序后的参数与本机内置应用常量计算。请求头带 `S-VS` 与 `P-APPID`。

### 3.1 热门圈子

```
GET /v9/category/circle/list?category_type=2&category_id=0&appid=...&app_key_vs=...&flyer=...&sig=...
```

- 从 `data.circleList[]` 读 `circleId`、`circleName`，认不出就跳过，不生成假圈子。
- 页面只展示名称和 id，供下一步按圈子查热门动态。

### 3.2 圈子热门动态

```
GET /v8/circle/feed/list?circle_id=<圈子ID>&count=<1..20>&exposed_circle_pos_feed_id=&exposed_hot_feed_ids=&extras=1&list_type=2&score=-1.759066143423E12&stpl=1,2,3,4,7,9,11,12&tpl=1,3,24,26,27,29&withTop=1&appid=...&app_key_vs=...&flyer=...&sig=...
```

- `list_type=2` 为热门流；`count` 限制为 1..20；`score` 与 `stpl`、`tpl` 为客户端模板参数。
- 从 `data` 中解析动态列表，最多显示接口返回的条目；页面只读，不点赞、不评论、不转发、不刷浏览。
- 打开原帖：`https://h5-ol.sns.sohu.com/hy-moyukik-h5/share/feed/<feedId>`。
- **验证边界**：签名与请求封装跟既有狐友协议实现一致，但本批未对热门接口做真机联网验证；返回结构变化时页面显示没读到，不伪造列表。

## 4. 本批未新增网络协议的部分

- **消息中心规则引擎**：纯本地逻辑，按关键词和消息类型划分高 / 普通 / 低优先级；免打扰时段只拦普通与低优先级，高优先级仍提醒。不涉及服务端协议。
- **今天怎么过 / DDL 中心**：只读聚合本机课表、学习平台待办与手动 DDL；不新增提交接口。
- **体测中心**：本机手动录入与计算，不发请求。
- **场地预约**：更多页只保留「抢场地」一个入口，查全部场地与放号提醒并入原页面；没有新增接口。
- **U校园**：本批按要求移除入口与相关课程页，协议文档中旧记录仅作历史保留。
- **统一登录**：只复用已经存在的教务、学习通、闪动、胖乖与 iTEST 登录流程；iTEST 的账号密码与 AI 配置分开存放，不新增服务端接口。
