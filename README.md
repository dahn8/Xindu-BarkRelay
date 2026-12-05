# 信渡 BarkRelay

[![Build APK](https://github.com/dahn8/Xindu-BarkRelay/actions/workflows/build.yml/badge.svg)](https://github.com/dahn8/Xindu-BarkRelay/actions/workflows/build.yml)

<img src="icon_preview.png" width="96" align="right" alt="信渡图标">

把安卓手机上的**短信**和**应用通知**（微信、QQ 等）渡到 iPhone 的 [Bark](https://github.com/Finb/Bark) 推送。

给同时用安卓主力机 + iPhone 的人：验证码、微信消息不用两台手机来回看。

`Android 7.0+` · `3.10.1 (40)` · `纯 Java · 零第三方依赖` · `release 包约 470 KB`

---

## 它做什么

- **短信**：系统广播 + 「信息」App 通知双链路，两条都推、自动去重，ROM 拦广播时靠通知兜底
- **通知**：监听通知栏，按应用白名单转发，不 root、不 hook、不读聊天数据库
- **保活**：前台常驻服务 + 开机自启 + 30 分钟一次的系统 Job 看门狗
- **自检**：状态页把权限、广播、推送的实时情况摊开，出问题能一眼看出卡在哪一环
- **界面**：单 Activity 底部四页导航，8 套色系 × 明暗共 16 套主题

## 工作原理

```
短信 ──SMS_RECEIVED 广播(priority=MAX)──┐
                                        │
「信息」App 的通知 ────────────────────┤
                                        ├─→ 正文归一化去重 ─→ BarkPusher ─┬→ {服务器}/push
其他应用通知 ──NotificationListener───┘       24 小时 / 20 条           └→ 失败重试 1 次
                                                     │
                                              Bark 服务器 ──APNs──→ iPhone
```

两条短信链路的正文不保证逐字相同（通知常带「张三:」前缀、会折叠换行、加 `[标签]`），所以去重前先做归一化：去空白、去开头标签、去发送者前缀。

指纹存本机 `SharedPreferences`，保留 24 小时内的最近 20 条——锁屏时「信息」只显示占位，解锁后才把通知改写成正文重发一次，这个间隔可能有好几个小时，窗口必须覆盖住。

## 安装

1. 下载 APK 传到手机安装（需允许「安装未知来源应用」）
2. 首次启动会先弹隐私与安全确认，读完点「同意并继续」才会进主界面
3. 按下面四步把「状态」页的几项弄绿

## 首次配置

进「状态」页（底部第一页），没变绿的项依次处理：

| 项目 | 操作 |
| --- | --- |
| 短信权限 | 点「去授权」→ 系统弹窗允许 |
| 通知使用权 | 点「去开启」→ 在列表里找到「信渡」并打开 |
| 电池优化白名单 | 点「去设置」→ 选择「允许」 |
| 通知权限（Android 13+） | 建议顺手给，否则常驻通知不可见（不影响转发） |

然后：

1. **连接页**：填**服务器地址**（默认 `https://api.day.app`，自建填自己域名）和 **Device Key**（iPhone 上 Bark 首页示例链接里域名后面那一段），点「发送测试推送」验证通路
2. **范围页**：勾选要转发通知的应用（列出本机已安装应用，可搜索），短信单独一行开关
3. **设置页**：浅色 / 深色 / 跟随系统，8 种主题色；「其他」里是版本信息与四份条款文档

## 权限说明

APK 只申请这 8 项，没有一项用于采集数据：

| 权限 | 用途 |
| --- | --- |
| `INTERNET` | 把消息 POST 到你自己配置的 Bark 服务器 |
| `ACCESS_NETWORK_STATE` | 判断当前有没有网，没网时给出对应提示 |
| `RECEIVE_SMS` | 接收短信广播 |
| `RECEIVE_BOOT_COMPLETED` | 重启后自动恢复常驻服务 |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_SPECIAL_USE` | 前台常驻服务 |
| `POST_NOTIFICATIONS` | 显示常驻通知与推送结果 |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 引导加入电池优化白名单 |
| `QUERY_ALL_PACKAGES` | 「范围」页要列出全部已安装应用供勾选 |

应用内没有统计、没有崩溃上报、没有广告 SDK，也不申请通讯录、存储、定位、相机、麦克风。

## 保活机制与厂商放行

| 手段 | 作用 |
| --- | --- |
| 前台常驻服务（`specialUse`） | 把进程提到前台优先级，普通后台清理不会优先挑它 |
| `START_STICKY` | 服务被系统回收后由系统尝试重建 |
| 开机自启（`BOOT_COMPLETED`） | 重启手机后自动恢复，不用手动开 App |
| JobScheduler 看门狗（30 分钟，`setPersisted`） | 发现常驻服务不在就直接拉起来 |
| 电池优化白名单 | 避免进 Doze 后被限制唤醒 |
| 通知栏「停止」按钮 | 想关掉保活时不用进 App |

**说清楚边界**：非 root、非系统签名的应用做不到「绝对杀不死」。国产 ROM 的省电策略、`onebooster` 这类清理工具会绕过上述机制直接杀进程。要拉到存活上限，还得在系统里手动放行：

- **小米 / 澎湃**：应用管理 → 信渡 → 打开「自启动」，省电策略设为「无限制」；最近任务里下拉把这个卡片锁住
- **华为 / HarmonyOS**：应用启动管理 → 信渡 → 关闭自动管理，改为「手动管理」，允许自启动、关联启动、后台活动
- **OPPO / ColorOS**：电池 → 应用耗电管理 → 信渡 → 允许后台运行、允许自启动
- **vivo / OriginOS**：电池 → 后台高耗电 → 允许；i 管家 → 自启动管理里放行
- **三星**：电池 → 后台使用限制 → 把本应用加入「永不休眠」

App 里的「打开系统应用设置」按钮可直接跳到本应用详情页。

## 排错

### 推送失败

设置页底部那行「最近一次推送」会直接写出原因：

| 提示 | 真实原因 | 处理 |
| --- | --- | --- |
| `Device Key 无效` | 服务端数据库里查不到这个 key | 回 iPhone 的 Bark 首页重新复制；换手机、重装 Bark 后 key 会变 |
| `iPhone 端还没注册推送` | APNs token 没上报到服务器 | 在 iPhone 上打开一次 Bark，确认通知权限是开的 |
| `找不到服务器域名` | 地址写错，或手机没联网 | 服务器地址保持 `https://api.day.app`；确认能上网 |
| `连不上 Bark 服务器` / `连接 Bark 超时` | 网络、代理或防火墙拦了 HTTPS | 换 Wi-Fi 或流量再试，关掉 VPN / 代理 |
| `HTTPS 证书校验失败` | 自建服务器证书不被信任 | 换成有效证书；内网测试可临时用 `http://` |
| `地址不对(404)` | 服务器地址里多贴了 `/push` | 只填到域名，`/push` 由 App 自己拼 |
| `还没填 Device Key` | 输入框是空的 | 填上 key 再点测试 |

App 会自动纠正三类手工输入错误：key 里夹带的空格换行、地址漏写 `https://`、地址末尾多贴的 `/push`。

400 / 401 / 404 这类参数错误不重试（重试也不会有变化）；网络类错误自动重试 1 次。

### 短信收不到

设置页有一行「短信广播：最近 xx 收到 / 从未收到」，它是判断分叉点的关键：

| 现象 | 含义 | 处理 |
| --- | --- | --- |
| 「从未收到」+ iPhone 也没推送 | 广播没到本应用，「信息」App 的通知也没抓到 | 检查短信权限；检查「信息」App 是否允许通知；小米 / 华为还要关掉安全中心里的「验证码保护」类拦截 |
| 「最近 xx 收到」+ iPhone 收到了 | 两条链路都正常 | 无需处理 |
| 「从未收到」+ iPhone 收到了 | 广播被 ROM 拦了，走的是通知兜底 | 预期行为，可忽略 |
| 「最近 xx 收到」+ iPhone 没收到 | 广播到了但推送失败 | 看上一节「最近一次推送」 |

为什么需要通知兜底：Android 上只有**默认短信应用**才保证拿到 `SMS_RECEIVED`，部分 ROM 干脆只发给系统自带应用；RCS / 5G 消息则完全不走这条广播。这些情况下通知栏仍会有短信通知，监听通知能把漏掉的补回来。

## 已知限制

这些都是安卓机制决定的，不是 bug：

1. **只能读通知栏**。手机亮屏且正停在那个应用的聊天界面时，它不产生通知，这条消息就抓不到（微信尤其明显）。通知被合并成「N 条新消息」时，正文只有摘要。要拿完整内容只能 root + hook。
2. **群消息**标题是群名，正文里带发送者前缀，这是微信通知本身的格式。
3. **短信会被 ROM 拦截**。「验证码保护」「短信拦截」类功能会掐掉广播，此时靠「信息」App 的通知兜底，两条链路按正文去重，不会推两次。
4. **RCS / 5G 消息**不走 `SMS_RECEIVED`（该广播只承载传统 SMS），只能靠「信息」App 的通知，内容取决于通知栏暴露了什么。
5. **Android 15 起验证码通知会被涂黑**。系统会对识别出 OTP 的通知做脱敏，第三方通知监听读不到原文——这是系统对所有应用生效的保护。
6. **Android 17 起含 OTP 的短信广播会延迟 3 小时**。非默认短信应用（包括本应用）在延迟结束前收不到，同样对所有应用生效，与 targetSdk 无关。
7. **推送延迟**取决于 Bark 服务器与苹果推送，通常 1–3 秒。
8. **`level` 固定 `timeSensitive`**，可在 iPhone 上穿透专注模式；iOS 15 以下会退化成普通通知。

## 隐私

- 消息只发到**你在设置里填的 Bark 服务器**，不经过任何第三方中转；用官方 `api.day.app` 时，服务端能看到明文
- 在意的话自建 Bark（[Finb/Bark](https://github.com/Finb/Bark)），「服务器地址」支持填自建域名
- 配置只存本机 `SharedPreferences`，没有账号体系，没有云端同步
- App 内不含统计、崩溃上报、广告

## 推送协议

每条消息以 JSON POST 到 `{服务器地址}/push`：

```json
{
  "device_key": "xxx",
  "title": "短信 · 10086",
  "body": "您本月流量已使用 80%",
  "level": "timeSensitive",
  "isArchive": 1
}
```

- 标题格式：短信是 `短信 · 发送者`，通知是 `应用名 · 通知标题`
- `group` 由「连接」页的分组输入框填写，留空时不带该字段
- `isArchive` 固定为 1，服务端留存历史
- `level` 固定 `timeSensitive`，可穿透 iOS 专注模式

## 编译

需要 JDK 17 + Android SDK（platform 34、build-tools 34.0.0），用 Android Studio 直接打开，或命令行：

```bash
./gradlew assembleDebug     # 产物在 app/build/outputs/apk/debug/
./gradlew assembleRelease   # 产物在 app/build/outputs/apk/release/
```

`settings.gradle` 已配好阿里云 Maven 镜像，国内拉依赖不用代理。工程零第三方依赖，首次编译只需要 AGP 本身。

### 签名

release 包默认用工程根目录 `keystore.properties` 指定的固定密钥签名：

```properties
storeFile=barkrelay-release.jks
storePassword=你的密码
keyAlias=barkrelay
keyPassword=你的密码
```

`barkrelay-release.jks` 与 `keystore.properties` 都在 `.gitignore` 里，不会进仓库，**需要自己私下备份**——丢了就没法给已装的机器做覆盖升级。缺这两个文件时，release 会自动退回 debug 签名，照样能编出包。

出下一个版本时记得把 `versionCode` 加 1，否则装不上。

### 为什么 targetSdk 停在 34

Android 15 起，targetSdk 35 的应用会被强制边到边显示，状态栏与手势条的避让要整个重做（`WindowInsets` 适配）。当前界面是按 34 的窗口模型排的，所以先停在 34，不去动一套能用的布局。

## 目录结构

```
BarkRelay/
├── app/src/main/
│   ├── AndroidManifest.xml
│   ├── java/com/dahn/barkrelay/
│   │   ├── MainActivity.java               主界面：底部导航四页（状态 / 范围 / 连接 / 设置）
│   │   ├── ThemeUtil.java                  主题（8 色系 × 明暗）
│   │   ├── Config.java                     配置读写 + 正文去重
│   │   ├── BarkPusher.java                 推送 HTTP 客户端
│   │   ├── SmsRelayReceiver.java           短信广播接收
│   │   ├── WeChatNotificationListener.java 通知监听（短信兜底 + 应用白名单）
│   │   ├── KeepAliveService.java           前台常驻服务
│   │   ├── WatchdogJobService.java         30 分钟看门狗
│   │   ├── BootReceiver.java               开机自启
│   │   ├── OtherActivity.java              「其他」页
│   │   ├── DocActivity.java                协议与清单全文
│   │   ├── SettingsActivity.java           旧版二级页，已无入口
│   │   └── AppPickerActivity.java          旧版二级页，已无入口
│   └── res/                                布局、图标与资源；raw/ 下是条款文档明文
├── tools/make_icons.py                     从 icon_src.png 合成各密度图标
├── build.gradle / settings.gradle / gradle.properties
└── gradlew, gradle/wrapper/
```

## 更新日志

**3.10.1**
- 修复：短信推送成功后，锁屏超过 10 分钟再解锁会重复推送一次。原因是锁屏时「信息」的通知只是占位，解锁后才改写成完整正文重新 post，而去重窗口只有 10 分钟（实测间隔可达 2 小时 49 分）。现在窗口延到 24 小时，指纹存本机，进程重启也不丢。

**3.10.0**
- 首个上传到 GitHub 的版本。

## 说明

个人自用工具，按自己的需求长出来的，界面和文案都带着使用痕迹。代码不保证符合任何规范，但每一条「为什么这么写」基本都对应一个真实踩过的坑。

欢迎提 issue 讲你遇到的 ROM 差异——国产 ROM 的短信与后台行为差异极大，多一份样本就少一个坑。
