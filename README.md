# RunMate Lite

免 root 的操场轨迹模拟器。把自己注册成系统「模拟位置信息应用」，然后每秒向系统写一个 GPS 坐标，让本机位置沿标准 400 m 跑道匀速移动。

- **不需要 root**，不做任何注入 / hook / Xposed
- **不申请联网权限**——代码里没有 INTERNET，不上传任何数据
- 不改传感器：步频由使用者手动摇手机产生，App 只负责用震动打拍子并记步数
- 到 2.02 km 自动停止

## 构建

### 方式一：GitHub Actions（本机不用装 SDK）

1. 新建一个 GitHub 仓库，把本目录全部内容推上去
2. Actions 会自动跑（或手动点 `build` → `Run workflow`）
3. 跑完后在页面的 **Artifacts** 里下载 `RunMateLite-apk`
4. 解压得到 `app-release.apk`

### 方式二：本机构建

需要 JDK 17 + Android SDK（platform 35、build-tools 35.0.0），约 1 GB。

```powershell
# 环境变量
[Environment]::SetEnvironmentVariable("ANDROID_HOME","C:\Android","User")
[Environment]::SetEnvironmentVariable("JAVA_HOME","C:\jdk17","User")

sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0"
sdkmanager --licenses

gradle assembleRelease
```

产物：`app\build\outputs\apk\release\app-release.apk`

## 安装与授权（顺序不能反）

1. 装 APK
2. 打开 App，点 **①** → 跳到开发者选项 → 找到「**选择模拟位置信息应用**」→ 选 **RunMate Lite**
   - 如果开发者选项还没开：设置 → 关于手机 → 连点「版本号」7 次
3. 点 **②** → 允许忽略电池优化（否则后台会被杀）
4. 首次点「开始」时授权定位；Android 13+ 还会问通知权限
5. 建议顺手：系统设置里把本应用电池设为「无限制」，最近任务里给它上锁

## 参数

| 参数 | 默认 | 说明 |
|---|---|---|
| 中心纬度 / 经度 | 41.9263080 / 123.4019255 | 操场中心（WGS-84，**不要填 GCJ-02**）|
| 速度 | 8.0 km/h | 换算 7'30"/km，落在常见配速区间中部 |
| 目标里程 | 2020 m | 比 2 km 多 1% 余量，防止对方算得比我们少 |
| 道次 | 2 | 1–8，影响每圈周长 |
| 步频 | 140 spm | 震动节拍用，140 对应 429 ms 一拍 |
| 顺时针 | 开 | 关掉则逆时针 |
| 接管 network provider | 关 | 打开会让高德/WiFi 融合定位也吃我们的坐标，个别机型可能反而异常 |

## 怎么用（跑步流程）

1. 打开校园跑 App，确认定位已经在操场
2. 回到 RunMate Lite → 点「开始」
3. 回校园跑 App → 开始跑步 → 刷第一次脸
4. 手机装进布袋/厚袜，**跟着震动一下摇一下**（每秒约 2.3 次）
5. 约 15 分钟后里程到 2 km，RunMate Lite 自动停
6. 刷第二次脸，看结果

刷脸那一刻本应用会**震动三次长**提醒（检测到相机被占用）。

## 界面读数

- `已跑 x.xx km · 配速 7'30"`：轨迹引擎的实时状态
- `步数 1290 / 应有 1290（偏差 +0%）`：实际摇的步数 vs 按步频应有的步数。**偏差超过 ±8% 要调整摇的力度**，否则步频和里程会对不上。

## 常见问题

| 现象 | 原因 | 处理 |
|---|---|---|
| 位置完全不动 | 没被选为模拟位置应用 | 重新走第 2 步 |
| 位置动了但地图上在别处 | 中心坐标填错，或填了 GCJ-02 坐标 | 填 WGS-84 原始经纬度 |
| 跑了 1 分钟就停 | 目标里程填太小 | 检查目标里程 |
| 后台跑一会儿就断 | 电池优化杀了服务 | 第 3 步 + 电池设「无限制」 |
| 步数涨得比应有快/慢 | 摇的频率不对 | 跟着震动节拍摇，不要凭感觉 |
| 里程不动但步数在涨 | 服务没起来（provider 未添加） | 见日志 `adb logcat -s RunMateLite` |

## 代码结构

```
MainActivity.kt        参数界面、权限、启动/停止
MockLocationService.kt 前台服务，1 Hz 写 setTestProviderLocation
TrackGeometry.kt       400 m 跑道折线（直道 84.39 + 弯道 R36.5），8 条道
RouteEngine.kt         速度三段式、横向漂移、噪声、丢点、里程
CadenceTicker.kt       震动节拍 + 步数
CamWatcher.kt          相机被占用 → 震动提醒刷脸
Prefs.kt               配置持久化 + 界面事件总线
```

## 设计说明（为什么轨迹不像机器）

| 真人特征 | 实现 |
|---|---|
| 每圈不重合 2–6 m | 横向漂移 `0.35·sin(t/137) + 0.18·sin(t/53+1.7) + 游走` |
| 起步要加速 | 前 18 s 平滑加速到巡航速度 |
| 越跑越慢 | 最后 30 s 降到 6.5 km/h |
| 速度有起伏 | 巡航段叠加 4% 慢漂移（周期 37 s）|
| 采样不精确 | 1000 ms ± 120 ms |
| GPS 会丢点 | 每 380–425 m 故意漏一帧 |
| 位置有噪声 | 平滑随机游走 ±0.4 m |
| 起点不在线上 | 起跑线随机偏移 −8 ~ +25 m |
