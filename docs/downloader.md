# 下载器（App 侧）：照 PCL2 CE 的分段策略做的

2026-10-23。参考项目：`PCL-community/PCL-CE` 的
`Plain Craft Launcher 2/Modules/Network/Downloader/AdaptiveRangeDownloader.cs`。
这里只搬**策略与常量**，代码是 Kotlin/Android 的（端口不同、没有 WPF 依赖）。

## 一、和 PCL-CE 对得上的那张表

| PCL-CE | 本工程 | 位置 |
| --- | --- | --- |
| `SmallFileThreshold = 4 MiB` | 同 | `download/PclDownloader.kt` |
| `TargetSegmentSize = 8 MiB` | 同 | 同上 |
| `MaxSegmentCount = 1024` | 同 | 同上 |
| `BufferSize = 64 KiB` | 同 | 同上 |
| 慢连接：8 秒 < 50 KiB/s 且剩余 > 1 MiB ⇒ 拆段 | 同（拆成两半塞回队列） | `runSegment()` |
| 每段最多重试 2 次、退避 250–1000 ms | 同 | worker 循环 |
| 预分配文件长度、最后校验字节数 | `RandomAccessFile.setLength` + `doneBytes == total` | `download()` |
| 先写临时文件再改名 | `<目标>.part` → 目标 | 同上 |

探测方式也一样：先发 `Range: bytes=0-0`，只有 **206 且 `Content-Range` 带总长**才认定支持分段；
否则退化成单流（`downloadSingle`）。

## 二、和 PCL-CE 不一样、故意不一样的两处

1. **保存位置**：默认 `Android/data/<包名>/files/downloads`（应用自己的外部目录）。
   好处是不用任何存储权限、卸载时一起清；代价是别的应用看不到（要给别的应用打开，走 FileProvider，
   页面上的「打开」按钮就是干这个的）。
2. **生命周期**：只在页面开着时下载，**关掉页面任务就停**。
   大文件后台静默下载在流量/校园网下很容易出事；先把「看得见、能取消」做对。
   要做真后台，下一步是前台服务（`FOREGROUND_SERVICE_DATA_SYNC` 已经在清单里），不是偷偷跑线程。

## 三、界面（`ui/DownloaderScreen.kt`）

- 输入：下载地址、文件名（留空按地址猜）、线程数（1 / 4 / 8 / 16）；
- 按钮：开始下载、清空已完成；
- 任务管理：总进度 / 速度 / 剩余个数；每条任务有进度条、`百分比 · 已下/总量 · 速度 · 线程数`、
  错误原因、`取消`（运行中）或 `打开`（已完成）；
- 入口：「更多」页 → 下载器。

## 四、实测

| 场景 | 结果 |
| --- | --- |
| 本地 3 MiB Range 服务（4 线程） | 3,145,728 字节，与源一致 |
| 不支持 Range 的站点 | 自动单流，字节数一致 |
| 取消 | `.part` 被删除，不留下半个文件 |

（App 侧这两个用例是在桌面版 `lib/downloader.js` 上先验过同一套逻辑；
Kotlin 版本编译通过、单元测试全绿，但**没有在真机上实际下一遍**——这一点如实记在这里。）

## 五、没做的

- 断点续传（重开页面接着下）：需要把段进度落盘，这一版没做；
- 限速、代理、Cookie/Referer 自定义；
- 通知栏进度与后台服务。
