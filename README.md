# 随手译

在安卓手机上打字或说话，译文直接出现在电脑 VRChat 的聊天框里。手机和电脑在同一个局域网即可，电脑上不用装任何东西。

翻译用的是 [PuriPuly](https://github.com/kapitalismho/PuriPuly-heart) 的提示词、请求参数和上下文格式。

## 安装

1. 用手机打开[这个下载链接](https://github.com/Ghroth-follower/suishouyi/releases/latest/download/suishouyi.apk)，下载后点开安装。系统会问是否允许这个来源的应用，选允许。需要安卓 8.0 或更新的版本。
2. 在电脑上打开 VRChat，圆盘菜单 → Options → OSC，确认是 Enabled。
3. 打开随手译。左上角显示“VRChat 在 192.168.x.x”就说明找到了，直接打字。

没找到时，点左上角那行提示，里面有检查步骤，也可以手动填电脑的 IP。

## 绑定自己的 API

设置 → 当前服务，选一个，粘贴密钥，点“测试翻译”。模型直接点选，不用查名字。

| 服务 | 模型 |
| --- | --- |
| 免费（默认，不用密钥） | 哔哩哔哩 Index-Translate |
| DeepSeek | V4.1 Flash（默认）、V4 Pro，或从 DeepSeek 的列表里选 |
| 通义千问（阿里云百炼） | Qwen3.8 Flash（默认）、Qwen3.7 Plus、Qwen4 Max，或从百炼的列表里选 |
| OpenAI | GPT-6 Luna |
| OpenRouter | Gemma 4、DeepSeek V4.1 Flash 或 GPT-6 Luna |
| 其他 | 任何兼容 OpenAI 的接口，包括电脑上的 Ollama。填好地址和密钥，再从它的列表里选 |

密钥只存在手机上，不进备份。打的字会发给所选的翻译服务。

## 语音输入

点输入框右边的话筒，开始说话。第一次用时系统会问是否允许使用麦克风。说完有两种选择：

- 点发送：直接翻译发出。
- 点方块：文字先进输入框，改好再发。

一次最多说 60 秒。识别没成功时，点提示就能重试，不用再说一遍。

由谁来识别，在设置 → 语音识别里选：

| 服务 | 密钥 |
| --- | --- |
| 手机自带 | 不用 |
| DeepSeek | 和翻译共用，按用量付费 |
| 通义千问（Qwen-Audio 3.1 ASR） | 和翻译共用，按用量付费 |
| OpenAI（GPT Transcribe） | 和翻译共用，按用量付费 |
| OpenRouter（Qwen-Audio 3.1 ASR） | 和翻译共用，按用量付费 |
| 硅基流动（SenseVoice） | 单独创建，目前免费。能听中文、粤语、英语、日语和韩语 |
| 其他 | 任何带 `/audio/transcriptions` 的接口，包括自己电脑上的 |

没选过时，翻译用的服务能识别语音就用它，否则用手机自带的。不少国产手机不让别的应用用自带的识别，遇到这种情况就在上面另选一个。

录音只发给所选的识别服务，不存在手机上。

## 上下文记忆

翻译每一句时会带上之前的几句，默认是 10 分钟内的最近 8 句，可以在设置里改。App 关掉再开，记忆还在。点“清空聊天记录和记忆”可以全部忘掉。

## 和 PuriPuly 不一样的地方

- 只知道你自己打的字和说的话，听不到别人说的话。
- 记忆默认更长。PuriPuly 是 60 秒内的 4 句，打字比说话慢，所以放宽了。
- 翻译失败时不会自动发原文，而是让你选“重试”或“发原文”。
- 免费服务的大模型没回应时，等 4 秒才换小模型，PuriPuly 是 2 秒。
- 用 OpenRouter 时，输出上限随句子长度放宽，长句不会被截断。PuriPuly 固定为 100 个 token。

## 自己构建

需要 JDK 21 和 Android SDK 36，SDK 的位置写在 `local.properties` 里（`sdk.dir=...`）。

```
./gradlew :app:assembleRelease
./gradlew :app:testDebugUnitTest :app:lintDebug
```

没有签名文件时，`assembleRelease` 编译出的包装不上，改用 `./gradlew :app:assembleDebug`。

发布用的签名文件 `suishouyi.jks` 和 `signing.properties` 不在仓库里，要另外备份。丢了它们，以后的新版本就不能覆盖安装。

PuriPuly 更新提示词后，用 `tools/reference.py` 重新生成对照数据，再跑一遍测试。

## 许可证

[AGPL-3.0-or-later](LICENSE)。`app/src/main/resources/puripuly` 里的提示词来自 PuriPuly（提交 f4adab3），同样是 AGPL-3.0-or-later。把 APK 发给别人时，也要提供这份源代码。
