# AdClear

一个开源、非盈利、隐私优先的去广告项目。目标不是破解 App，而是在系统层减少广告打扰：

- **Android**：自动跳过开屏广告，关闭页面内指定广告，并用本地 DNS 过滤广告域名。
- **全设备**（规划中）：在路由器或电脑上跑 DNS 过滤，手机、电视、电脑改一个 DNS 就能用。
- **浏览器**（规划中）：网页广告过滤插件。

## 先说清楚：为什么不能“一键去掉所有广告”

广告的投放方式不同，没有单一技术能全部处理：

| 广告类型 | 例子 | 处理方式 | 覆盖范围 |
| --- | --- | --- | --- |
| 网页广告 | 网页横幅、弹窗 | 浏览器插件 / DNS | 全平台 |
| App 开屏广告 | 应用启动时的全屏广告 | Android 无障碍自动点“跳过” | Android |
| App 页面内广告 | 页面底部横幅等带关闭按钮的广告 | Android 无障碍按专属 id 关闭 | Android，需逐应用适配 |
| App 信息流、视频贴片 | 刷视频时插入的广告 | DNS 部分覆盖；彻底处理需要 Root/Xposed | 有限 |

因此本项目是“多层组合”，不是单个万能开关。对外描述应统一为“自动跳过开屏广告，支持页面内指定广告关闭”，不要写“清除所有广告”。

## 当前 Android 版本能做什么

1. **开屏广告自动跳过**
   - 使用 `AccessibilityService` 读取当前界面，匹配“跳过”“跳过 N 秒”等按钮并点击。
   - 只对用户勾选的应用生效，支持一键开启全部第三方应用。
   - **只在应用首次进入前台后的数秒窗口内扫描**；用户一操作（点击或滑动）立即结束本应用的开屏扫描，避免在子界面误点导致界面回退。

2. **页面内指定广告关闭**
   - 通过 `trigger: "anytime"` 的常驻规则，在窗口内容变化或滚动时检查一次。
   - 只匹配带专属广告 id 的节点，误点风险低。当前内置 Wakeup 底部广告规则。

3. **本地 DNS 过滤**
   - 使用 `VpnService` 建立一个只处理 DNS 的本地 VPN。
   - 已知广告/追踪域名返回 `0.0.0.0`。
   - 不代理普通流量，不是翻墙工具。

4. **规则**
   - 内置 B站、菜鸟驿站开屏规则、Wakeup 底部广告规则，以及通用开屏规则。
   - 支持从剪贴板导入 JSON 规则，导入后覆盖同 ID 的内置规则。
   - 规则完全在本机解析。

5. **统计**
   - 跳过次数、预计节省时间、拦截域名次数。

## 验证示例，不是支持清单

本项目采用的是一套通用的无障碍识别方案，按文字、资源 id、屏幕区域多维匹配“跳过/关闭”类控件。能否跳掉，取决于目标应用的按钮是否可被无障碍识别，以及其界面结构是否稳定，**不是**一份固定的“已支持 App 名单**。

以下仅是实际验证过的示例，用于说明机制效果：

- B站开屏：其跳过按钮资源 id 为 `tv.danmaku.bili:id/count_down`，文字形如“跳过 3”，位于屏幕右下角。规则以该 id 精确匹配、不限区域。
- Wakeup 底部广告：关闭按钮资源 id 为 `com.suda.yzune.wakeupschedule:id/id_ad_close`，文字“关闭”，位于右下角。规则以该 id 精确匹配，`trigger` 为 `anytime`。

其他应用需要实际测试，是否可用取决于其界面结构。遇到跳不掉的 App，欢迎提 issue 附上界面结构说明（请勿上传含隐私的截图）。

## 不能做什么

- 不去除视频贴片、信息流里的原生广告（除非修改 App 本身）。
- 不破解会员、不屏蔽付费内容。
- iOS 无法做 Android 这样的界面自动化；后续只能通过 DNS 配置减少部分广告。
- DNS 过滤挡不住 App 自家域名下发的广告，所以需要无障碍模块配合。
- “摇一摇”广告由传感器触发，普通权限无法拦截。
- 跳过按钮是纯图片、无文字无可读 id 的广告，无障碍读不到，点不了。
- 强制播放满 N 秒才允许跳过的广告，点早了无效。

## 目录结构

```
app/src/main/java/com/adoff/app/
├── MainActivity.kt              # 入口、权限申请、VPN 授权
├── MainViewModel.kt             # 页面状态、应用列表、统计
├── BootReceiver.kt              # 开机恢复 DNS 过滤
├── data/
│   ├── AppEntry.kt
│   ├── InstalledApps.kt         # 读取已安装应用
│   └── Prefs.kt                 # 开关、白名单、统计
├── rules/
│   ├── AdRule.kt                # 规则模型（含 RuleTrigger）
│   ├── RuleEngine.kt            # 节点匹配与点击
│   └── RuleRepository.kt        # 内置/用户规则加载
├── service/
│   ├── SkipAccessibilityService.kt
│   └── AdVpnService.kt          # DNS-only VPN
├── dns/
│   ├── Blocklist.kt
│   ├── DnsPacket.kt             # IPv4/UDP 包解析与回包
│   └── DnsUtil.kt               # DNS 问题解析、拦截响应
└── ui/
    ├── AdOffScreen.kt
    └── Theme.kt
```

资源：

- `app/src/main/assets/rules.json`：内置跳过规则。
- `app/src/main/assets/blocklist.txt`：内置广告域名种子列表。
- `app/src/main/res/xml/accessibility_service_config.xml`：无障碍服务配置。

## 构建

环境：

- JDK 17+（Android Studio 自带的 JBR 即可）
- Android SDK Platform 35、Build-Tools 35.0.0
- 无需单独安装 Gradle，仓库自带 wrapper

克隆后直接用 wrapper 构建：

```bash
# Windows
gradlew.bat assembleDebug

# macOS / Linux
./gradlew assembleDebug
```

如果命令行找不到 SDK，可以设置 `ANDROID_HOME`，或者在项目根目录建一个 `local.properties`：

```properties
sdk.dir=/path/to/Android/Sdk
```

用 Android Studio 打开项目时，这个文件会自动生成。

APK 输出：

```
app/build/outputs/apk/debug/app-debug.apk
```

安装到手机：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

手机需要打开“开发者选项 → USB 调试”。

## 使用步骤

1. 安装 APK，打开 AdClear。
2. 点击“无障碍服务 → 去开启”，在系统设置里启用“AdClear · 自动跳过开屏广告”。
3. 按需打开“本地 DNS 过滤”，首次会弹出 VPN 授权。
4. 在“应用白名单”里勾选要保护的应用，或点“全部开启”一键纳入全部第三方应用。
5. 打开目标应用，观察开屏广告是否被自动跳过。

### vivo / iQOO 额外设置

OriginOS 对后台服务管理较严，建议在“应用信息”里：

- 允许自启动
- 允许后台高耗电
- 电池优化设为“不限制”

否则无障碍服务可能被系统清理。

## 规则格式

```json
{
  "version": 1,
  "rules": [
    {
      "id": "my_app_splash",
      "package": "com.example.app",
      "activity": ".*",
      "windowMs": 6000,
      "trigger": "splash",
      "selectors": [
        {
          "text": "^\\s*跳过\\s*\\d+\\s*[sS秒]?\\s*$",
          "region": "topRight"
        },
        {
          "viewId": ".*:id/(skip|ad_skip)$",
          "region": "topRight"
        }
      ]
    },
    {
      "id": "my_app_bottom_ad",
      "package": "com.example.app",
      "activity": ".*",
      "windowMs": 30000,
      "trigger": "anytime",
      "selectors": [
        { "viewId": ".*:id/ad_close$", "region": "bottom" }
      ]
    }
  ]
}
```

字段：

- `package`：应用包名，`*` 表示通用规则。
- `activity`：Activity 类名正则，`.*` 表示不限制。
- `windowMs`：打开应用后多少毫秒内允许点击。
- `trigger`：触发类型，取值 `splash` 或 `anytime`。
  - `splash`：只在前台启动窗口内生效，用于开屏广告。
  - `anytime`：窗口内容变化或滚动时检查，不受启动窗口限制，用于页面内常驻广告。
- `selectors`：按顺序匹配，命中即点击。
  - `text`：节点文字正则。
  - `desc`：内容描述正则。
  - `viewId`：资源 ID 正则。
  - `region`：`any`、`top`、`topRight`、`bottom`。

## 隐私与合规

- 无障碍服务只在本机读取界面节点，不上传屏幕内容。
- DNS 查询只在本机处理，不记录用户访问历史。
- 项目不破解会员、不修改 App 内容、不绕过付费墙。
- 仅处理广告展示层，开源、非盈利分发。

## 实现要点

### 本地 DNS 过滤的地址设计

DNS 过滤 VPN 有一个容易踩的坑：**DNS 服务器地址不能和 tun 接口自身地址相同**。

如果写成：

```kotlin
.addAddress("10.111.0.2", 32)
.addDnsServer("10.111.0.2")   // ❌ 与本机地址相同
.addRoute("10.111.0.2", 32)
```

内核会把发往 `10.111.0.2` 的包当成“本机地址”直接交给本地协议栈，
根本不会进入 tun，应用也就读不到 DNS 查询，解析器拿到的是
`INTERNAL_ERROR`，随后自动回退到运营商 DNS。

正确做法是让 DNS 服务器使用同网段的另一个地址：

```kotlin
.addAddress("10.111.0.2", 32)   // tun 自身地址
.addDnsServer("10.111.0.1")     // 独立的 DNS 地址
.addRoute("10.111.0.1", 32)     // 把发往该地址的流量导入 tun
```

### 读取 tun 的方式

部分设备/模拟器上 `Builder.establish()` 返回的 fd 处于**非阻塞**模式，
`FileInputStream.read()` 会立即返回 `-1`。若直接 `if (len <= 0) continue`
会造成线程 100% CPU 空转。本项目改用 `android.system.Os.read/write`，
启动时把 fd 显式设为阻塞模式，并对 `EAGAIN` 做退避处理。

## 测试记录

已在 Android 14（API 34）模拟器上验证：

- 无障碍服务可被系统绑定，状态面板正确显示“已开启”。
- 打开模拟开屏广告 App 后，自动点击“跳过”，进入内容页，`skipped_count` 自增。
- 打开本地 DNS 过滤后，`tun0` 建立，系统 DNS 指向 VPN DNS。
- 广告域名（如 `doubleclick.net`、`umeng.com`、`appsflyer.com`）被解析到 `0.0.0.0`，`blocked_count` 自增。
- 正常域名（`baidu.com`、`taobao.com`、`qq.com`）解析与上网不受影响。
- 关闭 DNS 开关后，tun 被销毁，VPN 断开，广告域名恢复真实解析。
- 无障碍线程与 DNS 线程均正常休眠，无空转耗电。

真机验证（vivo V2505A，OriginOS，Android 15）：

- B站开屏广告自动跳过成功，依据其 `count_down` 控件识别。
- 购物平台、Wakeup 等应用的开屏广告自动跳过成功。
- Wakeup 页面底部广告按 `id_ad_close` 自动关闭成功。
- 修复了“按 Activity 类名猜开屏”导致的误点问题：改为只在首次进入前台窗口内扫描、用户操作即终止，应用内子界面不再被误点回退。

## 耗电说明

- 开屏扫描只发生在应用首次进入前台后的数秒窗口内，单次最多点击 3 次，间隔至少 400ms，不随使用次数累积。
- 常驻规则（`anytime`）只在窗口内容变化或滚动时各检查一次，不常驻轮询。
- DNS 过滤为常驻本机解析通道，耗电与开启时长相关，与清除广告次数无关。
- 统计只写入本地计数，开销可忽略。

## 路线图

- [x] Android MVP：开屏跳过 + 本地 DNS + 规则导入 + 统计
- [x] 真机适配：B站、购物平台、Wakeup 验证可用
- [x] 页面内指定广告关闭（`anytime` 规则）
- [ ] 规则录制：用户点一次“跳过”，自动生成规则
- [ ] 规则订阅：从 URL 更新规则，支持版本校验
- [ ] 全设备 DNS：DoH/DoT 服务 + iOS/Windows/路由器配置生成
- [ ] 浏览器扩展
- [ ] 误触保护与调试面板

## 已知限制

- 只支持 Android 8.0 及以上。
- 部分 App 使用 `SurfaceView`/Canvas 绘制广告，无障碍读不到文字，需要后续 OCR 兜底。
- 部分厂商会限制无障碍服务或 VPN，需要用户手动加白名单。
- DNS 过滤只覆盖系统 DNS；使用 HTTPDNS/DoH 的 App 可能绕过。
- 开屏跳过只在应用启动时生效；入口页需要用户操作后才弹广告的应用，可能跳不到，需要单独适配。

## 许可与权利归属

- 本项目代码依据 **GNU GPL v3** 授权，完整条款见仓库根目录 `LICENSE`。
- 版权归作者所有。你可以自由使用、修改、分发，但任何分发或衍生作品必须同样以 GPL-3.0 开源，并保留版权声明。
- 本项目为开源、非盈利项目，不破解任何 App、不修改其内容、不绕过付费墙，仅处理广告展示层。
- 欢迎在遵守 GPL-3.0 的前提下学习、使用、改进本项目。
