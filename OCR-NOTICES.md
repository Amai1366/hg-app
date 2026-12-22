# 截图取件码识别：上游来源和授权

这是本项目 Debug / Release 包含的离线 OCR 功能。Demo 不含识别引擎或语言模型。用户主动选择一张截图后，应用在本机下采样、识别并提取候选取件码，由用户核对后才保存条目。应用不会为 OCR 上传截图或识别文本，不会把截图/原始识别文本写入文件或日志。原始图片仍由用户选择的来源管理；如果从网盘选择文件，提供该文件的应用有可能自行联网。仅公开的语言模型被提取到可清理的应用私有缓存。

## 引擎

- [Tesseract4Android 4.9.0 的完整可构建源代码](https://github.com/adaptech-cz/Tesseract4Android/tree/15c534717b1cb58261b58d4e4c1200c7f81f668c)。Apache-2.0，Copyright © Adaptech s.r.o., Robert Pösel and contributors。此绑定承袭 tess-two / Tesseract Tools for Android；Java/JNI 类保留历史包名，不依赖 Google Play 服务或 ML Kit。
- 采用上游发布文档推荐的 JitPack **Standard** (非 OpenMP) 构件：`cz.adaptech.tesseract4android:tesseract4android:4.9.0`。核对的 [AAR](https://jitpack.io/cz/adaptech/tesseract4android/tesseract4android/4.9.0/tesseract4android-4.9.0.aar) 长度为 12,848,454 字节，SHA-256 为 `bce5d6413a1a5ae3d7240033fbbc851ba3217d0a08d9769400e17a077f42cb2a`。源码仓库不提交该 AAR；从源码重建时可按上游说明执行 `:tesseract4android:assembleRelease`。
- [固定版本随附的 JNI/native 源码](https://github.com/adaptech-cz/Tesseract4Android/tree/15c534717b1cb58261b58d4e4c1200c7f81f668c/tesseract4android/src/main/cpp)：Tesseract OCR 5.5.1 (Apache-2.0)、Leptonica 1.85.0 (BSD-2-Clause)、libpng 1.6.48 (PNG Reference Library License)、libjpeg 9f (IJG)。本项目使用的是这些上游组件，并非本项目原创。**This software is based in part on the work of the Independent JPEG Group.**

## 模型

两个 `.traineddata` 文件来自同一个 [tessdata_fast 4.1.0 官方提交](https://github.com/tesseract-ocr/tessdata_fast/tree/65727574dfcd264acbb0c3e07860e4e9e9b22185)，均为未修改的 Apache-2.0 LSTM 模型。它们随包提供，首次使用无需在线下载。加载前按 SHA-256 验证私有缓存或刚解包的字节。

| 模型（原件） | 字节数 | SHA-256 |
|---|---:|---|
| [chi_sim.traineddata](https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/65727574dfcd264acbb0c3e07860e4e9e9b22185/chi_sim.traineddata) | 2,469,156 | `a5fcb6f0db1e1d6d8522f39db4e848f05984669172e584e8d76b6b3141e1f730` |
| [eng.traineddata](https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/65727574dfcd264acbb0c3e07860e4e9e9b22185/eng.traineddata) | 4,113,088 | `7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2` |

上游授权全文收录在 [app/src/live/assets/ocr/licenses](app/src/live/assets/ocr/licenses)；与署名一起打入正式功能包的 `assets/ocr/licenses/`。项目本身的 GPL-3.0 授权不取代上述第三方授权。硬件把模糊数字认错是可能的；请以上游取件页面为准，未识别到的可手动录入或粘贴。

## 可复核的测试

- `gradlew :app:testDebugUnitTest --tests "*ScreenshotImportTest"`：核对发布模型字节，也检查汉字标签识别结果的断词修正不会拼接跨行数字。
- 启动一台可重置的离线测试模拟器后，运行 `gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.hebeu.jw.parcel.ScreenshotOcrDeviceTest`。用例会自己绘制含“取件码”及虚构数字的 PNG，在应用私有缓存内短暂存放，通过本地 FileProvider 走 JNI、双语模型到解析候选码的完整流程，随后清理。另一用例校验拒绝网络或文件 URI。不要以用户的真实快递截图充当测试文件。
