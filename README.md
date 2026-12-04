# 信渡

把安卓手机上的**短信**和**微信消息**渡到 iPhone 的 Bark 推送。

- 纯原生 Android 应用，Java 编写，**零第三方依赖**，APK 约 180KB（大头是多密度图标资源）
- 短信走「系统广播 + 信息 App 通知」双链路，微信走通知监听，都不需要 root
- 内置前台常驻服务 + 开机自启 + 定时看门狗，尽量避免后台被清理

## 目录结构

```
BarkRelay/
├── app/
│   ├── build.gradle
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/dahn/barkrelay/
│       │   ├── MainActivity.java              主界面：底部导航四个页面（状态 / 范围 / 连接 / 设置）
│       │   ├── ThemeUtil.java                 主题选择（8 个色系 × 明暗 = 16 套）
│       │   ├── OtherActivity.java             设置 → 其他：「关于」与协议、清单入口
│       │   ├── DocActivity.java               协议与清单全文页
│       │   ├── SettingsActivity.java          旧版二级页，已无入口（保留历史代码）
│       │   ├── AppPickerActivity.java         旧版二级页，已无入口（保留历史代码）
│       │   ├── Config.java                    配置读写
│       │   ├── BarkPusher.java                推送 HTTP 客户端
│       │   ├── SmsRelayReceiver.java          短信广播接收
│       │   ├── WeChatNotificationListener.java 通知监听（短信兜底 + 白名单应用）
│       │   ├── KeepAliveService.java          前台常驻服务
│       │   ├── WatchdogJobService.java        定时看门狗
│       │   └── BootReceiver.java              开机自启
│       └── res/                               布局、图标与资源；raw/ 下是四份条款文档明文
├── tools/make_icons.py                        从 icon_src.png 合成各密度图标的脚本
├── build.gradle
├── settings.gradle
└── gradle.properties
```

## 装到手机上的步骤

1. 把 APK 传到安卓手机安装（需要允许「安装未知来源应用」）。
2. 首次打开会先弹隐私与安全确认，读完点「同意并继续」才会进入主界面（不同意会直接退出）。
3. 进「状态」页（底部第一个），把没变绿的几项依次处理：
   - **短信权限**（点「去授权」，系统弹窗允许）
   - **通知使用权**（点「去开启」，在列表里找到「信渡」并打开）
   - **电池优化白名单**（点「去设置」，选择「允许」）
4. 进「连接」页，填 **服务器地址**（默认 `https://api.day.app`，自建就填自己的域名）和 **Device Key**（iPhone 的 Bark 首页示例链接里域名后面那一段），点「发送测试推送」验证通路。
5. 进「范围」页，勾选需要转发通知的应用（列出本机已安装的全部应用，可搜索），短信单独一行开关。
6. 「设置」页里可切浅色 / 深色 / 跟随系统，以及 8 种主题色；「其他」里是版本信息与四份条款文档。
7. 常驻服务默认已开启；Android 13 及以上建议顺手给通知权限，否则常驻通知不可见（不影响转发）。

## 保活是怎么做的

| 手段 | 作用 |
| --- | --- |
| 前台常驻服务（`specialUse` 类型） | 把进程优先级提到前台级别，普通后台清理不会优先挑它 |
| 开机自启（`BOOT_COMPLETED`） | 重启手机后自动恢复常驻服务，不需要手动打开 App |
| JobScheduler 15 分钟看门狗 | 服务心跳超过 30 分钟没更新就尝试重新拉起 |
| 电池优化白名单 | 避免进入 Doze 后被限制唤醒 |
| 通知栏「停止」按钮 | 想关掉保活时不用进 App |

**说清楚边界**：非 root、非系统签名的应用做不到「绝对杀不死」。国产 ROM 的省电策略、`onebooster` 之类的清理工具会绕过上述机制直接杀进程。要拉到这类应用的存活上限，还得在系统里手动放行：

- **小米 / 澎湃**：应用管理 → Bark 转发 → 打开「自启动」，省电策略设为「无限制」；最近任务里下拉把这个卡片锁住
- **华为 / HarmonyOS**：应用启动管理 → Bark 转发 → 关闭自动管理，改为「手动管理」，允许自启动、关联启动、后台活动
- **OPPO / ColorOS**：电池 → 应用耗电管理 → Bark 转发 → 允许后台运行、允许自启动
- **vivo / OriginOS**：电池 → 后台高耗电 → 允许；i 管家 → 自启动管理里放行
- **三星**：电池 → 后台使用限制 → 把本应用加入「永不休眠」

APK 里「打开系统应用设置」按钮可以直接跳到本应用的应用详情页，省得自己找。

## 推送失败怎么排查

设置页底部那行「最近一次推送」会直接写出原因，对照下表：

| 提示 | 真实原因 | 处理 |
| --- | --- | --- |
| `Device Key 无效` | 服务端数据库里查不到这个 key | 回 iPhone 的 Bark 首页重新复制；换手机、重装 Bark 后 key 会变 |
| `iPhone 端还没注册推送` | APNs token 没上报到服务器 | 在 iPhone 上打开一次 Bark，确认通知权限是开的 |
| `找不到服务器域名` | 地址写错，或手机没联网 | 服务器地址保持 `https://api.day.app`；确认能上网 |
| `连不上 Bark 服务器` / `连接 Bark 超时` | 网络、代理或防火墙拦了 HTTPS | 换 Wi-Fi 或流量再试，关掉 VPN/代理 |
| `HTTPS 证书校验失败` | 自建服务器证书不被信任 | 换成有效证书；内网测试可临时用 `http://` |
| `地址不对(404)` | 服务器地址里多贴了 `/push` | 只填到域名，`/push` 由 App 自己拼 |
| `还没填 Device Key` | 输入框是空的 | 填上 key 再点测试 |

v1.1 起会自动纠正三类手工输入错误：key 里夹带的空格换行、地址漏写 `https://`、地址末尾多贴的 `/push`。

如果上表都对不上，把「最近一次推送」那行完整文字发我，里面带了 HTTP 状态码和服务端原始消息，能直接定位。

## 短信收不到怎么排查

设置页有一行「短信广播：最近 xx 收到 / 从未收到」，它是判断分叉点的关键：

| 现象 | 含义 | 处理 |
| --- | --- | --- |
| 显示「从未收到」+ iPhone 也没推送 | `SMS_RECEIVED` 广播没到本应用，同时「信息」App 的通知也没抓到 | 检查短信权限是否授予；检查「信息」App 是否允许通知；小米/华为还要在安全中心里关掉「验证码保护」类拦截 |
| 显示「最近 xx 收到」+ iPhone 收到了 | 广播链路完全正常 | 无需处理 |
| 显示「从未收到」+ iPhone 收到了 | 广播被 ROM 拦了，走的是通知兜底 | 预期行为，可忽略 |
| 显示「最近 xx 收到」+ iPhone 没收到 | 广播到了但推送失败 | 看上面「最近一次推送」的报错 |

v1.3 起短信走双链路：`android.provider.Telephony.SMS_RECEIVED` 广播（priority 2147483647）+ 「信息」App 通知，两条都推到 Bark，按正文 20 秒内去重。

为什么需要兜底：Android 上只有**默认短信应用**才保证拿到 `SMS_RECEIVED`，部分 ROM 干脆只发给系统自带应用；而 RCS / 5G 消息完全不走这条广播。这两种情况下通知栏仍然会有短信通知，所以监听通知能把漏掉的补回来。

## 已知限制（这些是安卓机制决定的，不是 bug）

1. **所有应用都只能读通知栏**。手机亮屏且正停在那个应用的聊天/消息界面时，它不产生通知，这条消息就抓不到（微信尤其明显）。通知被系统合并成「N 条新消息」时，正文只有摘要。要拿到完整内容只能 root + hook，代价和风险都高得多。
2. **群消息**标题是群名，正文里带发送者前缀，这是微信通知本身的格式。
3. **短信**在部分 ROM 上会被「验证码保护」「短信拦截」类功能拦掉。v1.3 起短信有两条链路：`SMS_RECEIVED` 广播 + 「信息」App 的通知，广播被拦时由通知补上，两者按正文做 20 秒去重，不会推两次。
4. **RCS / 5G 消息**不走 `SMS_RECEIVED`（该广播只承载传统 SMS），只能靠「信息」App 的通知转发，内容取决于通知栏暴露了什么。
5. **推送延迟**取决于 Bark 服务器与苹果推送，通常 1-3 秒。
6. **`level` 默认 `timeSensitive`**，可在 iPhone 上穿透专注模式；iOS 15 以下会退化成普通通知。
7. 转发内容会完整经过公网：Bark 官方服务器能看到明文。介意的话自建 Bark（[Finb/Bark](https://github.com/Finb/Bark)），本 App 的「服务器地址」支持填自建域名。

## 推送接口

每条消息都以 JSON POST 到 `{服务器地址}/push`：

```json
{
  "device_key": "xxx",
  "title": "短信 · 10086",
  "body": "您本月流量已使用 80%",
  "group": "手机转发",
  "level": "timeSensitive",
  "isArchive": 1
}
```

失败会自动重试一次，结果记录在设置页底部「最近一次推送」。

## 自己编译

需要 JDK 17 + Android SDK（platform 34、build-tools 34.0.0），用 Android Studio 直接打开工程，或命令行：

```bash
gradle assembleDebug     # 产物在 app/build/outputs/apk/debug/
gradle assembleRelease   # 产物在 app/build/outputs/apk/release/
```

`settings.gradle` 里已配好阿里云 Maven 镜像，国内拉依赖不用代理。

### 签名

release 包默认用工程根目录的 `keystore.properties` 里的固定密钥签名，文件内容：

```properties
storeFile=barkrelay-release.jks
storePassword=你的密码
keyAlias=barkrelay
keyPassword=你的密码
```

`barkrelay-release.jks` 和 `keystore.properties` 都已写进 `.gitignore`，不会进仓库，**需要自己私下备份**——丢了就没法给已装的机器做覆盖升级了。没有这两个文件时，release 会自动退回 debug 签名，照样能编出包。
