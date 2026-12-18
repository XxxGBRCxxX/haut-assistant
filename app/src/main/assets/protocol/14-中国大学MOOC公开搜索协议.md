# 中国大学 MOOC 公开课程搜索协议

> 平台：中国大学 MOOC（icourse163）公开搜索联想接口。
> 只做公开课程搜索，不登录、不获取个人课程、不提交学习进度或考试答案。
> 验证程度：接口由公开网页脚本整理并在本机请求验证过基本回包；课程内容、成绩与选课仍以官网为准。

---

## 一、用途

- 输入关键词后列出可搜索到的公开课程：课程名、学校、学期 ID、频道；
- 点击条目或按钮打开官方搜索页 / 官网继续查看；
- 不回传成绩、学习进度、个人选课或账号信息。

---

## 二、请求流程

### 1. 先访问搜索页拿会话 Cookie

```
GET https://www.icourse163.org/search.htm?search=<URL 编码的关键词>
```

从响应头 `Set-Cookie` 中取：

```
NTESSTUDYSI=<值>
```

如果没有下发该 Cookie，接口无法直接调用；此时报告会话失败，不伪造结果。

### 2. 调用搜索联想接口

```
POST https://www.icourse163.org/web/j/courseSuggestionBean.listSimapleCourseDto.rpc?csrfKey=<NTESSTUDYSI>
Content-Type: application/x-www-form-urlencoded
Cookie: NTESSTUDYSI=<NTESSTUDYSI>
Referer: https://www.icourse163.org/search.htm?search=<关键词>
Origin: https://www.icourse163.org
```

表单：

```
keyword=<关键词>
```

### 3. 回包字段

```json
{
  "code": 0,
  "result": [
    {
      "id": 123456,
      "name": "<课程名称>",
      "schoolName": "<学校名称>",
      "currentTermId": 1000001,
      "categoryChannel": "<频道>"
    }
  ]
}
```

判定：

- `code != 0`：接口拒绝，展示 `message`（缺省显示 `code`）；
- `result` 不存在或为空：返回「没有查到相关公开课程」，不显示空壳成功；
- `id <= 0` 或课程名为空的条目过滤掉；
- 不根据字段拼造官方详情 URL，只展示真实字段并打开官方搜索页。

---

## 三、常见失败

| 情况 | 说明 |
| --- | --- |
| 直接调用 RPC、没有 csrfKey / Cookie | 返回 `code=-1002`（非法跨域 / 缺少会话） |
| HTTP 401/403 | 平台拒绝，提示稍后重试，不冒充无结果 |
| HTTP 其他非 2xx | 网络或服务失败 |
| 回包非 JSON | 页面改版或被拦截，报告解析失败 |

---

## 四、代码位置

- `app/src/main/java/com/haut/assistant/net/api/MoocApi.kt`
  - `Course(id, name, school, termId, channel)`
  - `studySession(setCookies)`：从 Set-Cookie 值中取 NTESSTUDYSI
  - `parse(body)`：解析 `result`
  - `searchUrl(keyword)`：生成官方搜索页 URL
  - `suggest(keyword)`：先取 Cookie，再 POST RPC
- `app/src/main/java/com/haut/assistant/ui/MoocScreen.kt`：应用内搜索 + 结果列表 + 打开官方页
- `app/src/main/java/com/haut/assistant/ui/MoreScreen.kt`：更多 → 中国大学 MOOC
- 单测：`app/src/test/java/com/haut/assistant/net/api/MoocApiTest.kt`

---

## 五、与其它参考项目的关系

- **GinsMooc**：聚焦课程自动学习与题库，含答题自动化，不属于 HAUT 的「只读公开课程查询」范围；个人页作为学习资料/项目参考链接收录，不将其自动答题能力接入 HAUT。
- **mooc-helper / getMOOCmedia / chaoxing-api**：仅作为公开课程查询与协议字段的调研参考；需要 `mob-token` 的「我的课程」接口不在当前实现中。
- HAUT 不保存学号密码、不模拟学习进度、不提交答案或考试。
