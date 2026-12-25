# 第三方软件与素材

本项目自己的代码使用 [GPL-3.0-only](LICENSE)。下列组件及数据仍按各自的原许可提供。这个清单描述的是**公开源码版**，不是对任何旧安装包的许可声明，也不是某个未来 APK 的完整物料清单。

## 仓库直接携带的文件

| 文件 | 来源、许可与说明 |
|---|---|
| `gradlew`、`gradlew.bat`、`gradle/wrapper/gradle-wrapper.jar` | Gradle 9.1.0 的构建工具，不属于应用运行库。保留脚本版权头和 JAR 内的 `META-INF/LICENSE`（Apache-2.0）。JAR 的 SHA-256 与 [Gradle 官方校验清单](https://gradle.org/release-checksums/#gradle-9-1-0) 中 9.1.0 的记录一致。[上游源代码](https://github.com/gradle/gradle/tree/v9.1.0)。 |
| `app/src/live/assets/ocr/tessdata/chi_sim.traineddata`、`eng.traineddata` | 端侧 OCR 使用的简体中文、英文模型来自 [tessdata_fast 4.1.0](https://github.com/tesseract-ocr/tessdata_fast/tree/4.1.0)，不是本项目训练。两份资产按[上游 Apache-2.0](https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/4.1.0/LICENSE) 提供；版本、校验信息和相关许可见 [OCR 专项说明](OCR-NOTICES.md)。这些模型是源码仓库随附的数据，不应被描述为项目自有源码。 |
| `app/src/main/res/drawable-nodpi/ic_launcher_art.png`、`ic_launcher_mono.png` | 项目作者按自己的设计方向，以 AI 辅助生成的抽象图书馆启动图及其单色变体，未使用学校徽章或文字。不将其表述为学校授权标识；此处说明制作来源，不对 AI 辅助作品在各法域的可保护程度作保证。 |
| `tools/kurocat-pet/`（KuroCat 改编源码及构建流程）、`app/src/main/assets/kurocat-pet/`（本地角色渲染包） | [KuroCat](https://github.com/qianyiai/KuroCat/tree/1129f5989c2c2265a78727ef3dec11b15df46c30) 的原生程序化猫形、毛绒着色、猫种配置；Copyright (c) 2026 KuroCat Contributors，MIT。HUE 将相关渲染部分隔离并改为本地校园伴侣交互，无原桌宠全局监听、账号、在线皮肤或第三方角色资产。Three.js 0.187.0（[r187](https://github.com/mrdoob/three.js/tree/r187)）为渲染库，MIT，Copyright © 2010-2026 three.js authors。保留完整许可证正文如下。 |

## 构建时取得、用于应用运行的组件

| 组件 | 声明版本、许可与需保留的材料 |
|---|---|
| AndroidX、Compose、Material 图标 | Compose BOM 2026.02.00 管理 UI、Foundation、Material3、Material Icons Extended 等；另声明 Activity 1.10.0、Core 1.15.0、Lifecycle 2.8.7、Navigation 2.8.5、联网版 Fragment 1.8.4。主要代码和 Google Material 图标为 Apache-2.0；保留各发行制品中的版权及适用 NOTICE。[AndroidX 源代码](https://android.googlesource.com/platform/frameworks/support/)；[Material 图标许可](https://github.com/google/material-design-icons/blob/master/LICENSE)。BOM 是版本约束，不等于所有制品的实际解析版本。 |
| ZXing Core 3.5.3（本地忙闲二维码） | 仅用 Maven 构件 `com.google.zxing:core:3.5.3` 的 QR 编解码及图像二值化，未使用 Android 扫码 SDK 或外部联网服务。Apache-2.0；[固定版本源代码](https://github.com/zxing/zxing/tree/zxing-3.5.3/core)、[上游许可](https://github.com/zxing/zxing/blob/zxing-3.5.3/LICENSE)。本版随附 app/src/main/assets/third_party/ZXing-LICENSE.txt。 |
| Kotlin 运行库与 kotlinx | Kotlin 插件版本为 2.3.21；声明 Coroutines Android 1.9.0、Serialization JSON 1.7.3、Immutable Collections 0.5.2。以上主要库采用 Apache-2.0。实际运行库和传递依赖以构建解析结果为准，不能把编译器版本当作全部运行库的版本。[Kotlin](https://github.com/JetBrains/kotlin)；[kotlinx](https://github.com/Kotlin)。 |
| OkHttp、Okio 与 Public Suffix List | [OkHttp 4.12.0](https://github.com/square/okhttp/tree/parent-4.12.0) 及其网络 I/O 依赖 [Okio](https://github.com/square/okio) 的主要代码采用 Apache-2.0。OkHttp 内的 `okhttp3/internal/publicsuffix/publicsuffixes.gz` 是按 **MPL-2.0** 分发的列表数据；保留同目录 `NOTICE`，并为所分发版本的列表及修改提供或指明其对应源码的获取方式。不要以不断更新的最新列表替代发行快照。[列表项目](https://github.com/publicsuffix/list)；[MPL-2.0](https://www.mozilla.org/MPL/2.0/)。 |
| Tesseract4Android 与图像处理依赖（含截图识别的版本） | [Tesseract4Android 4.9.0](https://github.com/adaptech-cz/Tesseract4Android/tree/4.9.0)，通过 JitPack 取得；Apache-2.0，Copyright 2019 Adaptech s.r.o., Robert Pösel。该版[上游清单](https://raw.githubusercontent.com/adaptech-cz/Tesseract4Android/4.9.0/README.md)列明 Tesseract 5.5.1、Leptonica 1.85.0、libjpeg 9f、libpng 1.6.48，它们各按自己的许可分发。引擎、模型与 JNI/图像库的具体来源和适用条款见 [OCR 专项说明](OCR-NOTICES.md)，不能把整套原生库一律标成 Apache-2.0。 |

Libjpeg 归属声明：**This software is based in part on the work of the Independent JPEG Group.**

[Apache License 2.0 正文](https://www.apache.org/licenses/LICENSE-2.0)。分发实际材料时随附所需的许可证副本、版权和 NOTICE；本表中的链接是索引，不替代随附义务。

## 仅用于构建或测试

宠物 WebGL 包的锁定开发构建工具 esbuild 0.25.12（MIT）仅供构建，不作为独立的应用运行时代码分发。Android Gradle Plugin 8.13.2、Kotlin Gradle / Compose / Serialization 插件 2.3.21 供构建使用。单元测试使用 [JUnit 4.13.2（EPL-1.0）](https://github.com/junit-team/junit4/blob/r4.13.2/LICENSE-junit.txt) 和 MockWebServer 4.12.0（随 OkHttp，Apache-2.0）。不因构建脚本列有这些工具就将其算作应用运行时代码。

## 旧版本与第三方服务

旧开发版本选用过 Mochi Compose / Mochi Icons 0.5.0 和 Google ML Kit 中文文字识别；这两组依赖不属于本公开版的分发范围。公开版 UI 使用项目中的 Compose 组件，OCR 使用上列 Tesseract 实现。不要沿用旧安装包，也不要用本清单为旧版本中的 Liquid Glass、图标或 ML Kit 重新授权。

旧校园卡联网适配、相关协议与测试材料不随本版发布；旧版提及的牧野生活、湖院通、DumpTime/yxy、YXYtools 不列为本版运行库。原宿舍用电服务商的联网适配同样不在本版内。以上是实现边界，并非对上游代码或平台准入的许可意见。本项目不代表学校，也不授予访问第三方服务或公开用户数据的权利。

## 面向 APK 发布者的核查

1. 为待发的实际变体生成解析后的运行时依赖清单，记录上游版本、源码修订、校验值、变更与法律通知。检查最终 APK 的 DEX、原生库、模型、数据、许可证及 NOTICE；确认没有旧实现或被构建过滤规则剥离的必需文本。
2. 对准备分发的**那个 APK**归档完整的对应源码：应用源码、构建和安装所需脚本/接口定义、编入的非系统组成部分的必要源码、实际补丁及相应模型或数据的固定来源。二进制库、AAR 的下载链接、依赖坐标或不断变化的主分支不能代替这些源码。对仅测试的工具和系统库，按许可证定义分别处理。
3. 通过网络发布 APK 时，在 **每个 APK 下载位置旁边**清楚说明从哪里可免费取得同版完整对应源码；链接应长期可用，若使用另一服务器也应确保等效访问。GitHub 和 Gitee 应指向同一发布版本。通常应让用户能自行构建并用自己的密钥安装，而不是交付生产私钥；如随受限用户产品交付，还须核对适用的安装信息义务。详见 [GPLv3 第 1、6 条](https://spdx.org/licenses/GPL-3.0-only.html)。

这份说明不是已经发布 APK 的证明。只有完成对实际发布物的核查，才可将它与相应版本的源码一起发布。


## 校园伙伴运行时直接携带的 MIT 许可

### KuroCat（本项目改编了猫形、毛绒着色及渲染逻辑）

MIT License

Copyright (c) 2026 KuroCat Contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

### Three.js 0.187.0

The MIT License

Copyright © 2010-2026 three.js authors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in
all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
THE SOFTWARE.
