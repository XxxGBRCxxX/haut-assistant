package com.haut.assistant.lib

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图书馆书目检索回包解析（[OpacJson]）的逐字段钉子。
 *
 * 夹具一律照 `_work/lib/` 下的**真回包**抄：字段名、大小写、嵌套形状、二次编码的
 * `holdings` 串都不动，只把几处很长的分面选项列表各留前几项（留下的 code / name /
 * count 都是真值，KDoc 里注明了裁在哪）。自造的三处 —— `tempEmptyHoldings`、
 * `pregAliasJson`、以及只为打派生量分支用的 [bookOf] / [holding] —— 各自的 KDoc 里写明了。
 *
 * 这里**故意不**断言 JSON 键的遍历顺序：JVM 上的 `org.json` 用 HashMap，而手机上
 * Android 自带的用 LinkedHashMap，同一份回包两边顺序不同（[OpacJson] 的类注释②）。
 * 只断实现里显式排过序的地方：[OpacJson.Page] 里那几个 List 的数组顺序、
 * `OpacJson.facets`、`OpacJson.trend` 的键排序，以及 `pairs` 的 BASE_ORDER / DETAIL_ORDER。
 *
 * 曾经有一条用例**按正确期望写、跑起来会红**（`pregCandidates 没有 bibItemCopies 时应当回 null`）：
 * 那是实现的一处真缺陷（`OpacJson.kt` 里那个 `?:` 是死代码，把「没看懂」说成「没有取书点」），
 * **实现已经按那条用例的期望改好了**（见该用例的 KDoc）。以后再有这种「钉住已知缺陷」的用例，
 * 一律**不许**为了让门禁变绿把它改成「配合错误」的期望。
 */
class OpacJsonTest {

    // ------------------------------------------------------------------ 样本

    /**
     * `_work/lib/search_title.json`（`GET /opac/search` 的真回包）逐字抄下来。
     *
     * 只裁了分面里的长列表：`locations` 留前 3 项，`docType` / `subjects` / `dcpFacet` /
     * `pubYearFacet` / `publisher` 各留前 2 项。11 个分面一组不少 —— 真回包里
     * `coreKpi`（收录类型）与 `packages`（数据库）的 `facetFields` 就是空数组，原样留着。
     * 三本书连 `holdings` 那个二次编码的串一起照抄。
     */
    private val searchJson = """
{
  "code": 0,
  "msg": null,
  "data": {
    "tookTime": 52,
    "total": 1884,
    "actualTotal": 2560,
    "offset": 0,
    "limit": 3,
    "dataList": [
      {
        "bibId": "ma6594ecd45572a7dcdc7c39873eb4801",
        "inBooklist": 0,
        "thumb": "",
        "holdingTypes": [
          "print"
        ],
        "author": "同济大学数学科学学院编",
        "callno": [
          "O13/2-83.8;1"
        ],
        "docType": "doc.01",
        "groupId": "e0e3f30c-303c-457f-8ab9-0c5d856741fd",
        "isbn": "978-7-04-058981-8",
        "bibNo": "0001079752",
        "abstract": "本书内容包括函数与极限、导数与微分、微分中值定理与导数的应用、不定积分、定积分及其应用、微分方程, 书末还附有基本初等函数的图形、几种常见的曲线、积分表、部分习题参考答案与提示。",
        "docTypeDesc": "中文图书",
        "title": "高等数学.上册",
        "itemCount": 3,
        "tags": [
          "book"
        ],
        "isOpen": 1,
        "circCount": 3,
        "pub_year": "2023.06",
        "groupItemCount": 1,
        "classno": "O13",
        "publisher": "高等教育出版社",
        "holdings": "[{\"classMethod\":\"clc\",\"callNo\":\"O13/2-83.8;1\",\"inDate\":1721836800000,\"description\":\" \",\"itemUpdatedDate\":1721836800000,\"shelfMark\":null,\"itemsCount\":1,\"barCode\":\"111877940\",\"tempLocation\":\"总馆 - 01 嵩山路流通库\",\"circStatus\":0,\"itemId\":3099809,\"vol\":\" \",\"library\":\"总馆\",\"totalCircTimes\":4,\"itemStatus\":\"41\",\"itemsAvailable\":1,\"location\":\"总馆 - X62 六楼东书库\",\"extenStatus\":0,\"donatorId\":null,\"propNo\":\"111877940\",\"yearCircTimes\":0,\"status\":\"可借\",\"locationName\":\"X62 六楼东书库\",\"locaCode\":\"X62\",\"title\":\"高等数学.上册\"},{\"classMethod\":\"clc\",\"callNo\":\"O13/2-83.8;1\",\"inDate\":1721836800000,\"description\":\" \",\"itemUpdatedDate\":1721836800000,\"shelfMark\":null,\"itemsCount\":1,\"barCode\":\"111877941\",\"tempLocation\":\"总馆 - 01 嵩山路流通库\",\"circStatus\":0,\"itemId\":3099810,\"vol\":\" \",\"library\":\"总馆\",\"totalCircTimes\":11,\"itemStatus\":\"41\",\"itemsAvailable\":1,\"location\":\"总馆 - X62 六楼东书库\",\"extenStatus\":0,\"donatorId\":null,\"propNo\":\"111877941\",\"yearCircTimes\":6,\"status\":\"可借\",\"locationName\":\"X62 六楼东书库\",\"locaCode\":\"X62\",\"title\":\"高等数学.上册\"},{\"classMethod\":\"clc\",\"callNo\":\"O13/2-83.8;1\",\"inDate\":1721836800000,\"description\":\" \",\"itemUpdatedDate\":1721836800000,\"shelfMark\":null,\"itemsCount\":1,\"barCode\":\"111877942\",\"tempLocation\":\"总馆 - XJH 新馆总借还台\",\"circStatus\":0,\"itemId\":3099811,\"vol\":\" \",\"library\":\"总馆\",\"totalCircTimes\":5,\"itemStatus\":\"41\",\"itemsAvailable\":1,\"location\":\"总馆 - X62 六楼东书库\",\"extenStatus\":0,\"donatorId\":null,\"propNo\":\"111877942\",\"yearCircTimes\":1,\"status\":\"可借\",\"locationName\":\"X62 六楼东书库\",\"locaCode\":\"X62\",\"title\":\"高等数学.上册\"}]",
        "eholdings": "[]"
      },
      {
        "bibId": "m30fcde6b7b0f04aa3ca703d4ca8867c5",
        "inBooklist": 0,
        "thumb": "",
        "holdingTypes": [
          "print"
        ],
        "author": "同济大学数学科学学院编",
        "callno": [
          "O13/2-83.8;2"
        ],
        "docType": "doc.01",
        "isbn": "978-7-04-058868-2",
        "bibNo": "0001079753",
        "abstract": "本书分上、下两册出版, 下册包括空间解析几何与向量代数、多元函数微分法及其应用、重积分、曲线积分与曲面积分、无穷级数等内容, 书末还附有部分习题参考答案与提示。",
        "docTypeDesc": "中文图书",
        "title": "高等数学.下册",
        "itemCount": 3,
        "isOpen": 1,
        "circCount": 3,
        "pub_year": "2023.06",
        "classno": "O13",
        "publisher": "高等教育出版社",
        "eholdings": "[]"
      },
      {
        "bibId": "mea4691000c4a10e0db8e6ed11d73d7ba",
        "inBooklist": 0,
        "thumb": "",
        "holdingTypes": [
          "print"
        ],
        "author": "主编张天德, 张卫",
        "callno": [
          "O13/2-553;1"
        ],
        "docType": "doc.01",
        "isbn": "978-7-04-061289-9",
        "bibNo": "0001174585",
        "abstract": "本书与教材一致分为七章，每章内容包括：知识点思维导图、知识要点与考点分析、定理公式助记表、考研大纲要求、常考题型解题思路点窍、进阶提高题、本章习题全解。",
        "docTypeDesc": "中文图书",
        "title": "高等数学:同济·第八版.上册.穿透辅导与习题全解",
        "itemCount": 3,
        "isOpen": 1,
        "circCount": 2,
        "pub_year": "2024",
        "classno": "O13-44",
        "publisher": "高等教育出版社",
        "holdings": "[{\"classMethod\":\"clc\",\"callNo\":\"O13/2-553;1\",\"inDate\":1749139200000,\"description\":\" \",\"itemUpdatedDate\":1750262400000,\"shelfMark\":null,\"itemsCount\":1,\"barCode\":\"112102313\",\"tempLocation\":\"总馆 - XJH 新馆总借还台\",\"circStatus\":0,\"itemId\":2815812,\"vol\":\" \",\"library\":\"总馆\",\"totalCircTimes\":3,\"itemStatus\":\"41\",\"itemsAvailable\":1,\"location\":\"总馆 - X62 六楼东书库\",\"extenStatus\":0,\"donatorId\":null,\"propNo\":\"112102313\",\"yearCircTimes\":0,\"status\":\"可借\",\"locationName\":\"X62 六楼东书库\",\"locaCode\":\"X62\",\"title\":\"高等数学:同济·第八版.上册.穿透辅导与习题全解\"},{\"classMethod\":\"clc\",\"callNo\":\"O13/2-553;1\",\"inDate\":1749139200000,\"description\":\" \",\"itemUpdatedDate\":1750262400000,\"shelfMark\":null,\"itemsCount\":1,\"barCode\":\"112102314\",\"tempLocation\":\"总馆 - 01 嵩山路流通库\",\"circStatus\":0,\"itemId\":2815815,\"vol\":\" \",\"library\":\"总馆\",\"totalCircTimes\":3,\"itemStatus\":\"41\",\"itemsAvailable\":1,\"location\":\"总馆 - X62 六楼东书库\",\"extenStatus\":0,\"donatorId\":null,\"propNo\":\"112102314\",\"yearCircTimes\":1,\"status\":\"可借\",\"locationName\":\"X62 六楼东书库\",\"locaCode\":\"X62\",\"title\":\"高等数学:同济·第八版.上册.穿透辅导与习题全解\"},{\"classMethod\":\"clc\",\"callNo\":\"O13/2-553;1\",\"dueDate\":\"2026-01-17\",\"inDate\":1749139200000,\"description\":\" \",\"itemUpdatedDate\":1750262400000,\"shelfMark\":null,\"itemsCount\":1,\"barCode\":\"112102315\",\"tempLocation\":\"总馆 - X62 六楼东书库\",\"circStatus\":1,\"itemId\":2815818,\"vol\":\" \",\"library\":\"总馆\",\"totalCircTimes\":1,\"itemStatus\":\"41\",\"itemsAvailable\":0,\"location\":\"总馆 - X62 六楼东书库\",\"extenStatus\":0,\"donatorId\":null,\"propNo\":\"112102315\",\"yearCircTimes\":0,\"status\":\"借出\",\"locationName\":\"X62 六楼东书库\",\"locaCode\":\"X62\",\"title\":\"高等数学:同济·第八版.上册.穿透辅导与习题全解\"}]",
        "eholdings": "[]"
      }
    ],
    "facetList": [
      {
        "code": "holdingTypes",
        "name": "馆藏类型",
        "facetFields": [
          {
            "code": "print",
            "name": "纸本资源",
            "count": 2560
          },
          {
            "code": "peri",
            "name": "现刊",
            "count": 1
          }
        ]
      },
      {
        "code": "libs",
        "name": "分馆",
        "facetFields": [
          {
            "code": "00000",
            "name": "总馆",
            "count": 2560
          }
        ]
      },
      {
        "code": "locations",
        "name": "馆藏地",
        "facetFields": [
          {
            "code": "01",
            "name": "01 嵩山路流通库",
            "count": 458
          },
          {
            "code": "02",
            "name": "02 嵩山路一层（北）",
            "count": 1
          },
          {
            "code": "03",
            "name": "02 嵩山路一层（南）",
            "count": 12
          }
        ]
      },
      {
        "code": "docType",
        "name": "文献类型",
        "facetFields": [
          {
            "code": "doc.01",
            "name": "中文图书",
            "count": 2553
          },
          {
            "code": "doc.02",
            "name": "西文图书",
            "count": 5
          }
        ]
      },
      {
        "code": "subjects",
        "name": "主题",
        "facetFields": [
          {
            "code": "高等数学",
            "name": "高等数学",
            "count": 1767
          },
          {
            "code": "高等学校",
            "name": "高等学校",
            "count": 1236
          }
        ]
      },
      {
        "code": "dcpFacet",
        "name": "学科",
        "facetFields": [
          {
            "code": "07",
            "name": "理学",
            "count": 2364
          },
          {
            "code": "10",
            "name": "医学",
            "count": 11
          }
        ]
      },
      {
        "code": "coreKpi",
        "name": "收录类型",
        "facetFields": []
      },
      {
        "code": "language",
        "name": "语种",
        "facetFields": [
          {
            "code": "chi",
            "name": "中文",
            "count": 2552
          },
          {
            "code": "eng",
            "name": "英语",
            "count": 8
          }
        ]
      },
      {
        "code": "packages",
        "name": "数据库",
        "facetFields": []
      },
      {
        "code": "pubYearFacet",
        "name": "出版年",
        "facetFields": [
          {
            "code": "2025",
            "name": "2025",
            "count": 7
          },
          {
            "code": "2024",
            "name": "2024",
            "count": 68
          }
        ]
      },
      {
        "code": "publisher",
        "name": "出版社",
        "facetFields": [
          {
            "code": "高等教育出版社",
            "name": "高等教育出版社",
            "count": 369
          },
          {
            "code": "科学出版社",
            "name": "科学出版社",
            "count": 262
          }
        ]
      }
    ],
    "extraInfo": null
  }
}
"""

    /**
     * `_work/lib/detail2/infos_true.json`（书目详情）逐字抄下来。
     *
     * 注意 `baseInfo.map` 里的 `callno` / `tags` / `barCodes` 都是**数组**，
     * 而 [com.haut.assistant.net.api.ZfJson.str] 对数组一律回空串 —— 所以
     * [OpacJson.Detail.base] 里不会出现索书号与标签（报告里单列了这一条，这里不替它写期望）。
     */
    private val infosJson = """
{
  "code": 0,
  "msg": null,
  "data": {
    "map": {
      "baseInfo": {
        "map": {
          "pubYear": "2023.06",
          "author": "同济大学数学科学学院编",
          "callno": [
            "O13/2-83.8;1"
          ],
          "docType": "doc.01",
          "isbn": "978-7-04-058981-8",
          "publisher": "高等教育出版社",
          "title": "高等数学.上册",
          "tags": [
            "book"
          ],
          "barCodes": [
            "111877940",
            "111877941",
            "111877942"
          ]
        },
        "empty": false
      },
      "detailInfo": {
        "map": {
          "题名/责任者": "高等数学.上册/同济大学数学科学学院编",
          "版本说明": "第8版",
          "出版发行项": "北京:<a style='color:#006fcc' href='{meta}/#/search?query=publisher,*,%E9%AB%98%E7%AD%89%E6%95%99%E8%82%B2%E5%87%BA%E7%89%88%E7%A4%BE'>高等教育出版社</a>,2023.06",
          "ISBN及定价": "978-7-04-058981-8/CNY56.80",
          "载体形态项": "423页:图",
          "团体责任者": "同济大学 数学科学学院 编",
          "学科主题": "<a style='color:#006fcc' href='{meta}/#/search?query=subjects,*,%E9%AB%98%E7%AD%89%E6%95%B0%E5%AD%A6'>高等数学</a>-教材-<a style='color:#006fcc' href='{meta}/#/search?query=subjects,*,%E9%AB%98%E7%AD%89%E6%95%99%E8%82%B2'>高等教育</a>",
          "中图法分类号": "O13",
          "提要文摘附注": "本书内容包括函数与极限、导数与微分、微分中值定理与导数的应用、不定积分、定积分及其应用、微分方程, 书末还附有基本初等函数的图形、几种常见的曲线、积分表、部分习题参考答案与提示。",
          "使用对象附注": "“十二五”普通高等教育本科国家级规划教材 2008年度普通高等教育精品教材"
        },
        "empty": false
      },
      "extraInfo": {
        "map": {
          "score": 0,
          "_clickCount": 74,
          "isElectric": false,
          "collected": false
        },
        "empty": false
      }
    },
    "empty": false
  }
}
"""

    /** `_work/lib/detail2/trend.json`：近 12 个月的借阅趋势，键是 `2025-11` 这种月。 */
    private val trendJson = """
{"code":0,"msg":null,"data":{"2025-11":0,"2025-12":2,"2026-01":1,"2026-02":1,"2026-03":0,"2026-04":1,"2026-05":0,"2026-06":1,"2026-07":2,"2026-08":1,"2026-09":0,"2026-10":0}}
"""

    /**
     * `_work/lib/detail2/qr.json`：`/qr` 回的是**纯文本**（不是图片、不是 JSON），
     * 文本就装在那个叫 `data` 的字符串里。
     */
    private val qrJson = """
{"code":0,"msg":null,"data":"题名: 高等数学.上册\n责任者: 同济大学数学科学学院编\n馆藏信息(索书号/馆藏地/在馆/可用): \nO13/2-83.8;1 总馆 - X62 六楼东书库 3/3\n"}
"""

    /** `_work/lib/detail2/suggest.json`：检索词建议，`data` 就是一串字符串。 */
    private val suggestJson = """
{"code":0,"msg":null,"data":["数学分析习题全解指南","数学分析第四版下册同步辅导及习题全解","数学建模与数学实验","数学分析","数学分析中的典型问题与方法","数学分析第四版上册同步辅导及习题全解","数学建模算法与应用"]}
"""

    /**
     * **自造**的 `holdings` 串（字段名照 `_work/lib/detail2/holdings_stat.json`）：
     * 真回包里每一条馆藏的 `tempLocation` 都写着了，而
     * [OpacJson.Holding.where] 的「临时馆藏地空着就退回永久馆藏地」这条得自己造。
     * 第二条的 `status` 空着、`itemsAvailable` 是 2 —— 用来打
     * [OpacJson.Holding.canBorrow] 的另一半（靠可借册数判）。
     */
    private val tempEmptyHoldings = """[{"callNo":"O13/2-553;1","barCode":"112102315","locaCode":"X62","library":"总馆","location":"总馆 - X62 六楼东书库","tempLocation":"","status":"借出","itemsAvailable":0,"itemsCount":1,"totalCircTimes":1,"vol":"v.1"},{"callNo":"O13/2-553;1","barCode":"112102316","locaCode":"X62","library":"总馆","location":"总馆 - 66 图书装订库","tempLocation":"","status":"","itemsAvailable":2,"itemsCount":2,"totalCircTimes":0,"vol":""}]"""

    /**
     * **自造**：`bibItemCopies[].items[]` 的两行，第二行 `locaCode` 是空串。
     * 字段名照 [OpacJson.pregCandidates] 的 KDoc（这条接口要登录才调得动，
     * 匿名一律 401，所以 `_work/lib/` 里没有真回包）。
     */
    private val pregJson = """{"data":{"bibItemCopies":[{"callNo":"O13/2","items":[{"locaCode":"X62","availableCopies":3,"availableVolume":3},{"locaCode":""}]}]}}"""

    /**
     * **自造**：取书点别名的回退顺序 —— `serviceLocaCode` → `takeServiceLocaCode` →
     * `locaValue` → `requestLocaCode` 取第一个非空的，都没有才退回 `locaCode`。
     * 组里的 `callno` 故意用小写（实现两个键都试），最后一项用 `locationCode` 当别名。
     */
    private val pregAliasJson = """
{"code":0,"data":{"bibItemCopies":[{"callno":"O13/9","items":[
{"locaCode":"X62","serviceLocaCode":"S1","takeServiceLocaCode":"S2","locaValue":"S3","requestLocaCode":"S4","locaCodeDesc":"三楼东","availableCopies":2},
{"locaCode":"X62","takeServiceLocaCode":"S2","locaValue":"S3","requestLocaCode":"S4"},
{"locaCode":"X62","locaValue":"S3","requestLocaCode":"S4"},
{"locaCode":"X62","requestLocaCode":"S4"},
{"locaCode":"X62"},
{"locationCode":"X70","itemsAvailable":5}
]}]}}
"""

    /**
     * 用户 2026-10-16 早上真机截图里那一页的**开头一段**，逐字抄下来（一个字符都没改）。
     *
     * 服务器这次回的既不是 JSON、也不是登录页，而是图书馆前端的**网页外壳**：
     * `serviceWorker` 注册 + 打包出来的入口脚本。它以前被「整页里有 login 字样」的松判据
     * 误判成登录页，界面对用户说了句错话「图书馆那边的登录过期了」—— 这一份夹具就是那条教训的锚。
     */
    private val userShellHead =
        "<html><head><script type=\"text/javascript\"> if ('serviceWorker' in navigator) { window.addEventListener('load', function"

    /**
     * 一页完整的网页外壳：**以 [userShellHead] 逐字开头**，后面按同一页的形状补上续写
     * （`serviceWorker.register`、打包产物的入口脚本、`<div id="app">` 挂载点、
     * 以及一段带 `cas/login` 的登录跳转）。
     *
     * 补这一份是为了把外壳这条路上的三件事一起钉住：① [OpacJson.looksLikeHtmlShell] 认它；
     * ② 它里面有 `login` 字样、也**不许**被判成登录页（[OpacJson.looksLikeLoginPage]）；
     * ③ [OpacJson.htmlShellText] / [OpacJson.siteHint] 贴出来的东西。
     * 整页里**一个冒号都没有**（`https://` 与端口那种带冒号的地址另外单独造夹具）——
     * 这样「说明句里不许出现冒号」那条断言查的就是整句话。
     */
    private val htmlShell = userShellHead +
        ") { navigator.serviceWorker.register('/sw.js') }) } </script>" +
        "<script type=\"module\" crossorigin src=\"/assets/index-8f2a1.js\"></script>" +
        "<title>汇文 OPAC</title></head><body><div id=\"app\"></div>" +
        "<script>window.__opacBoot=1;window.location='/meta-local/opac/cas/login'</script></body></html>"

    /**
     * 一页**真的**统一身份认证登录页（CAS 登录表单的形状：密码输入框 + `execution` 隐藏字段）。
     *
     * 它必须被判成登录页、**不许**被判成网页外壳 —— 这两支的话必须不一样，
     * 因为一支要带用户去重新登录、另一支要带他换网络（见 [OpacJson.htmlShellText] 的 KDoc）。
     */
    private val casPage = "<html><head><title>统一身份认证</title></head><body>" +
        "<form id=\"fm1\" method=\"post\" action=\"/cas/login\">" +
        "<input id=\"username\" name=\"username\" type=\"text\">" +
        "<input id=\"password\" name=\"password\" type=\"password\">" +
        "<input type=\"hidden\" name=\"execution\" value=\"e1s1\">" +
        "<input type=\"submit\" value=\"登录\"></form></body></html>"

    // ------------------------------------------------------------------ 造样本

    /**
     * 只为打 [OpacJson.Book] 派生量分支的一条馆藏；默认值抄自 `_work/lib/search_title.json`
     * 第一本的第一条（`vol` 那段真值是「一个空格」，这里默认给空串，需要真空格时自己传）。
     */
    private fun holding(
        callNo: String = "O13/2-83.8;1",
        barCode: String = "111877940",
        locaCode: String = "X62",
        library: String = "总馆",
        location: String = "总馆 - X62 六楼东书库",
        tempLocation: String = "总馆 - 01 嵩山路流通库",
        status: String = "可借",
        itemsAvailable: Int = 1,
        itemsCount: Int = 1,
        totalCircTimes: Int = 4,
        vol: String = ""
    ) = OpacJson.Holding(
        callNo = callNo,
        barCode = barCode,
        locaCode = locaCode,
        library = library,
        location = location,
        tempLocation = tempLocation,
        status = status,
        itemsAvailable = itemsAvailable,
        itemsCount = itemsCount,
        totalCircTimes = totalCircTimes,
        vol = vol
    )

    /** 只为打派生量分支的一本书；字段值抄自真回包，需要哪一项不同就传哪一项。 */
    private fun bookOf(
        holdings: List<OpacJson.Holding>,
        holdingTypes: List<String> = listOf("print"),
        callnos: List<String> = listOf("O13/2-83.8;1")
    ) = OpacJson.Book(
        bibId = "ma6594ecd45572a7dcdc7c39873eb4801",
        title = "高等数学.上册",
        author = "同济大学数学科学学院编",
        publisher = "高等教育出版社",
        year = "2023.06",
        isbn = "978-7-04-058981-8",
        classno = "O13",
        callnos = callnos,
        abstractText = "",
        docType = "中文图书",
        itemCount = 1,
        circCount = 0,
        thumb = "",
        holdingTypes = holdingTypes,
        holdings = holdings
    )

    // ------------------------------------------------------------------ 检索一页

    @Test
    fun `真检索回包给出总条数与书目条数`() {
        val p = OpacJson.page(searchJson)!!
        assertEquals(1884, p.total)
        assertEquals(2560, p.actualTotal)
        assertEquals(3, p.books.size)
        assertEquals("高等数学.上册", p.books[0].title)
        assertEquals("高等数学.下册", p.books[1].title)
        assertEquals("高等数学:同济·第八版.上册.穿透辅导与习题全解", p.books[2].title)
    }

    @Test
    fun `一条 Book 的字段照真回包的键名读`() {
        val b = OpacJson.page(searchJson)!!.books[0]
        assertEquals("ma6594ecd45572a7dcdc7c39873eb4801", b.bibId)
        assertEquals("同济大学数学科学学院编", b.author)
        assertEquals("高等教育出版社", b.publisher)
        assertEquals("2023.06", b.year)
        assertEquals("978-7-04-058981-8", b.isbn)
        assertEquals("O13", b.classno)
        assertEquals("中文图书", b.docType)
        assertEquals(3, b.itemCount)
        assertEquals(3, b.circCount)
        // 封面图地址实测是空串（图书馆那张图要登录后才给），界面得能没有封面
        assertEquals("", b.thumb)
        assertEquals(listOf("print"), b.holdingTypes)
        assertEquals(listOf("O13/2-83.8;1"), b.callnos)
        assertTrue(b.abstractText.startsWith("本书内容包括函数与极限"))
        assertFalse(b.abstractText.contains("<"))
        // 第二本只挑两个跟第一本不同的字段，证明三本都解出来了
        val b2 = OpacJson.page(searchJson)!!.books[1]
        assertEquals("978-7-04-058868-2", b2.isbn)
        assertEquals("O13/2-83.8;2", b2.callnoText)
    }

    // ------------------------------------------------------------------ holdings

    @Test
    fun `holdings 是二次编码的 JSON 串，要再解一层`() {
        val hs = OpacJson.page(searchJson)!!.books[0].holdings
        assertEquals(3, hs.size)
        val h = hs[0]
        assertEquals("O13/2-83.8;1", h.callNo)
        assertEquals("111877940", h.barCode)
        assertEquals("X62", h.locaCode)
        assertEquals("总馆", h.library)
        assertEquals("总馆 - X62 六楼东书库", h.location)
        assertEquals("总馆 - 01 嵩山路流通库", h.tempLocation)
        assertEquals("可借", h.status)
        assertEquals(1, h.itemsAvailable)
        assertEquals(1, h.itemsCount)
        assertEquals(4, h.totalCircTimes)
        // 真回包里 vol 是「一个空格」，ZfJson.str 把纯空白当没读到 ⇒ 空串
        assertEquals("", h.vol)
        assertTrue(h.canBorrow)
        assertEquals("总馆 - 01 嵩山路流通库", h.where)
        assertEquals("111877941", hs[1].barCode)
        assertEquals(11, hs[1].totalCircTimes)
        assertEquals("总馆 - XJH 新馆总借还台", hs[2].tempLocation)
        assertEquals(5, hs[2].totalCircTimes)
    }

    @Test
    fun `临时馆藏地为空时 where 退回永久馆藏地`() {
        val hs = OpacJson.holdings(tempEmptyHoldings)
        assertEquals(2, hs.size)
        assertEquals("", hs[0].tempLocation)
        assertEquals("总馆 - X62 六楼东书库", hs[0].where)
        assertFalse(hs[0].canBorrow)
        assertEquals(0, hs[0].itemsAvailable)
        // vol 写了值就照读（真回包里那个空格才算没写）
        assertEquals("v.1", hs[0].vol)
        // 状态没写、可借册数大于 0：按可借册数算可借
        assertEquals("", hs[1].status)
        assertEquals(2, hs[1].itemsAvailable)
        assertTrue(hs[1].canBorrow)
        assertEquals("总馆 - 66 图书装订库", hs[1].where)
    }

    @Test
    fun `holdings 空串、空数组、坏 JSON 都回空表`() {
        // 实现 KDoc 明说这是有意的：真没馆藏与「图书馆没给」在这一层不区分
        assertTrue(OpacJson.holdings("").isEmpty())
        assertTrue(OpacJson.holdings("   ").isEmpty())
        assertTrue(OpacJson.holdings("[]").isEmpty())
        assertTrue(OpacJson.holdings("图书馆今天没给馆藏").isEmpty())
        // 是对象不是数组，也一样回空表
        assertTrue(OpacJson.holdings("""{"callNo":"O13/2"}""").isEmpty())
    }

    // ------------------------------------------------------------------ Book 派生量

    @Test
    fun `Book 的派生量索书号与纸本标记`() {
        val b = OpacJson.page(searchJson)!!.books[2]
        assertEquals("O13/2-553;1", b.callnoText)
        assertTrue(b.hasPrint)
        // 一本书有几个索书号时用「 / 」连（自造：真样本里每本只有一个）
        val two = bookOf(holdings = emptyList(), callnos = listOf("O13/2-83.8;1", "O13/2-553;1"))
        assertEquals("O13/2-83.8;1 / O13/2-553;1", two.callnoText)
        assertEquals("", bookOf(holdings = emptyList(), callnos = emptyList()).callnoText)
    }

    @Test
    fun `hasPrint 只看纸本标记与真拿到的馆藏`() {
        assertTrue(bookOf(holdings = emptyList(), holdingTypes = listOf("print")).hasPrint)
        assertTrue(bookOf(holdings = listOf(holding()), holdingTypes = listOf("peri")).hasPrint)
        assertFalse(bookOf(holdings = emptyList(), holdingTypes = listOf("elec")).hasPrint)
        assertFalse(bookOf(holdings = emptyList(), holdingTypes = emptyList()).hasPrint)
    }

    @Test
    fun `borrowable 只留可借的那几条`() {
        val mixed = OpacJson.page(searchJson)!!.books[2]
        assertEquals(3, mixed.holdings.size)
        assertEquals(2, mixed.borrowable.size)
        assertEquals(listOf("112102313", "112102314"), mixed.borrowable.map { it.barCode })
        assertEquals("借出", mixed.holdings[2].status)
        assertFalse(mixed.holdings[2].canBorrow)
        // 真回包里第一本三条全可借
        assertEquals(3, OpacJson.page(searchJson)!!.books[0].borrowable.size)
    }

    @Test
    fun `locationText 优先说能借的那一处`() {
        // 第一本三条都写着「总馆 - 01 嵩山路流通库」
        assertEquals("总馆 - 01 嵩山路流通库 · 可借", OpacJson.page(searchJson)!!.books[0].locationText)
        // 第三本第一处是「总馆 - XJH 新馆总借还台」（另外两处一处流通库、一处已借出）
        assertEquals("总馆 - XJH 新馆总借还台 · 可借", OpacJson.page(searchJson)!!.books[2].locationText)
        // 一条能借的都没有：说第一处，并带上它自己的状态原文
        val none = bookOf(
            holdings = listOf(holding(status = "借出", itemsAvailable = 0, tempLocation = "总馆 - X62 六楼东书库"))
        )
        assertEquals("总馆 - X62 六楼东书库 · 借出", none.locationText)
        // 状态也没写：说「状态未知」，不猜
        val blank = bookOf(
            holdings = listOf(holding(status = "", itemsAvailable = 0, tempLocation = "总馆 - X62 六楼东书库"))
        )
        assertEquals("总馆 - X62 六楼东书库 · 状态未知", blank.locationText)
        // 馆藏地也空着：说「馆藏地没写」
        val nowhere = bookOf(holdings = listOf(holding(tempLocation = "", location = "")))
        assertEquals("馆藏地没写 · 可借", nowhere.locationText)
        // 一条馆藏都没有：回空串，让界面自己说「图书馆没给这本的纸本馆藏」
        assertEquals("", bookOf(holdings = emptyList()).locationText)
    }

    // ------------------------------------------------------------------ 分面

    @Test
    fun `facets 里 11 组，空的两组不占位后是 9 组`() {
        val f = OpacJson.page(searchJson)!!.facets
        assertEquals(9, f.size)
        assertEquals(
            listOf(
                "holdingTypes", "libs", "locations", "docType", "subjects",
                "dcpFacet", "language", "pubYearFacet", "publisher"
            ),
            f.map { it.code }
        )
    }

    @Test
    fun `facets 每组带名字与选项计数`() {
        val f = OpacJson.page(searchJson)!!.facets
        val types = f[0]
        assertEquals("holdingTypes", types.code)
        assertEquals("馆藏类型", types.name)
        assertEquals(listOf("print", "peri"), types.items.map { it.code })
        assertEquals(listOf("纸本资源", "现刊"), types.items.map { it.name })
        assertEquals(listOf(2560, 1), types.items.map { it.count })
        val places = f[2]
        assertEquals("locations", places.code)
        assertEquals("馆藏地", places.name)
        assertEquals("01", places.items[0].code)
        assertEquals("01 嵩山路流通库", places.items[0].name)
        assertEquals(458, places.items[0].count)
    }

    // ------------------------------------------------------------------ 借阅趋势

    @Test
    fun `trend 是按月排序的键值对`() {
        val t = OpacJson.trend(trendJson)!!
        assertEquals(12, t.size)
        assertEquals(
            listOf(
                "2025-11", "2025-12", "2026-01", "2026-02", "2026-03", "2026-04",
                "2026-05", "2026-06", "2026-07", "2026-08", "2026-09", "2026-10"
            ),
            t.map { it.first }
        )
        assertEquals(0, t.first().second)
        assertEquals(2, t[1].second)
        assertEquals(2, t.first { it.first == "2026-07" }.second)
        assertEquals(0, t.last().second)
        assertEquals(9, t.sumOf { it.second })
    }

    @Test
    fun `trend 认不出回 null，data 是空对象才回空表`() {
        assertNull(OpacJson.trend("图书馆今天不开门"))
        assertNull(OpacJson.trend(""))
        assertNull(OpacJson.trend("""{"code":0,"msg":null}"""))
        assertTrue(OpacJson.trend("""{"code":0,"msg":null,"data":{}}""")!!.isEmpty())
    }

    // ------------------------------------------------------------------ 书目详情

    @Test
    fun `detail 的基本信息是标量栏目`() {
        val d = OpacJson.detail(infosJson)!!
        assertTrue(d.base.isNotEmpty())
        val base = d.base.toMap()
        assertEquals("高等数学.上册", base["title"])
        assertEquals("同济大学数学科学学院编", base["author"])
        assertEquals("高等教育出版社", base["publisher"])
        assertEquals("2023.06", base["pubYear"])
        assertEquals("978-7-04-058981-8", base["isbn"])
        assertEquals("doc.01", base["docType"])
        // 顺序由 BASE_ORDER 定，回包自己的键序不能信
        assertEquals("title", d.base[0].first)
        assertEquals("author", d.base[1].first)
    }

    @Test
    fun `detail 的编目详情按中文栏目名与给定顺序排`() {
        val d = OpacJson.detail(infosJson)!!
        assertEquals(10, d.detail.size)
        assertEquals(
            listOf(
                "题名/责任者", "版本说明", "出版发行项", "ISBN及定价", "载体形态项",
                "团体责任者", "学科主题", "中图法分类号", "提要文摘附注", "使用对象附注"
            ),
            d.detail.map { it.first }
        )
        val m = d.detail.toMap()
        assertEquals("高等数学.上册/同济大学数学科学学院编", m["题名/责任者"])
        assertEquals("第8版", m["版本说明"])
        assertEquals("978-7-04-058981-8/CNY56.80", m["ISBN及定价"])
        assertEquals("423页:图", m["载体形态项"])
        assertEquals("同济大学 数学科学学院 编", m["团体责任者"])
        assertEquals("O13", m["中图法分类号"])
        assertTrue(m["提要文摘附注"]!!.startsWith("本书内容包括函数与极限"))
        assertTrue(m["使用对象附注"]!!.startsWith("“十二五”普通高等教育本科国家级规划教材"))
        // 带 HTML 的栏目在这里已经是纯文本了（pairs 里过了一遍 plain）
        assertEquals("北京:高等教育出版社,2023.06", m["出版发行项"])
        assertEquals("高等数学-教材-高等教育", m["学科主题"])
    }

    @Test
    fun `plain 把栏目里的 HTML 标签剥成纯文本`() {
        // 下面两串逐字抄自 infosJson 的 detailInfo.map
        val subject = """<a style='color:#006fcc' href='{meta}/#/search?query=subjects,*,%E9%AB%98%E7%AD%89%E6%95%B0%E5%AD%A6'>高等数学</a>-教材-<a style='color:#006fcc' href='{meta}/#/search?query=subjects,*,%E9%AB%98%E7%AD%89%E6%95%99%E8%82%B2'>高等教育</a>"""
        assertEquals("高等数学-教材-高等教育", OpacJson.plain(subject))
        val pub = """北京:<a style='color:#006fcc' href='{meta}/#/search?query=publisher,*,%E9%AB%98%E7%AD%89%E6%95%99%E8%82%B2%E5%87%BA%E7%89%88%E7%A4%BE'>高等教育出版社</a>,2023.06"""
        assertEquals("北京:高等教育出版社,2023.06", OpacJson.plain(pub))
        assertFalse(OpacJson.plain(pub).contains("<"))
        assertFalse(OpacJson.plain(subject).contains("href"))
        // 带标签的串里，实体也会被还原
        assertEquals("A&B", OpacJson.plain("""<b>A&amp;B</b>"""))
        // 整串空白只剩空串
        assertEquals("", OpacJson.plain("   "))
    }

    @Test
    fun `detail 的借阅次数、电子版与收藏标记`() {
        val d = OpacJson.detail(infosJson)!!
        assertEquals("0", d.score)
        assertEquals(74, d.clickCount)
        assertFalse(d.isElectric)
        assertFalse(d.collected)
        // 这两个也可能是字符串 "1" / "true"（自造，只为打这两个分支）
        val on = OpacJson.detail(
            """{"code":0,"data":{"map":{"baseInfo":{"map":{"title":"甲"}},"extraInfo":{"map":{"score":"4.5","clickCount":3,"isElectric":"true","collected":"1"}}}}}"""
        )!!
        assertEquals("4.5", on.score)
        assertEquals(3, on.clickCount)
        assertTrue(on.isElectric)
        assertTrue(on.collected)
    }

    @Test
    fun `detail 认不出回 null，不冒充空详情`() {
        assertNull(OpacJson.detail("图书馆今天不开门"))
        assertNull(OpacJson.detail(""))
        assertNull(OpacJson.detail("""{"code":0,"msg":null}"""))
        // 只有 extraInfo、连基本信息与编目详情都没有：认不出，不回一个空详情
        assertNull(
            OpacJson.detail("""{"code":0,"data":{"map":{"extraInfo":{"map":{"score":"1"}}}}}""")
        )
    }

    // ------------------------------------------------------------------ 二维码文本

    @Test
    fun `qrText 拿到的是纯文本不是图片也不是 JSON`() {
        val t = OpacJson.qrText(qrJson)
        assertEquals(
            "题名: 高等数学.上册\n责任者: 同济大学数学科学学院编\n馆藏信息(索书号/馆藏地/在馆/可用): \nO13/2-83.8;1 总馆 - X62 六楼东书库 3/3",
            t
        )
        assertFalse(t.startsWith("{"))
        assertFalse(t.contains("http"))
        assertFalse(t.contains("base64"))
        assertFalse(t.contains("image"))
    }

    @Test
    fun `qrText 认不出回空串，由调用方判空`() {
        // 签名回的是 String，认不出只能回空串；OpacApi.kt 那边用 .ifBlank { null } 再变成「没拿到」
        assertEquals("", OpacJson.qrText("图书馆今天不开门"))
        assertEquals("", OpacJson.qrText(""))
    }

    // ------------------------------------------------------------------ 委托取书点

    @Test
    fun `pregCandidates 丢掉没有馆藏地代码的行`() {
        val cs = OpacJson.pregCandidates(pregJson)!!
        // 夹具里两行，第二行 locaCode 是空串 ⇒ 整行丢掉，只剩一行
        assertEquals(1, cs.size)
        val c = cs[0]
        assertEquals("O13/2", c.callNo)
        assertEquals("X62", c.locaCode)
        // 没有任何取书点别名时，serviceLocaCode 退回 locaCode
        assertEquals("X62", c.serviceLocaCode)
        assertEquals("", c.place)
        assertEquals(3, c.available)
        assertTrue(cs.none { it.locaCode.isBlank() })
    }

    @Test
    fun `pregCandidates 的取书点按别名顺序回退`() {
        val cs = OpacJson.pregCandidates(pregAliasJson)!!
        assertEquals(6, cs.size)
        // serviceLocaCode → takeServiceLocaCode → locaValue → requestLocaCode → locaCode
        assertEquals(listOf("S1", "S2", "S3", "S4", "X62", "X70"), cs.map { it.serviceLocaCode })
        assertEquals(listOf("X62", "X62", "X62", "X62", "X62", "X70"), cs.map { it.locaCode })
        assertEquals("三楼东", cs[0].place)
        assertEquals(2, cs[0].available)
        assertEquals(5, cs[5].available)
        // 组里的 callno 是小写的，一样认
        assertEquals("O13/9", cs[0].callNo)
        assertTrue(cs.all { it.callNo == "O13/9" })
    }

    /**
     * `canRequest` 0 = 图书馆说这一册**现在不能**委托，非 0（或没有这个键）= 能。
     *
     * 真样本（2026-10-15，真账号，`POST /meta-local/opac/requests/item_copies` 回 HTTP 200）：
     * `{"code":0,"data":{"bibItemCopies":[{"callNo":"O13/2-83.8;1","items":[
     * {"locaCode":"X62","canRequest":0,"remark":"META-403254: 系统未开通预约服务",...}]}]}}`
     * —— 图书馆前端脚本逐字写着 `0 === o.canRequest ? 不可请求 : 可请求`。
     */
    @Test
    fun `pregCandidates 读出图书馆说的能不能委托`() {
        val cs = OpacJson.pregCandidates(
            """{"code":0,"data":{"bibItemCopies":[{"callNo":"O13/2","items":[
            {"locaCode":"X62","canRequest":0,"remark":"META-403254: 系统未开通预约服务","availableCopies":3},
            {"locaCode":"X70","canRequest":1},
            {"locaCode":"X80"}]}]}}"""
        )!!
        assertEquals(3, cs.size)
        assertFalse("canRequest=0 就是不能委托", cs[0].canRequest)
        assertEquals("原因要原样留着（给界面照实说）", "META-403254: 系统未开通预约服务", cs[0].remark)
        assertTrue("canRequest=1 是能委托", cs[1].canRequest)
        assertEquals("能委托时没有 remark", "", cs[1].remark)
        // 没有这个键时**当能委托**：能不能最终是服务器说了算，不能拿「回包里没这个键」当不能
        assertTrue("没有 canRequest 键时不许替图书馆说不能", cs[2].canRequest)
    }

    /**
     * 「没看懂」与「图书馆说没有」必须分开。
     *
     * 早先实现写的是 `val groups = ZfJson.rows(data.optJSONArray("bibItemCopies")) ?: return null`，
     * 而 [com.haut.assistant.net.api.ZfJson.rows]（`ZfJson.kt:96`）的返回类型是**非空**的
     * `List<JSONObject>` —— 数组本身是 null 时它自己就回 `emptyList()`，那个 `?:` 永远走不到
     * ⇒ 回包里根本没有 `bibItemCopies` 这个键时回的是**空表**，与 KDoc（「认不出回 null」）
     * 以及调用方 `OpacApi.kt:111-112` 都对不上，「我们没看懂」被说成「没有取书点」。
     * **实现已按本用例的期望改成先看键在不在**（`val arr = data.optJSONArray("bibItemCopies") ?: return null`）。
     */
    @Test
    fun `pregCandidates 没有 bibItemCopies 时应当回 null 而不是空表`() {
        assertTrue(OpacJson.pregCandidates("""{"data":{"bibItemCopies":[]}}""")!!.isEmpty())
        assertNull(OpacJson.pregCandidates("""{"data":{}}"""))
        assertNull(OpacJson.pregCandidates("""{"code":0,"msg":null}"""))
    }

    @Test
    fun `pregCandidates 对不是 JSON 的文本回 null`() {
        assertNull(OpacJson.pregCandidates("图书馆今天不开门"))
        assertNull(OpacJson.pregCandidates(""))
        // 顶层是数组不是对象，也认不出
        assertNull(OpacJson.pregCandidates("""[{"callNo":"O13/2"}]"""))
    }

    // ------------------------------------------------------------------ 认不出就回 null

    @Test
    fun `page 认不出回 null，认得但空才回空页`() {
        assertNull(OpacJson.page("图书馆今天不开门"))
        assertNull(OpacJson.page(""))
        assertNull(OpacJson.page("""{"code":1,"msg":"登录状态已过期"}"""))
        assertNull(OpacJson.page("""{"code":0,"msg":null}"""))
        assertNull(OpacJson.page("""{"code":0,"data":{}}"""))
        assertNull(OpacJson.page("""{"code":0,"data":{"dataList":{}}}"""))
        // 「图书馆说没有」与「我们没看懂」必须分开：这一条回的是空页，不是 null
        val empty = OpacJson.page("""{"code":0,"data":{"total":0,"actualTotal":0,"dataList":[],"facetList":[]}}""")
        assertEquals(0, empty!!.total)
        assertEquals(0, empty.actualTotal)
        assertTrue(empty.books.isEmpty())
        assertTrue(empty.facets.isEmpty())
    }

    @Test
    fun `一条都没搜到时 dataList 是 null，要当空结果而不是看不懂`() {
        // 真回包（`_work/lib/edge_probe.js` 拿「zzzqqqxxx」打出来的）：total=0 时
        // `dataList` 是 **JSON null**，不是 `[]`；`facetList` 照旧是 11 组。
        // 用户报的「检索书目报错」就是这里：以前实现把「图书馆说没有」说成了
        // 「图书馆回的格式看不懂（可能改版了）」。
        val real = """{"code":0,"msg":null,"data":{"tookTime":3,"total":0,"actualTotal":0,""" +
            """"offset":0,"limit":20,"dataList":null,""" +
            """"facetList":[{"code":"holdingTypes","name":"馆藏类型","facetFields":[{"code":"bk","name":"纸本图书","count":0}]}],"extraInfo":{}}}"""
        val p = OpacJson.page(real)
        assertNotNull("真回包里的空结果被当成「格式看不懂」了", p)
        assertEquals(0, p!!.total)
        assertEquals(0, p.actualTotal)
        assertTrue(p.books.isEmpty())
        assertEquals(1, p.facets.size)
        // 既不是数组、也不是显式 null（键压根没有 / 给的是对象）→ 仍然算「没看懂」
        assertNull(OpacJson.page("""{"code":0,"data":{"total":0}}"""))
        assertNull(OpacJson.page("""{"code":0,"data":{"dataList":{}}}"""))
    }

    @Test
    fun `这批书都没有封面时 data 是 null，要回空表而不是看不懂`() {
        // 真回包（2026-10-15 实测，40 本里 12 本是这样）：这些书一本都没封面时
        // `data` 是 JSON null。
        val nothing = OpacJson.covers("""{"code":0,"msg":null,"data":null}""", listOf("m1", "m2"))
        assertNotNull("真回包里的「没有封面」被当成「格式看不懂」了", nothing)
        assertTrue(nothing!!.isEmpty())
        // 有封面时照旧能读出来（协议相对地址补 https）
        val one = OpacJson.covers(
            """{"code":0,"msg":null,"data":{"m1":[{"_id":"9787","imageUrl":"//img3m3.ddimg.cn/71/32/1_w_3.jpg"}]}}""",
            listOf("m1")
        )
        assertEquals("https://img3m3.ddimg.cn/71/32/1_w_3.jpg", one!!["m1"])
        // 键压根没有 / code 不是 0 → 认不出，不能冒充「没有封面」
        assertNull(OpacJson.covers("""{"code":0,"msg":null}""", listOf("m1")))
        assertNull(OpacJson.covers("""{"code":500,"msg":"服务异常"}""", listOf("m1")))
    }

    @Test
    fun `suggest 读出真回包里的七个检索词`() {
        val s = OpacJson.suggest(suggestJson)
        assertEquals(7, s.size)
        assertEquals("数学分析习题全解指南", s[0])
        assertEquals("数学分析第四版下册同步辅导及习题全解", s[1])
        assertEquals("数学建模算法与应用", s[6])
    }

    // ------------------------------------------------------------------ 认不出时说清是哪一种

    @Test
    fun `回包认不出时要分开说清三种原因，不能都叫格式看不懂`() {
        // ① 空响应
        assertTrue(OpacJson.whyUnreadable("").contains("空响应"))
        // ② 会话过期被带到统一身份认证页 —— 这一支要说「去重新登录」并**贴一小段原文**，
        //    不是「格式看不懂」（用户 2026-10-16 报的那张截图就是这一支）。
        val login = "<html><head><title>统一身份认证</title></head><body>" +
            "<form id=\"fm1\" action=\"/cas/login\"><input name=\"password\"></form></body></html>"
        assertTrue("登录页要认得出来", OpacJson.looksLikeLoginPage(login))
        assertEquals(OpacJson.loginExpiredText(login), OpacJson.whyUnreadable(login))
        assertTrue(OpacJson.whyUnreadable(login).startsWith(OpacJson.LOGIN_EXPIRED_TEXT))
        assertTrue(OpacJson.whyUnreadable(login).contains("统一身份认证"))
        // ③ 对面回了一页普通网页（网关 / 错误页）：把原文前一段贴出来
        // ②b 2026-12-11 真机网络日志 #1/#3/#7：未登录时回的是「统一认证中心跳转中...」那一页。
        //     它不是排版好的登录表单（没有 password 输入框），必须靠这句原文认出来。
        val casJump = "<html><body onload=\"go()\"><a href=\"\" id=\"url\">统一认证中心跳转中...</a></body></html>"
        assertTrue("CAS 跳转页要当成没登录", OpacJson.looksLikeLoginPage(casJump))
        assertEquals(OpacJson.loginExpiredText(casJump), OpacJson.whyUnreadable(casJump))
        val gateway = "<html><body><h1>502 Bad Gateway</h1></body></html>"
        assertFalse("不是登录页就别认成登录页", OpacJson.looksLikeLoginPage(gateway))
        val gw = OpacJson.whyUnreadable(gateway)
        assertTrue(gw, gw.contains("不是 JSON"))
        assertTrue(gw, gw.contains("502"))
        // ④ 服务端 code != 0：说它的原话（它没写原因就如实说「没写原因」）
        assertTrue(OpacJson.whyUnreadable("""{"code":500,"msg":"服务异常"}""").contains("服务异常"))
        assertTrue(OpacJson.whyUnreadable("""{"code":500,"msg":null}""").contains("错误码 500"))
        // ⑤ 结构缺件：data 没有 / dataList 键不在
        assertTrue(OpacJson.whyUnreadable("""{"code":0}""").contains("没有 data"))
        assertTrue(OpacJson.whyUnreadable("""{"code":0,"data":{}}""").contains("dataList"))
        // ⑥ 正常回包（能解析）走到这里才算「真的认不出」
        assertEquals(
            OpacJson.BAD_FORMAT_TEXT,
            OpacJson.whyUnreadable("""{"code":0,"data":{"total":0,"dataList":null}}""")
        )
    }

    // ------------------------------------------------------------------ 贴原文（诊断用）

    @Test
    fun `rawSnippet 空串与整段空白都回空串`() {
        // 回空串（不是回一个全是空格的引号）——loginExpiredText 靠这一条决定不带尾巴
        assertEquals("", OpacJson.rawSnippet(""))
        assertEquals("", OpacJson.rawSnippet("   "))
        assertEquals("", OpacJson.rawSnippet("\n\t \r\n  "))
    }

    @Test
    fun `rawSnippet 把空白并成一个空格`() {
        assertEquals("a b", OpacJson.rawSnippet("  a\n\n\tb  "))
        assertEquals("图书馆 这次 回了一页", OpacJson.rawSnippet("图书馆\r\n这次   回了一页"))
        // 只压空白，别的加工一个都不做（原文改一个字就不可信了）
        assertEquals("<a href=>甲</a>", OpacJson.rawSnippet("<a\n href=>甲</a>"))
    }

    @Test
    fun `rawSnippet 正好 limit 不截断，超长才截断`() {
        val exactly = "字".repeat(120)
        assertEquals(120, exactly.length)
        assertEquals("正好 limit 的正文要原样回", exactly, OpacJson.rawSnippet(exactly))
        val longer = "字".repeat(200)
        assertEquals(120, OpacJson.rawSnippet(longer).length)
        assertEquals("超长只留前 120 字", "字".repeat(120), OpacJson.rawSnippet(longer))
        // limit 是参数：给多少截多少（0 就是空串）
        assertEquals(5, OpacJson.rawSnippet("字".repeat(50), limit = 5).length)
        assertEquals("", OpacJson.rawSnippet("字".repeat(50), limit = 0))
    }

    @Test
    fun `loginExpiredText 把服务器那一页的开头一小段照实带上`() {
        val page = "<html><head><title>统一身份认证</title></head>\n<body>请先登录</body></html>"
        val t = OpacJson.loginExpiredText(page)
        assertTrue("要以前面那句开头", t.startsWith(OpacJson.LOGIN_EXPIRED_TEXT))
        assertTrue(t, t.contains("开头一段是「"))
        assertTrue("原文要照实带上", t.contains("统一身份认证"))
        assertTrue("整页都要能看见是网页", t.contains("服务器这次回的是网页"))
        // 空白压过：带上来的那一小段里不许有换行
        assertFalse(t, t.contains('\n'))
        // 说明句里不许出现冒号（半角与全角都不写）
        val noTime = t.replace(Regex("\\d{1,2}:\\d{2}"), "")
        assertFalse("这一句里有半角冒号 —— 「$t」", noTime.contains(':'))
        assertFalse("这一句里有全角冒号 —— 「$t」", t.contains('：'))
        // 正文压完是空串时只回那一句话，不留一个空引号
        assertEquals(OpacJson.LOGIN_EXPIRED_TEXT, OpacJson.loginExpiredText(""))
        assertEquals(OpacJson.LOGIN_EXPIRED_TEXT, OpacJson.loginExpiredText("   \n  "))
    }

    @Test
    fun `looksLikeLoginPage 只认密码输入框与统一认证这些硬特征`() {
        // ① 认证门户自己写在标题里的名字
        assertTrue(OpacJson.looksLikeLoginPage("<html><body>统一身份认证</body></html>"))
        // ② 真正的密码输入框（三种引号写法都认）
        assertTrue(OpacJson.looksLikeLoginPage("<html><body><input type=\"password\" name=\"password\"></body></html>"))
        assertTrue(OpacJson.looksLikeLoginPage("<html><body><input type='password'></body></html>"))
        assertTrue(OpacJson.looksLikeLoginPage("<html><body><input type=password></body></html>"))
        // ③ CAS 表单自己的隐藏字段（Apereo CAS 的登录页逐字有它）
        assertTrue(OpacJson.looksLikeLoginPage("<html><body><input type=\"hidden\" name=\"execution\" value=\"e1s1\"></body></html>"))
        // 前面有空白也算（判据是 trimStart 之后以 < 开头）
        assertTrue(OpacJson.looksLikeLoginPage("\n\n<html><body>统一身份认证</body></html>"))
        // 不是以 < 开头、或者只是一页普通网页，都不算
        assertFalse(OpacJson.looksLikeLoginPage("图书馆今天不开门"))
        assertFalse(OpacJson.looksLikeLoginPage(""))
        assertFalse(OpacJson.looksLikeLoginPage("<html><body>502 Bad Gateway</body></html>"))
        // 2026-10-16 收紧掉的三条：**单个单词不再是判据**。
        // 中间那条就是这次误判的根源：图书馆前端的网页外壳里本来就带着 login 字样。
        assertFalse("单个 cas 字样不算（cas/rosetta 这类登录地址里到处是它）", OpacJson.looksLikeLoginPage("<html><body>cas</body></html>"))
        assertFalse("单个 login 字样不算 —— 它把网页外壳误判成了登录过期", OpacJson.looksLikeLoginPage("<html>login</html>"))
        assertFalse("单个 password 字样不算", OpacJson.looksLikeLoginPage("<html><body>Password</body></html>"))
        // 外壳这一页里有 login 字样，一样不许判成登录页
        assertTrue(htmlShell.contains("cas/login"))
        assertFalse("外壳里有 login 字样也不许判成登录页", OpacJson.looksLikeLoginPage(htmlShell))
    }

    // ------------------------------------------------------------------ 网页外壳（与登录页分开）

    @Test
    fun `用户截图那一段网页外壳要认出来，而且不许再判成登录页`() {
        // 用户截图里那一页的开头，逐字（`serviceWorker` 那一段）
        assertTrue("截图那一段必须认成网页外壳", OpacJson.looksLikeHtmlShell(userShellHead))
        assertTrue("补全的那一页整页也要认出来", OpacJson.looksLikeHtmlShell(htmlShell))
    }

    @Test
    fun `外壳的六条判据逐条都认`() {
        assertTrue(OpacJson.looksLikeHtmlShell("<html><body><div id=\"app\"></div></body></html>"))
        assertTrue(OpacJson.looksLikeHtmlShell("<html><body><div id=\"root\"></div></body></html>"))
        assertTrue(OpacJson.looksLikeHtmlShell("<html><head><script type=\"module\" src=\"/a.js\"></script></head></html>"))
        assertTrue(OpacJson.looksLikeHtmlShell("<html><head><script src=\"/@vite/client\"></script></head></html>"))
        assertTrue(OpacJson.looksLikeHtmlShell("<html><body><script>window.webpackChunk=[]</script></body></html>"))
        assertTrue(OpacJson.looksLikeHtmlShell("<html><head><script>navigator.serviceWorker.register('/sw.js')</script></head></html>"))
        // 大小写不敏感（真页面里 `<div id=\"App\">` 这种见过）
        assertTrue(OpacJson.looksLikeHtmlShell("<HTML><BODY><DIV ID=\"APP\"></DIV></BODY></HTML>"))
        // 前面有空白也算
        assertTrue(OpacJson.looksLikeHtmlShell("\n\n<html><body><div id=\"app\"></div></body></html>"))
    }

    @Test
    fun `外壳判据不许碰这几样`() {
        // CAS 登录页：有密码输入框，是**登录页**，绝不是外壳
        assertFalse("登录页不许判成外壳", OpacJson.looksLikeHtmlShell(casPage))
        assertTrue("它得走登录页那一支", OpacJson.looksLikeLoginPage(casPage))
        // 一页普通网页（网关错误页）：什么特征都没有，认不出就是认不出
        assertFalse(OpacJson.looksLikeHtmlShell("<html><body><h1>502 Bad Gateway</h1></body></html>"))
        // 普通 JSON：正文不以 < 开头，连候选都不是
        assertFalse(OpacJson.looksLikeHtmlShell(searchJson))
        assertFalse(OpacJson.looksLikeHtmlShell("""{"code":0,"data":{"vite":"/@vite/client","dataList":[]}}"""))
        assertFalse(OpacJson.looksLikeHtmlShell("图书馆今天不开门"))
        assertFalse(OpacJson.looksLikeHtmlShell(""))
        assertFalse(OpacJson.looksLikeHtmlShell("   \n "))
    }

    @Test
    fun `whyUnreadable 对网页外壳与登录页给出不同的话`() {
        val shell = OpacJson.whyUnreadable(htmlShell)
        val login = OpacJson.whyUnreadable(casPage)
        assertEquals("外壳那一支走 htmlShellText", OpacJson.htmlShellText(htmlShell), shell)
        assertEquals("登录页那一支走 loginExpiredText", OpacJson.loginExpiredText(casPage), login)
        assertFalse("两支必须是两句不同的话", shell == login)
        // 外壳：指路换网络，**绝不**说登录过期（说了就是把用户骗去登录）
        assertTrue(shell, shell.contains("网页外壳"))
        assertTrue(shell, shell.contains("校园网"))
        assertFalse("外壳这一支不许说「登录过期」", shell.contains("登录过期"))
        assertFalse("外壳这一支不许指路去重新登录", shell.contains("重新登录"))
        // 登录页：仍然指路去重新登录（真登录页时那句话仍然有用）
        assertTrue(login, login.contains(OpacJson.LOGIN_EXPIRED_TEXT))
        assertTrue(login, login.contains("重新登录"))
        assertFalse("登录页这一支不许说成网页外壳", login.contains("网页外壳"))
    }

    @Test
    fun `htmlShellText 带上原文、说清不是登录问题，而且一个冒号都没有`() {
        val t = OpacJson.htmlShellText(htmlShell)
        assertTrue("要以前面那句开头", t.startsWith(OpacJson.HTML_SHELL_TEXT))
        assertTrue("原文要照实带上", t.contains("serviceWorker"))
        assertTrue("要说清回的是网页外壳", t.contains("网页外壳"))
        assertTrue("要指路连校园网并过认证", t.contains("校园网") && t.contains("STU_HAUT"))
        // 空白压过：带上来的那一小段里不许有换行
        assertFalse(t, t.contains('\n'))
        // 说明句里不许出现冒号（半角与全角都不写）
        val noTime = t.replace(Regex("\\d{1,2}:\\d{2}"), "")
        assertFalse("这一句里有半角冒号 —— 「$t」", noTime.contains(':'))
        assertFalse("这一句里有全角冒号 —— 「$t」", t.contains('：'))
        // 正文压完是空串时只回那一句话，不留一个空引号
        assertEquals(OpacJson.HTML_SHELL_TEXT, OpacJson.htmlShellText(""))
        assertEquals(OpacJson.HTML_SHELL_TEXT, OpacJson.htmlShellText("   \n  "))
    }

    // ------------------------------------------------------------------ 这是谁家的页面（title 与域名）

    @Test
    fun `siteHint 有标题没地址时只说标题`() {
        assertEquals(
            "它那一页的标题是「统一身份认证」",
            OpacJson.siteHint("<html><head><title>统一身份认证</title></head><body>没有地址</body></html>")
        )
    }

    @Test
    fun `siteHint 有地址没标题时只说地址`() {
        assertEquals(
            "正文里出现的第一个地址是 libspace.haut.edu.cn",
            OpacJson.siteHint("<html><body><script src=\"https://libspace.haut.edu.cn/assets/a.js\"></script></body></html>")
        )
        // 地址后面紧跟一个引号（没有路径）时，引号不许被算进域名里
        assertEquals(
            "正文里出现的第一个地址是 libspace.haut.edu.cn",
            OpacJson.siteHint("<html><body><a href=\"https://libspace.haut.edu.cn\">点这里</a></body></html>")
        )
    }

    @Test
    fun `siteHint 两条都有时标题在前地址在后拼成一句`() {
        val t = OpacJson.siteHint("https://libspace.haut.edu.cn/index.html <title>汇文 OPAC</title>")
        assertEquals("它那一页的标题是「汇文 OPAC」，正文里出现的第一个地址是 libspace.haut.edu.cn", t)
        // 拼出来这一句里半角全角冒号都不许有
        assertFalse("这一句里有半角冒号 —— 「$t」", t.contains(':'))
        assertFalse("这一句里有全角冒号 —— 「$t」", t.contains('：'))
    }

    @Test
    fun `siteHint 地址只留域名，路径查询串与端口一个都不带`() {
        // 这条专门钉住：别人页面上的参数（可能带 token）不许被抄进界面
        val t = OpacJson.siteHint("<html><body><a href=\"https://libspace.haut.edu.cn/meta-local/opac/search/?token=abc123#frag\">点这里</a></body></html>")
        assertEquals("正文里出现的第一个地址是 libspace.haut.edu.cn", t)
        assertFalse("路径不许带出来", t.contains("meta-local"))
        assertFalse("查询串不许带出来", t.contains("token"))
        assertFalse("片段不许带出来", t.contains("frag"))
        assertFalse("整句里一个冒号都不许有", t.contains(':'))
        // 带端口的地址：端口是个冒号，只回主机名（本工程自己的服务器就是这种形状）
        assertEquals(
            "正文里出现的第一个地址是 152.136.20.68",
            OpacJson.siteHint("<html><body><script src=\"http://152.136.20.68:3000/admin\"></script></body></html>")
        )
        // 用户信息（user:pass@）也要剥掉：那是凭据，更不该出现在界面上
        assertEquals(
            "正文里出现的第一个地址是 libspace.haut.edu.cn",
            OpacJson.siteHint("<html><body><a href=\"https://someone:secret@libspace.haut.edu.cn/x\">甲</a></body></html>")
        )
    }

    @Test
    fun `siteHint 标题大小写混写也认，超过 40 字要截断`() {
        assertEquals(
            "它那一页的标题是「混写标题」",
            OpacJson.siteHint("<HTML><HEAD><TiTlE>混写标题</tItLe></HEAD></HTML>")
        )
        val long = "标".repeat(50)
        assertEquals(
            "它那一页的标题是「" + "标".repeat(40) + "」",
            OpacJson.siteHint("<html><title>" + long + "</title></html>")
        )
        // 标题里换行与缩进一律压成一个空格（照实念得出来）
        assertEquals(
            "它那一页的标题是「甲 乙」",
            OpacJson.siteHint("<html><title>\n  甲\n  乙\n</title></html>")
        )
    }

    @Test
    fun `siteHint 两条线索都没有时回空串`() {
        assertEquals("", OpacJson.siteHint(""))
        assertEquals("", OpacJson.siteHint("   \n "))
        assertEquals("", OpacJson.siteHint("图书馆今天不开门"))
        assertEquals("", OpacJson.siteHint("""{"code":0,"data":{"title":"高等数学"}}"""))
        assertEquals("", OpacJson.siteHint("<html><body><h1>502 Bad Gateway</h1></body></html>"))
        // 标题是空的（`<title>   </title>`）也算没有
        assertEquals("", OpacJson.siteHint("<html><title>   </title></html>"))
    }

    @Test
    fun `认不出的说明句里不许出现冒号`() {
        val samples = listOf(
            "", "<html><body>统一身份认证 password</body></html>", "<html>502 Bad Gateway</html>",
            """{"code":500,"msg":"服务异常"}""", """{"code":500,"msg":null}""",
            """{"code":0}""", """{"code":0,"data":{}}""", "不是 JSON 的一行字",
            // 网页外壳那一支（[OpacJson.htmlShellText]）也要过这一关。
            // ⚠️ 它夹具本身一个冒号都没有 —— 我们**加**的每一句都不许有冒号，
            // 而「照实贴出来的服务器原文」里出现冒号是另一回事（那是证据，不是我们的话），
            // 所以这条断言查的是整句，夹具就不带冒号。
            htmlShell,
            casPage
        )
        for (t in samples) {
            val s = OpacJson.whyUnreadable(t)
            val noTime = s.replace(Regex("\\d{1,2}:\\d{2}"), "")
            assertFalse("这一句里有半角冒号 —— 「$s」", noTime.contains(':'))
            assertFalse("这一句里有全角冒号 —— 「$s」", s.contains('：'))
        }
    }

    @Test
    fun `JSON 正文里出现 login 字样不算登录页`() {
        // 正常回包里本来就可能带 login 这种字段名：拿它当判据会把好端端的一次检索说成登录过期
        val json = """{"code":0,"data":{"loginUrl":"/cas/login","dataList":[]}}"""
        assertFalse(OpacJson.looksLikeLoginPage(json))
        assertFalse(OpacJson.looksLikeLoginPage("""{"code":401,"msg":"请先登录"}"""))
        // 网页外壳这条路上也一样：里面带 login 字样（前端路由），不许判成登录页
        assertFalse(OpacJson.looksLikeLoginPage(htmlShell))
        assertTrue(OpacJson.looksLikeHtmlShell(htmlShell))
    }
}
