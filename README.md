<div align="center">
  <img src="docs/images/icon.png" width="82" height="82" alt="轻递标志" />
  <h1>轻递 · QingDrop</h1>
  <p><strong>把电脑上的文件递到手机，把手机里的文字带回电脑。</strong></p>
  <p>Share files and text between Windows and Android over your local network.</p>
  <p>
    <a href="https://github.com/zhuzhuyan93/QingDrop/releases/latest"><strong>下载安装包</strong></a> &nbsp;·&nbsp;
    <a href="#快速开始">快速开始</a> &nbsp;·&nbsp;
    <a href="#连接排查">连接排查</a> &nbsp;·&nbsp;
    <a href="#从源码构建">从源码构建</a> &nbsp;·&nbsp;
    <a href="CHANGELOG.md">更新记录</a>
  </p>
</div>

<p align="center">
  <img src="docs/images/windows-files.png" width="40%" alt="Windows 端打开共享文件夹，列表中有骑行路线和出行清单" />
  &nbsp;&nbsp;
  <img src="docs/images/android-download.png" width="32.3%" alt="Android 端下载同一份骑行路线，顶部显示进度 100% 和打开按钮" />
</p>
<p align="center"><sub>在 Windows 放入一份骑行路线，在 Android 点下载。两端看到同一份文件列表。</sub></p>

轻递在 Windows 上开一个共享文件夹。手机和电脑接入能互访的局域网，就能双向传文件、复制链接、发送多行文本。文件直接保存在电脑上，无需注册账号，也无需经过云端中转。临时借用其他设备时，可以扫码使用浏览器。

> [!IMPORTANT]
> 请在可信的家庭或办公网络使用。轻递通过 HTTP 传输，连接密码用于限制访问，传输内容仍是明文。请勿将共享端口暴露到公网。

## 下载与安装

| 平台 | 获取方式 | 运行条件 |
| --- | --- | --- |
| Windows | [下载 EXE 1.3.1](https://github.com/zhuzhuyan93/QingDrop/releases/download/v1.3.1/QingDrop-Windows-1.3.1.exe) | Windows 10 或 11 x64，.NET Framework 4.8 和 Edge WebView2 Runtime |
| Android | [下载 APK 1.3.1](https://github.com/zhuzhuyan93/QingDrop/releases/download/v1.3.1/QingDrop-Android-1.3.1.apk) | Android 10 或更新系统，系统 WebView 可用 |
| 手机浏览器 | 在电脑端打开 **连接手机**，用相机扫码 | 无需安装 APK，下载位置和剪贴板权限由浏览器管理 |

[v1.3.1 发布说明](https://github.com/zhuzhuyan93/QingDrop/releases/tag/v1.3.1) · [下载 SHA-256 校验清单](https://github.com/zhuzhuyan93/QingDrop/releases/download/v1.3.1/SHA256SUMS.txt)

Windows 版本未做代码签名。请从本仓库的 Releases 获取文件，核对文件名和摘要后运行。下载页中的 **Source code** 是源码，直接使用请选择 EXE 或 APK。

**从 1.3.0 升级**　电脑右键托盘图标，选择 **退出并停止共享**，再运行新版 EXE。手机直接安装新版 APK。建议两端一起更新，以便下载时暂停列表刷新。

**从 WiFi 共享升级**　先从旧版 Windows 托盘菜单退出，再运行轻递。Android 可用相同签名的新版覆盖安装。原有共享目录和配对记录继续使用，旧下载保留在 `下载/WiFiShare`，新下载写入 `下载/QingDrop`。

## 快速开始

### 1. 在电脑上确认网络

运行 EXE，点右上角 **连接手机**。核对网络名，保留自动生成的六位数字密码，或换成便于输入的 4–32 个字符。点 **确认并开启共享**，等左上角出现 **共享已开启**。

每次识别到不同的网络，轻递都会暂停局域网共享，等你在电脑上重新确认。关闭确认框会保留暂停状态，之后可点首页的 **确认 Wi-Fi** 继续。只有在你信任该网络上所有设备时，才适合关闭密码。

### 2. 在手机上连接

- **使用 Android App**　打开轻递，等它找到电脑，核对名称、输入密码并点 **连接**。下次会优先尝试已配对的电脑。点右上角 **连接设置 → 更换电脑** 可清除当前配对并重新选择。
- **使用浏览器**　电脑确认共享后，再点 **连接手机** 查看二维码和地址。用手机相机扫码，或者把地址完整输入浏览器。二维码只携带访问地址，密码需要另行输入。
- **自动查找没有结果**　选择 **手动填写地址**，输入电脑显示的当前 IPv4 地址。默认端口 `3923` 可以省略。换网后请以电脑上新显示的地址为准。

### 3. 传文件或发文本

| 想做什么 | 怎么操作 |
| --- | --- |
| 从电脑发到手机 | 把文件拖进电脑窗口，或点 **共享文件夹** 放入文件。手机在 **文件** 页点 **下载**。 |
| 从手机发到电脑 | 点 **上传文件**，可多选照片和文档。电脑点 **共享文件夹** 查看原件，也可逐个另存。 |
| 查看下载进度 | Android 顶部显示文件名、百分比和传输量，较长的下载会显示速度。临时断线时可查看重连次数。下载中可取消，失败可重试，完成后点 **打开**。 |
| 复制一段链接或文字 | 在 **文本** 页粘贴或输入，点 **发送**。另一端收到后点 **复制**。电脑支持 `Ctrl + Enter` 发送。 |
| 查看更早的文本 | 有多条记录时，展开 **之前的文本**，按时间选取。界面最多列出最近 20 条，磁盘上的旧记录不会自动删除。 |
| 停止共享 | 关掉窗口后程序仍在托盘中运行。右键蓝色双箭头图标，选 **退出并停止共享**。 |

<p align="center">
  <img src="docs/images/windows-pairing.png" width="40%" alt="桌面端首次进入网络时的确认窗口，可选择是否需要密码及自定义密码" />
  &nbsp;&nbsp;
  <img src="docs/images/android-text.png" width="32.3%" alt="手机的文本页，上方可复制收到的集合信息，下方可粘贴、编辑并发送草稿" />
</p>
<p align="center"><sub>左图为电脑端换网确认，右图为手机端文本传递。截图来自独立测试环境，网络、密码、文件和文本均为示例。</sub></p>

Android App 当前一次下载一个文件，下载完成前请保持应用打开。只有写入完成的文件才会出现在系统下载目录中。浏览器限制剪贴板访问时，可长按文本手动复制或粘贴。

**弱网下载（1.3.1 起）**　网络顺畅时使用单条连接。速度持续偏低或传输中断时，如电脑支持分段且提供了文件版本信息，剩余至少 384 KiB 的文件内容会分成四段并行下载。中断时只重试未写完的部分，每段连续无进展最多重试 5 次。恢复时核对服务器返回的文件版本、字节位置和长度。当前仅在同一次下载任务内自动续传，取消、退出应用、切换电脑或网络后需重新下载。

## 连接排查

先看电脑左上角的状态，再用手机浏览器打开 **连接手机** 中显示的地址。这一步可以区分网络互访问题与 App 自动发现问题。

| 电脑状态 | 含义 | 下一步 |
| --- | --- | --- |
| 仅本机可用 | 没有可用的局域网地址 | 让电脑接入 Wi-Fi，检查是否分配了私有 IPv4 地址 |
| 待确认 Wi-Fi | 当前网络尚未获准共享 | 在电脑点 **确认 Wi-Fi** 并确认访问方式 |
| 共享已开启 | 电脑已在当前局域网地址启动服务 | 用手机浏览器扫码或输入地址测试 |
| 有设备访问 | 最近 15 秒有其他设备以共享账号请求数据 | 这是近期活动提示，不能用来判断设备是否持续在线 |

<details>
<summary><strong>同一 Wi-Fi，为什么手机还是连不上？</strong></summary>

1. 核对当前网络和电脑地址。不要使用上次保存的旧地址，也不要把电脑自己的回环地址 `127.0.0.1` 填到手机里。
2. 如果浏览器能打开，说明手机到电脑的 HTTP 通道可用。部分网络不转发 mDNS，可在 App 里手动填写地址。
3. 如果浏览器打不开，检查电脑是否休眠、是否退出轻递，以及 Windows 防火墙是否允许共享程序在当前可信网络通信。
4. 酒店、访客网络和部分办公 Wi-Fi 会隔离设备。即使网络名称相同，也可能无法互访。可以换到允许设备互访的私人路由器或个人热点再试。

</details>

<details>
<summary><strong>密码变更、下载失败或找不到文件怎么办？</strong></summary>

- **密码变更**　重新打开电脑的 **连接手机** 核对当前密码。若手机还在尝试旧配对，进入 **连接设置 → 更换电脑** 后重新连接。
- **下载中断**　保持应用打开，等待自动重连。若最终提示失败，确认电脑仍在运行、网络没有切换、手机存储空间充足，再点 **重试** 开始新任务。
- **速度很慢**　连接速率不等于文件传输速率。同一 Wi-Fi 下的手机和电脑也会受到无线干扰、丢包和其他设备争用信道的影响。可在路由器附近改用 5 GHz 网络，或让电脑使用网线，减少无线转发。切换网络后请先在电脑上确认新网络。
- **查找文件**　Android 打开系统文件管理器的 **下载 → QingDrop**。浏览器下载请在浏览器的下载记录中查看。电脑以 **共享文件夹** 打开的路径为准。
- **列表没有刷新**　点文件列表右侧的刷新图标。页面在前台时通常每 3 秒检查一次文件和文本。

</details>

## 数据与隐私

轻递由电脑托管共享目录。Android 和浏览器都访问这台电脑，电脑休眠、关机或退出服务后无法继续传输。局域网设备默认拥有共享区的读写权限，请只放入准备共享的内容。

| 数据 | 存放位置与行为 |
| --- | --- |
| 电脑端文件 | 新安装默认在 `%LOCALAPPDATA%\WiFiShare\data\共享文件`，升级保留原设置 |
| 已发送的文本 | 每次发送会在电脑端生成一个文本文件，默认在数据目录的 `texts` 中 |
| 未发送的草稿 | 保留在当前浏览器或 WebView 的本地存储中。轻递不会在后台定时读取剪贴板 |
| 连接设置 | Windows 的本地配置含连接密码，Android 通过系统密钥库加密保存配对密码 |
| 服务范围 | 未确认网络时仅监听本机，确认后增加当前局域网地址。默认端口为 TCP 3923，自动查找使用 mDNS 和上次配对的同网段地址 |

网络变化和密码开关由电脑控制。关闭密码后，允许访问服务的局域网设备均可读写文件和文本。请使用独立的连接密码，勿复用账号密码。更多限制及问题反馈见 [安全说明](SECURITY.md)。

## 从源码构建

在 Windows x64 上安装 Python 3.10 或更高版本。Windows 构建使用 .NET Framework 4.8 的 64 位 C# 编译器。Android 构建使用 JDK 21、Android SDK Platform 36 和 Build Tools 36.0.0，需设置 `JAVA_HOME` 和 `ANDROID_HOME`。

~~~powershell
git clone https://github.com/zhuzhuyan93/QingDrop.git
cd QingDrop

# 按需选择一个目标
python build.py windows --test
python build.py android
python build.py both
~~~

构建结果写入 `dist/`。Windows 首次构建会下载 Copyparty 和 WebView2 SDK，并按 [build.py](build.py) 中的 SHA-256 校验。离线构建可设置 `WIFISHARE_CACHE`，指向已包含校验匹配的 `copyparty.exe`、`copyparty.pyz`、`webview2.zip` 的目录。

Android 默认使用 `.build/` 下生成的本地调试密钥。调试包和发布包签名不同，建议在独立模拟器上安装调试包。自行发布时，用进程环境变量 `WIFI_SIGN_KEY` 指向仓库外的签名文件，用 `WIFI_SIGN_PASS` 提供口令。密钥别名为 `wifishare`。不要提交密钥、密码或运行目录。

### 测试

~~~powershell
# Node.js 18+，验证桌面连接状态不会被本地文件刷新覆盖
node --test tests/status.test.js

# JDK 21，用本机临时 HTTP 服务模拟弱网、断线和文件变化
javac -encoding UTF-8 -d .build tests/DownloadTransferTest.java android/src/local/wifishare/app/DownloadTransfer.java
java -cp .build DownloadTransferTest

# 在临时目录中测试密码、网络确认、监听地址与二维码
python build.py windows --test

# 以下命令仅用于独立的 Android 模拟器
python build.py android
python build.py instrumentation
adb devices
python tests/phone_smoke.py emulator-5554
~~~

Windows 测试需要空闲端口 `3936`。请将示例模拟器序列号替换为 `adb devices` 返回的实际值。Android 测试会安装调试包和测试组件、读写模拟器剪贴板，验证配对、文件上传、12 MiB 文件下载进度、保存位置、逐字节一致性和中文文本传递。

### 代码结构

| 目录 | 职责 |
| --- | --- |
| [windows/](windows/) | C# 启动器、WinForms 托盘窗口、WebView2、网络确认与服务管理 |
| [android/](android/) | Java 客户端、发现与配对、系统文件选择器、下载和剪贴板 |
| [ui/](ui/) | 两端共用的 HTML、CSS、JavaScript 与电脑端设置面板 |
| [tests/](tests/) | 桌面行为测试、状态回归和 Android 端到端测试 |

为保持升级兼容，应用内部保留原 Android 包名、Windows 数据目录和发现协议标识。

## 参与贡献

欢迎提交 [Issue](https://github.com/zhuzhuyan93/QingDrop/issues) 或 Pull Request。报告连接问题时，请注明两端的系统版本、轻递版本、电脑显示的状态，以及手机浏览器能否打开。请遮挡地址、二维码、密码、设备名和真实文件名。修改传输或配对流程时，请附上对应测试结果。

原创代码采用 [MIT 许可证](LICENSE)。Copyparty 与 WebView2 等组件遵循各自的许可，详见 [第三方声明](THIRD_PARTY.md)。
