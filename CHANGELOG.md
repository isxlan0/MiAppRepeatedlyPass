# 更新日志

最新版本放在最前面。发布新版本时，在顶部增加版本段落，同时提高版本号和 versionCode；更新内容使用 Markdown 编写，小节标题使用三级标题。

## 1.2.6
versionCode: 10026

### 清理：移除验证无效的 hook 与诊断日志

- 移除 system_server 侧 getInstalledPackages / getInstalledPackagesAsUser hook：
  日志证实返回的 PackageInfo 已带正确自定义名（微信 997/998/999 全部命中），
  但应用管理（com.miui.appmanager）客户端另走内部缓存，该 hook 无实际效果。
- 移除客户端 ApplicationInfo.loadLabel / ApplicationManager.getApplicationLabel hook
  及其名称缓存：同样未影响应用管理列表，逐行 RPC 查询纯属浪费。
- 移除排查期的高频日志（installed pkg / loadLabel no custom / recent task label /
  resolveActivity / queryIntentActivities），避免 verbose 日志刷屏。
- 保留并只保留已验证生效的链路：桌面图标名（native）、最近任务、
  应用详情页、系统设置应用列表。

## 1.2.5
versionCode: 10025

### 修复：应用管理列表补 hook getInstalledPackagesAsUser

- 日志确认 system_server 侧 getInstalledPackages hook 命中（patched=347），
  但 AppManager 通过反射调用的是 getInstalledPackagesAsUser，补 hook 该方法名。

## 1.2.4
versionCode: 10024

### 诊断：应用管理列表名称仍显示数字后缀

- 在 getInstalledPackages hook 与客户端 loadLabel hook 增加详细日志
  （MiAppXSpace: installed pkg=... user=... label=... / loadLabel no custom ...），
  用于定位应用管理列表为何仍取到数字后缀而非注册表自定义名。

## 1.2.3
versionCode: 10023

### 修复：应用管理（AppManager）列表名仍是活动名

- 反编译 com.miui.securitycenter 的 AppManagerMainActivity / ManageFragment 确认：
  应用管理列表用 getInstalledPackagesAsUser(64, user) 枚举包，再对
  PackageInfo.applicationInfo.loadLabel() 取名；此前只 hook 了
  getApplicationInfo/getActivityInfo/getPackageInfo，未覆盖 getInstalledPackages，
  导致列表拿到原始 label（活动名）。
- system_server 侧补 getInstalledPackages hook：把返回列表中分身 PackageInfo
  复制后替换 applicationInfo 为自定义名，避免污染服务端缓存。
- 与 1.2.2 的客户端 loadLabel/getApplicationLabel hook 形成双保险。

## 1.2.2
versionCode: 10022

### 修复：最近任务与设置应用列表名称未同步

- 最近任务（recents）的 TaskDescription.setLabel 之前用的是数字后缀方案（京东5），
  现改为优先读注册表自定义名（东哥放过我），无自定义名时才回退数字后缀。
- 设置/应用管理列表走的 ApplicationInfo.loadLabel 与 PackageManager.getApplicationLabel
  此前未在客户端进程 hook；现补上，通过 query-name RPC 查自定义名并做 1.5 秒缓存，
  避免逐行 Binder 开销。详情页原本正确，本次让列表页与详情页一致。

## 1.2.1
versionCode: 10021

### 全面代码审查修复（稳定性 / 兼容性 / 性能）

- **性能**：Security_is_xspace_user_id 对模块固定槽位 994-999 直接返回 true，
  去掉桌面重启风暴期数百次同步 Binder 查询，消除改名后重启桌面卡顿；同步修复
  native status 偶发漏 996。
- **兼容**：DexModel 接受 DEX 041（Android 12+/SDK 37 系统 DEX 格式），
  避免 framework 适配被误拒。
- **并发**：native 日志加 mutex 防止多线程互相截断；bundle_private_badge 的
  original 指针改原子发布 + call_once，去掉 abort 改安全降级；dart_badge
  native_status 临时文件名加入 tid 防并发冲突。
- **缓存**：owner/custom 名称缓存从仅 inode 改为 (dev,ino,mtime,size) 四元组，
  原地重写 TSV 也能即时刷新。
- **自愈**：native 扫描瞬时拒绝改为有界重试（前 3 次视为 Pending），
  避免一次 guard 冲突永久禁用图标改名。
- **Java**：rename 命令纳入 profile-control.lock 保护，消除并发写注册表丢更新；
  remove PACKAGE 999 不再因所有权校验恒失败；分身编号口径统一（1001-id）；
  getUserBadgedLabel 补参数校验；Reflect.box 补全所有原始类型；SecurityUi.async
  增加 after 回调异常保护。
- **脚本**：service.sh 的 inotifyd 监听路径改为跟随实际注册表目录（兼容旧版升级
  保留的 miapp_instances）；模块描述文案更新为 6 个分身；customize.sh 数据目录
  初始化逐条检测失败、restorecon -R 覆盖锁文件；build_native.py 确保 module/bin 存在。
- **测试**：native_titles_test 及路由测试覆盖扩展到全部六个槽位 994-999。

## 1.2.0
versionCode: 10020

### 修复：995/996 图标名称不生效（真正根因）

- 桌面 `_resolveActivityLabel` 会先试 owner 资源、失败才走 `LauncherApps(user)`；
  用于强制分身走第二条路径的 `prefer_clone_labels` 只覆盖 997..999。
- 994/995/996 因 `user-997` 无符号下溢被判为"非分身"，回落 owner APK 资源，
  屏幕始终显示原应用名，与 title/label、profileBadge 均无关。
- 判定范围由 `997..999` 扩展为 `994..999`，六个槽位统一走 LauncherApps(user)。

## 1.1.9
versionCode: 10019

### 诊断

- MiAppDisplay 日志改为 Hooks.log（落 LSPosed verbose 文件），避免 logcat main
  环形缓冲区被开机日志冲掉。

## 1.1.8
versionCode: 10018

### 修复：补齐 LauncherApps resolve 路径

- 桌面原生解析层实际调用 LauncherAppsService.getActivityList（此前只 hook 了
  getLauncherActivities，未命中），现一并 hook getActivityList / getShortcutConfigActivities /
  resolveActivity，并输出 MiAppDisplay 命中日志。

## 1.1.7
versionCode: 10017

### 诊断与修复

- system_server 侧 getLauncherActivities / queryIntentActivities hook 增加命中日志（MiAppDisplay），
  定位桌面原生解析层的真实 label 来源。

## 1.1.6
versionCode: 10016

### 修复：扩展槽位（应用5/6）桌面图标名不生效

- system_server 侧新增 `queryIntentActivities` hook：桌面原生解析层（Rust）通过该 binder
  方法拿应用名并持久化回数据库，此前未 hook，导致 995/996 图标名被写回“京东/微信”。
- 系统侧 label 一律优先读注册表自定义名（name.<id>.<pkg>），数字后缀仅作兜底。
- 清空 labelRes，确保 nonLocalizedLabel 生效。

## 1.1.5
versionCode: 10015

### 修复与改进

- **修复扩展槽位（应用5/6，即 996/995）改名不生效**：桌面图标标题 hook 里的 `tag==1` 过滤只匹配系统原生分身流程创建的图标，模块为扩展槽位新建的图标携带不同的 item 类型，被整段跳过，导致微信、京东等所有应用在 996/995 槽位的自定义名无法上屏（应用2/3/4 不受影响）。现在仅按槽位范围 994–999 匹配，依靠 package+user 精确键防止误伤。
- **改名实时写入桌面数据库**：`rename` 命令现在同步把自定义名写入桌面 `favorites.title`（仅 997–999 老槽位历史上有此数据），新建槽位改名后同样持久化，重启桌面不再回退为原始名。
- 新增 `set-title PACKAGE USER TITLE` 命令，可单独修复指定分身图标的桌面标题。
- 新增文件级标题诊断日志（`/data/user_de/0/com.miui.home/files/miapp-titles.log`），logcat 缓冲区滚动不再丢失 hook 证据。

## 1.1.4
versionCode: 10014

### 修复与改进

- **修复扩展槽位 996/995/994 分身名与角标不生效**：原生标题替换此前受 `Security_is_xspace_user_id()` 门槛限制，而 MIUI 系统仅认可自带槽位 997/998/999，对模块扩展的 996/995/994 返回 false，导致这些槽位的图标标题被整段跳过——京东5/京东6 只显示原始「京东」，无编号也无自定义名。标题替换改为信任模块自身槽位范围 994–999，不再依赖系统 XSpace 判定。

## 1.1.3
versionCode: 10013

### 修复与改进

- **改名改为事件驱动 + 立即重启桌面**：实测桌面会把图标标题缓存在渲染层，仅重写 TSV 不会刷新显示，只有桌面进程重启才生效——这也是原先 15s/3s 轮询"没有效果"的根因。改用 `inotifyd` 监听注册表目录（create/move 事件），改名写入 `clones.properties` 后立即重建 TSV 并 `force-stop` 桌面使其重载。空闲时零轮询、零开销，改名即时生效。
- **修复三处 UI 仍显示默认分身名**：分身详情页「启动 微信N」、分身管理列表、选择应用对话框原本写死调用 `CloneSlots.label()`（微信N），从未读取注册表自定义名。`instances` RPC 现在一次性返回该应用的全部自定义名，三个界面统一改用，无自定义名时才回退到数字编号。
- `inotifyd` 按文件名过滤（仅 `clones.properties`），`flock` 去抖，避免 hook.status 等写入导致无谓重启。
- 重命名输入框提示文案改为「保存后立即生效」。

## 1.1.2
versionCode: 10012

### 修复与改进

- 扩展 `instances` RPC 返回自定义名映射，`CloneSlots.display()` 统一回退逻辑。
- root 服务同步周期由 15s 降为 3s（后被 1.1.3 的事件驱动方案取代）。

## 1.1.1
versionCode: 10011

### 修复与改进

- **重命名功能架构重做**：实测发现该 LSPosed 分支不会向桌面进程（com.miui.home）注入任何 Java 模块（HyperCeiler 同样如此），原"桌面广播写配置"方案在实机不可达。改为：UI → 系统 RPC → 注册表（system_server 可写）→ root 服务循环（15s 周期）同步生成桌面标签文件 → 原生层自动重载，约半分钟内生效。
- 修复自定义名称文件属主错误（原来固定 fallback uid 1000，桌面进程读不了；改为继承桌面目录属主）。
- CLI 新增 `sync-names` 命令；`rename` 改为注册表+立即同步。
- 重命名无需再重启桌面。

## 1.1.0
versionCode: 10010

### 新功能
- 支持自定义分身名称：「个性设置 → 分身管理」页新增"重命名分身"，桌面图标与最近任务标题使用自定义名称（不再强制追加编号），清空保存即恢复默认名称。
- 配置存储于 `/data/user_de/0/com.miui.home/files/miapp-custom-names.tsv`，由桌面进程写入（广播协议 + token 校验，仅接受系统 UID 调用方）。
- CLI 新增 `rename PACKAGE USER [NAME]`（NAME 留空恢复默认）。

### 修复
- 「个性设置」页底部"最多创建 N 个分身"提示文案未跟随 6 分身上限的问题。

## 1.0.9
versionCode: 10009

- 分身数量上限从 3 个扩展到 6 个：新增模块槽位 996（应用5）、995（应用6）、994（应用7）。
- quota Hook 的 legacy 扫描改为排除模块自有槽位，避免新槽位被重复计入上限。
- 原生桌面标题识别范围从 997–999 扩展到 994–999。
- 更新模块描述与分身编号文档。

## 1.0.8
versionCode: 10008

- 修复了分身APP部分权限无法给予的bug
- 修复了授权登录回调异常的bug

## 1.0.7
versionCode: 10007

- 再次尝试优化规则，尝试适配更多机型

## 1.0.6
versionCode: 10006

- 尝试优化规则，尝试适配更多机型

## 1.0.5
versionCode: 10005

- 修复桌面动态扫描BUG。
- 修复打开时显示未激活BUG。
- 新增状态提示
- 移除 LSP 模块页面中过时的“已知问题”说明。

## 1.0.4
versionCode: 10004

- 新增Magisk模块与XP模块的动态扫描支持
- 新增挂载前的系统库检查
- 修复 Xiaomi 15 Ultra OS4.0.4.0.XOACNXM 安装失败的问题。
- 安装日志增加设备、系统、Root、LSPosed 和模块版本完整诊断。
- 迁移至 libxposed API 102，不再支持 legacy，升级后需重启。
- 应用内显示激活状态、框架版本和 API；模块简介动态显示运行状态或失败原因。

- 该版本存在非常多BUG，请不要使用

## 1.0.3
versionCode: 10003

- 移除安装器对 Hybrid Mount 的强制检查，可自由使用其他元模块。

## 1.0.2
versionCode: 10002

- 修复分身通知管理，并接入系统设置作用域。
- 修复分身搜索、权限管理及相关页面的跳转。

## 1.0.1
versionCode: 10001

- 安装时扫描当前 ROM，自动生成 Java 方法、资源和原生库的适配配置。
- 完善自动适配、安装步骤和设备反馈说明。

## 1.0.0
versionCode: 10000

- 发布 MiApp XSpace，统一模块 ID 与 Hook APK 包名。
- 在系统自带分身之外提供两个分身位置。
- 增加独立的模块关于页面。
