# HUE 助手 v13 安装包对应源码

**1.2.9-open（versionCode 13）**，源码精确提交 `5d9acfff3c7b4e84d958aef58b5df7063ecb8fc5`，GitHub 标签 `v13`。APK 48,315,870 字节，SHA-256 `a60a4f92a7ec20bde7c643d9f9d38d8fb9736117958b40fb1cecf9cc9cdeca61`。

获取两份源码（普通用户只需 APK）：
1. [GitHub v13 应用源码](https://github.com/Amai1366/hg-app/tree/v13) · [Gitee 对应提交](https://gitee.com/YJAmai/hg-app/tree/5d9acfff3c7b4e84d958aef58b5df7063ecb8fc5)。
2. [GitHub 对应依赖源码 ZIP](https://github.com/Amai1366/hg-app/releases/download/v13/hg-v13-dependency-sources.zip) · [Gitee 对应依赖源码 ZIP](https://gitee.com/YJAmai/hg-app-releases/releases/download/v13/hg-v13-dependency-sources.zip)。32,904,264 字节，SHA-256 `4706ab519b4266bd4837534f031f7637ed9e33778e328863f024451f1302119d`。包含原已核验依赖、ZXing Core 3.5.3 源码 JAR 与构建 POM、许可/NOTICE，及 Three.js 0.187.0 npm 源包与固定锁文件完整性证明。

实际 releaseRuntimeClasspath / SDK 依赖清单 127 项，其中 89 个有实际制品哈希，逐项与源码配套包清单吻合。KuroCat 改编源码和构建脚本、MIT 许可、Three.js 固定版本由应用源码包含，见 [tools/kurocat-pet](tools/kurocat-pet/README.md)。OCR 语言模型和原生依赖保持已核验原版本。APK 经逐项验证包含开源伙伴素材、必要许可、20 个原生库与两份语言模型；不包含本机私有角色图、未获授权的宿舍联网查询实现、密钥、个人数据。

正式构建：

```sh
./gradlew :app:assembleRelease -PreleaseVersionCode=13 -PreleaseVersionName=1.2.9-open '-PupdateManifestUrls=https://github.com/Amai1366/hg-app/releases/latest/download/version.json,https://gitee.com/YJAmai/hg-app-releases/raw/master/version.json' '-PparcelGateways=[]' '-PserviceBaseUrl='
```

JDK 17，Android SDK 36、固定 Gradle Wrapper。自建 APK 使用自己的签名证书，不能覆盖不同签名的正式版。生产私钥不随源码分发。配套 ZIP 中 README 和 SHA256SUMS 提供详细依赖、构建及校验说明。

---

## 以下为历史 v5 安装包对应源码记录

适用安装包：**1.2.1-open，versionCode 5**，发布标签 `v5`。最终签名 APK 的 SHA-256 见相同标签发布页及其校验清单。以下仅对应这个 APK，不对应旧版或未发布的主分支。

## 获取这版源码：两份一起下载

1. **应用源码、素材和构建脚本**：[v5 标签的源码树](https://github.com/Amai1366/hg-app/tree/v5) · [下载 v5 应用源码 ZIP](https://github.com/Amai1366/hg-app/archive/refs/tags/v5.zip)。其中包括本项目的修改、Gradle Wrapper 和两份原版 OCR 语言模型。
2. **依赖源码配套包**：[下载 hg-v5-dependency-sources.zip](https://github.com/Amai1366/hg-app/releases/download/v5/hg-v5-dependency-sources.zip)。包含以下 87 个 Maven 源码包、各实际 AAR 原有的 Android 资源/清单和混淆配置、依赖所附法务文本、AndroidX graphics-path 的 C++/CMake、Tesseract 的生产源码和构建文件、OkHttp 的可编辑后缀表与生成工具。该配套包共 27,586,862 字节，SHA-256：`b913ad4757f206fbd96b4f7f03c7be3e94e0cce02d292b573d96562b8964a0a9`。两份源码均免费，不要求拥有 GitHub 账户；镜像分发 APK 时也应在下载按钮旁提供等效的源码入口。

## 自行构建和安装

准备 JDK 17、Android SDK Platform 36、Build Tools 35.0.0，并按照 [README](README.md) 设置 SDK 位置。获取标签 `v5` 后，从仓库根目录运行：

```sh
./gradlew :app:assembleRelease -PreleaseVersionCode=5 -PreleaseVersionName=1.2.1-open '-PupdateManifestUrls=https://github.com/Amai1366/hg-app/releases/latest/download/version.json,https://gitee.com/YJAmai/hg-app-releases/raw/master/version.json' '-PparcelGateways=[]' '-PserviceBaseUrl='
```

在 PowerShell 中用 `.\gradlew.bat` 代替 `./gradlew`。Gradle 首次运行会下载所声明的构建工具和库；这不是无需 SDK/网络的完整工具链镜像。产生 `app/build/outputs/apk/release/app-release-unsigned.apk`；若需安装，可用 Android Build Tools 的 `zipalign` 和 `apksigner` 以自己的密钥签名。自签名不能覆盖不同证书的已安装应用；请在独立设备/用户配置中测试，避免卸载造成数据丢失。发行私钥不属于源码。同样的源码不表示不同构建环境或签名可以生成逐字节相同的 APK。

## 已核对的特殊组件与数据

- **AndroidX Graphics Path 1.0.1**：[AOSP 的固定源码树（8a05a22）](https://android.googlesource.com/platform/frameworks/support/+/8a05a22af450d589ef911d772a001a49dcb05b71/graphics/graphics-path/)，包括 JNI、CMake、版本脚本、Manifest 和 Gradle 配置。Maven 源码 JAR 本身不含这些 C++ 文件，因此已单独归档。
- **Tesseract4Android Standard 4.9.0**：[固定提交 15c5347 的构建源码](https://github.com/adaptech-cz/Tesseract4Android/tree/15c534717b1cb58261b58d4e4c1200c7f81f668c)；[随同一提交提供的原生库源码](https://github.com/adaptech-cz/Tesseract4Android/tree/15c534717b1cb58261b58d4e4c1200c7f81f668c/tesseract4android/src/main/cpp)。包括 Tesseract 5.5.1、Leptonica 1.85.0、IJG libjpeg 9f 和 libpng 1.6.48。配套包提供该构件的产品源码与使用的构建输入，不需要上游的示例照片、测试图片或示例应用来构建本项目。这一部分的许可、署名及原生构建参见 [OCR-NOTICES.md](OCR-NOTICES.md) 和随包说明。
- **内置语言模型**：原版 [tessdata_fast 4.1.0（6572757）](https://github.com/tesseract-ocr/tessdata_fast/tree/65727574dfcd264acbb0c3e07860e4e9e9b22185)，[简体中文原件](https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/65727574dfcd264acbb0c3e07860e4e9e9b22185/chi_sim.traineddata)、[英文原件](https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/65727574dfcd264acbb0c3e07860e4e9e9b22185/eng.traineddata) 均已包含在应用源码的 `app/src/live/assets/ocr/tessdata/`。校验值和许可证见 OCR 专项说明。
- **OkHttp 4.12.0 的 Public Suffix List**：[PSL 原始规则快照 a312abe](https://github.com/publicsuffix/list/blob/a312abe0e11421aff8fe909a5e02f36b7c5d28de/public_suffix_list.dat)、[OkHttp 固定提交 4984568 所用的同一原件](https://github.com/square/okhttp/blob/4984568367caaf359b82c452bd28b5e192824d1c/okhttp/src/test/resources/okhttp3/internal/publicsuffix/public_suffix_list.dat)。配套包的 `extras/psl/` 保留可编辑的完整 `.dat`、生成工具、原许可证及离线比对脚本。由此原件重新生成的 41,394 字节 gzip 与 APK 中实际数据一致（SHA-256：`9af43e9995ec749e7a30eec4e5a87770d7e2027847084a07cca82060eff0c791`）。不要用当天最新的列表替代这个历史版本。

## Release 实际依赖与固定源码

依据本次 Gradle `releaseRuntimeClasspath` 和 Android Gradle Plugin 的 `sdkDependencies.txt` 交叉核对；不是把声明版本当作解析结果。共 **88** 项有实际制品和 SHA-256，逐项核对了构建缓存制品。表中 Maven 项指向所用版本的上游源码分类包，而不是 AAR/JAR 的可执行版本。9 个 Kotlin 扩展/兼容坐标已经把实现迁入主库，所发制品无 class、相应源码包无源码是预期结果。JDK、Android SDK、测试依赖和发布私钥不在应用依赖清单中。

| 实际坐标 | 版本 | 精确上游源码 |
|---|---|---|
| `androidx.activity:activity` | 1.10.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/activity/activity/1.10.0/activity-1.10.0-sources.jar) |
| `androidx.activity:activity-compose` | 1.10.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/activity/activity-compose/1.10.0/activity-compose-1.10.0-sources.jar) |
| `androidx.activity:activity-ktx` | 1.10.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/activity/activity-ktx/1.10.0/activity-ktx-1.10.0-sources.jar)（无 class 的兼容项） |
| `androidx.annotation:annotation-experimental` | 1.4.1 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/annotation/annotation-experimental/1.4.1/annotation-experimental-1.4.1-sources.jar) |
| `androidx.annotation:annotation-jvm` | 1.9.1 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/annotation/annotation-jvm/1.9.1/annotation-jvm-1.9.1-sources.jar) |
| `androidx.arch.core:core-common` | 2.2.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/arch/core/core-common/2.2.0/core-common-2.2.0-sources.jar) |
| `androidx.arch.core:core-runtime` | 2.2.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/arch/core/core-runtime/2.2.0/core-runtime-2.2.0-sources.jar) |
| `androidx.autofill:autofill` | 1.0.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/autofill/autofill/1.0.0/autofill-1.0.0-sources.jar) |
| `androidx.collection:collection-jvm` | 1.5.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/collection/collection-jvm/1.5.0/collection-jvm-1.5.0-sources.jar) |
| `androidx.collection:collection-ktx` | 1.5.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/collection/collection-ktx/1.5.0/collection-ktx-1.5.0-sources.jar)（无 class 的兼容项） |
| `androidx.compose.animation:animation-android` | 1.10.3 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/compose/animation/animation-android/1.10.3/animation-android-1.10.3-sources.jar) |
| `androidx.compose.animation:animation-core-android` | 1.10.3 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/compose/animation/animation-core-android/1.10.3/animation-core-android-1.10.3-sources.jar) |
| `androidx.compose.foundation:foundation-android` | 1.10.3 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/compose/foundation/foundation-android/1.10.3/foundation-android-1.10.3-sources.jar) |
| `androidx.compose.foundation:foundation-layout-android` | 1.10.3 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/compose/foundation/foundation-layout-android/1.10.3/foundation-layout-android-1.10.3-sources.jar) |
| `androidx.compose.material:material-icons-core-android` | 1.7.8 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/compose/material/material-icons-core-android/1.7.8/material-icons-core-android-1.7.8-sources.jar) |
| `androidx.compose.material:material-icons-extended-android` | 1.7.8 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/compose/material/material-icons-extended-android/1.7.8/material-icons-extended-android-1.7.8-sources.jar) |
| `androidx.compose.material:material-ripple-android` | 1.10.3 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/compose/material/material-ripple-android/1.10.3/material-ripple-android-1.10.3-sources.jar) |
| `androidx.compose.material3:material3-android` | 1.4.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/compose/material3/material3-android/1.4.0/material3-android-1.4.0-sources.jar) |
| `androidx.compose.runtime:runtime-android` | 1.10.3 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/compose/runtime/runtime-android/1.10.3/runtime-android-1.10.3-sources.jar) |
| `androidx.compose.runtime:runtime-annotation-android` | 1.10.3 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/compose/runtime/runtime-annotation-android/1.10.3/runtime-annotation-android-1.10.3-sources.jar) |
| `androidx.compose.runtime:runtime-retain-android` | 1.10.3 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/compose/runtime/runtime-retain-android/1.10.3/runtime-retain-android-1.10.3-sources.jar) |
| `androidx.compose.runtime:runtime-saveable-android` | 1.10.3 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/compose/runtime/runtime-saveable-android/1.10.3/runtime-saveable-android-1.10.3-sources.jar) |
| `androidx.compose.ui:ui-android` | 1.10.3 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/compose/ui/ui-android/1.10.3/ui-android-1.10.3-sources.jar) |
| `androidx.compose.ui:ui-geometry-android` | 1.10.3 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/compose/ui/ui-geometry-android/1.10.3/ui-geometry-android-1.10.3-sources.jar) |
| `androidx.compose.ui:ui-graphics-android` | 1.10.3 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/compose/ui/ui-graphics-android/1.10.3/ui-graphics-android-1.10.3-sources.jar) |
| `androidx.compose.ui:ui-text-android` | 1.10.3 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/compose/ui/ui-text-android/1.10.3/ui-text-android-1.10.3-sources.jar) |
| `androidx.compose.ui:ui-unit-android` | 1.10.3 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/compose/ui/ui-unit-android/1.10.3/ui-unit-android-1.10.3-sources.jar) |
| `androidx.compose.ui:ui-util-android` | 1.10.3 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/compose/ui/ui-util-android/1.10.3/ui-util-android-1.10.3-sources.jar) |
| `androidx.concurrent:concurrent-futures` | 1.1.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/concurrent/concurrent-futures/1.1.0/concurrent-futures-1.1.0-sources.jar) |
| `androidx.core:core` | 1.16.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/core/core/1.16.0/core-1.16.0-sources.jar) |
| `androidx.core:core-ktx` | 1.16.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/core/core-ktx/1.16.0/core-ktx-1.16.0-sources.jar) |
| `androidx.core:core-viewtree` | 1.0.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/core/core-viewtree/1.0.0/core-viewtree-1.0.0-sources.jar) |
| `androidx.customview:customview` | 1.0.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/customview/customview/1.0.0/customview-1.0.0-sources.jar) |
| `androidx.customview:customview-poolingcontainer` | 1.0.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/customview/customview-poolingcontainer/1.0.0/customview-poolingcontainer-1.0.0-sources.jar) |
| `androidx.documentfile:documentfile` | 1.0.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/documentfile/documentfile/1.0.0/documentfile-1.0.0-sources.jar) |
| `androidx.dynamicanimation:dynamicanimation` | 1.0.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/dynamicanimation/dynamicanimation/1.0.0/dynamicanimation-1.0.0-sources.jar) |
| `androidx.emoji2:emoji2` | 1.4.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/emoji2/emoji2/1.4.0/emoji2-1.4.0-sources.jar) |
| `androidx.fragment:fragment` | 1.8.4 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/fragment/fragment/1.8.4/fragment-1.8.4-sources.jar) |
| `androidx.graphics:graphics-path` | 1.0.1 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/graphics/graphics-path/1.0.1/graphics-path-1.0.1-sources.jar) |
| `androidx.interpolator:interpolator` | 1.0.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/interpolator/interpolator/1.0.0/interpolator-1.0.0-sources.jar) |
| `androidx.legacy:legacy-support-core-utils` | 1.0.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/legacy/legacy-support-core-utils/1.0.0/legacy-support-core-utils-1.0.0-sources.jar) |
| `androidx.lifecycle:lifecycle-common-java8` | 2.9.4 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-common-java8/2.9.4/lifecycle-common-java8-2.9.4-sources.jar)（无 class 的兼容项） |
| `androidx.lifecycle:lifecycle-common-jvm` | 2.9.4 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-common-jvm/2.9.4/lifecycle-common-jvm-2.9.4-sources.jar) |
| `androidx.lifecycle:lifecycle-livedata` | 2.9.4 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-livedata/2.9.4/lifecycle-livedata-2.9.4-sources.jar) |
| `androidx.lifecycle:lifecycle-livedata-core` | 2.9.4 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-livedata-core/2.9.4/lifecycle-livedata-core-2.9.4-sources.jar) |
| `androidx.lifecycle:lifecycle-livedata-core-ktx` | 2.9.4 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-livedata-core-ktx/2.9.4/lifecycle-livedata-core-ktx-2.9.4-sources.jar)（无 class 的兼容项） |
| `androidx.lifecycle:lifecycle-process` | 2.9.4 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-process/2.9.4/lifecycle-process-2.9.4-sources.jar) |
| `androidx.lifecycle:lifecycle-runtime-android` | 2.9.4 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-runtime-android/2.9.4/lifecycle-runtime-android-2.9.4-sources.jar) |
| `androidx.lifecycle:lifecycle-runtime-compose-android` | 2.9.4 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-runtime-compose-android/2.9.4/lifecycle-runtime-compose-android-2.9.4-sources.jar) |
| `androidx.lifecycle:lifecycle-runtime-ktx-android` | 2.9.4 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-runtime-ktx-android/2.9.4/lifecycle-runtime-ktx-android-2.9.4-sources.jar)（无 class 的兼容项） |
| `androidx.lifecycle:lifecycle-viewmodel` | 2.9.4 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-viewmodel/2.9.4/lifecycle-viewmodel-2.9.4-sources.jar) |
| `androidx.lifecycle:lifecycle-viewmodel-android` | 2.9.4 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-viewmodel-android/2.9.4/lifecycle-viewmodel-android-2.9.4-sources.jar) |
| `androidx.lifecycle:lifecycle-viewmodel-compose-android` | 2.9.4 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-viewmodel-compose-android/2.9.4/lifecycle-viewmodel-compose-android-2.9.4-sources.jar) |
| `androidx.lifecycle:lifecycle-viewmodel-ktx` | 2.9.4 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-viewmodel-ktx/2.9.4/lifecycle-viewmodel-ktx-2.9.4-sources.jar)（无 class 的兼容项） |
| `androidx.lifecycle:lifecycle-viewmodel-savedstate-android` | 2.9.4 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-viewmodel-savedstate-android/2.9.4/lifecycle-viewmodel-savedstate-android-2.9.4-sources.jar) |
| `androidx.loader:loader` | 1.0.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/loader/loader/1.0.0/loader-1.0.0-sources.jar) |
| `androidx.localbroadcastmanager:localbroadcastmanager` | 1.0.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/localbroadcastmanager/localbroadcastmanager/1.0.0/localbroadcastmanager-1.0.0-sources.jar) |
| `androidx.navigation:navigation-common` | 2.8.5 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/navigation/navigation-common/2.8.5/navigation-common-2.8.5-sources.jar) |
| `androidx.navigation:navigation-common-ktx` | 2.8.5 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/navigation/navigation-common-ktx/2.8.5/navigation-common-ktx-2.8.5-sources.jar)（无 class 的兼容项） |
| `androidx.navigation:navigation-compose` | 2.8.5 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/navigation/navigation-compose/2.8.5/navigation-compose-2.8.5-sources.jar) |
| `androidx.navigation:navigation-runtime` | 2.8.5 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/navigation/navigation-runtime/2.8.5/navigation-runtime-2.8.5-sources.jar) |
| `androidx.navigation:navigation-runtime-ktx` | 2.8.5 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/navigation/navigation-runtime-ktx/2.8.5/navigation-runtime-ktx-2.8.5-sources.jar)（无 class 的兼容项） |
| `androidx.print:print` | 1.0.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/print/print/1.0.0/print-1.0.0-sources.jar) |
| `androidx.profileinstaller:profileinstaller` | 1.4.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/profileinstaller/profileinstaller/1.4.0/profileinstaller-1.4.0-sources.jar) |
| `androidx.savedstate:savedstate-android` | 1.3.2 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/savedstate/savedstate-android/1.3.2/savedstate-android-1.3.2-sources.jar) |
| `androidx.savedstate:savedstate-compose-android` | 1.3.2 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/savedstate/savedstate-compose-android/1.3.2/savedstate-compose-android-1.3.2-sources.jar) |
| `androidx.savedstate:savedstate-ktx` | 1.3.2 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/savedstate/savedstate-ktx/1.3.2/savedstate-ktx-1.3.2-sources.jar)（无 class 的兼容项） |
| `androidx.startup:startup-runtime` | 1.1.1 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/startup/startup-runtime/1.1.1/startup-runtime-1.1.1-sources.jar) |
| `androidx.tracing:tracing` | 1.2.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/tracing/tracing/1.2.0/tracing-1.2.0-sources.jar) |
| `androidx.transition:transition` | 1.6.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/transition/transition/1.6.0/transition-1.6.0-sources.jar) |
| `androidx.versionedparcelable:versionedparcelable` | 1.1.1 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/versionedparcelable/versionedparcelable/1.1.1/versionedparcelable-1.1.1-sources.jar) |
| `androidx.viewpager:viewpager` | 1.0.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/viewpager/viewpager/1.0.0/viewpager-1.0.0-sources.jar) |
| `androidx.window:window` | 1.5.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/window/window/1.5.0/window-1.5.0-sources.jar) |
| `androidx.window:window-core-android` | 1.5.0 | [源码 JAR](https://dl.google.com/dl/android/maven2/androidx/window/window-core-android/1.5.0/window-core-android-1.5.0-sources.jar) |
| `com.google.guava:listenablefuture` | 1.0 | [源码 JAR](https://repo.maven.apache.org/maven2/com/google/guava/listenablefuture/1.0/listenablefuture-1.0-sources.jar) |
| `com.squareup.okhttp3:okhttp` | 4.12.0 | [源码 JAR](https://repo.maven.apache.org/maven2/com/squareup/okhttp3/okhttp/4.12.0/okhttp-4.12.0-sources.jar) |
| `com.squareup.okio:okio-jvm` | 3.6.0 | [源码 JAR](https://repo.maven.apache.org/maven2/com/squareup/okio/okio-jvm/3.6.0/okio-jvm-3.6.0-sources.jar) |
| `cz.adaptech.tesseract4android:tesseract4android` | 4.9.0 | [固定源码树](https://github.com/adaptech-cz/Tesseract4Android/tree/15c534717b1cb58261b58d4e4c1200c7f81f668c) |
| `org.jetbrains:annotations` | 23.0.0 | [源码 JAR](https://repo.maven.apache.org/maven2/org/jetbrains/annotations/23.0.0/annotations-23.0.0-sources.jar) |
| `org.jetbrains.kotlin:kotlin-stdlib` | 2.3.21 | [源码 JAR](https://repo.maven.apache.org/maven2/org/jetbrains/kotlin/kotlin-stdlib/2.3.21/kotlin-stdlib-2.3.21-sources.jar) |
| `org.jetbrains.kotlin:kotlin-stdlib-jdk7` | 1.9.10 | [源码 JAR](https://repo.maven.apache.org/maven2/org/jetbrains/kotlin/kotlin-stdlib-jdk7/1.9.10/kotlin-stdlib-jdk7-1.9.10-sources.jar) |
| `org.jetbrains.kotlin:kotlin-stdlib-jdk8` | 1.9.10 | [源码 JAR](https://repo.maven.apache.org/maven2/org/jetbrains/kotlin/kotlin-stdlib-jdk8/1.9.10/kotlin-stdlib-jdk8-1.9.10-sources.jar) |
| `org.jetbrains.kotlinx:kotlinx-collections-immutable-jvm` | 0.5.2 | [源码 JAR](https://repo.maven.apache.org/maven2/org/jetbrains/kotlinx/kotlinx-collections-immutable-jvm/0.5.2/kotlinx-collections-immutable-jvm-0.5.2-sources.jar) |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | 1.9.0 | [源码 JAR](https://repo.maven.apache.org/maven2/org/jetbrains/kotlinx/kotlinx-coroutines-android/1.9.0/kotlinx-coroutines-android-1.9.0-sources.jar) |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm` | 1.9.0 | [源码 JAR](https://repo.maven.apache.org/maven2/org/jetbrains/kotlinx/kotlinx-coroutines-core-jvm/1.9.0/kotlinx-coroutines-core-jvm-1.9.0-sources.jar) |
| `org.jetbrains.kotlinx:kotlinx-serialization-core-jvm` | 1.7.3 | [源码 JAR](https://repo.maven.apache.org/maven2/org/jetbrains/kotlinx/kotlinx-serialization-core-jvm/1.7.3/kotlinx-serialization-core-jvm-1.7.3-sources.jar) |
| `org.jetbrains.kotlinx:kotlinx-serialization-json-jvm` | 1.7.3 | [源码 JAR](https://repo.maven.apache.org/maven2/org/jetbrains/kotlinx/kotlinx-serialization-json-jvm/1.7.3/kotlinx-serialization-json-jvm-1.7.3-sources.jar) |
| `org.jspecify:jspecify` | 1.0.0 | [源码 JAR](https://repo.maven.apache.org/maven2/org/jspecify/jspecify/1.0.0/jspecify-1.0.0-sources.jar) |

另有以下 **38 项为 BOM、约束或平台坐标映射**，AGP 未将其列为独立的二进制内容；其真正选入的 Android / JVM 制品已列在上表。

- `androidx.annotation:annotation:1.9.1`
- `androidx.collection:collection:1.5.0`
- `androidx.compose:compose-bom:2026.02.00`
- `androidx.compose.animation:animation:1.10.3`
- `androidx.compose.animation:animation-core:1.10.3`
- `androidx.compose.foundation:foundation:1.10.3`
- `androidx.compose.foundation:foundation-layout:1.10.3`
- `androidx.compose.material:material-icons-core:1.7.8`
- `androidx.compose.material:material-icons-extended:1.7.8`
- `androidx.compose.material:material-ripple:1.10.3`
- `androidx.compose.material3:material3:1.4.0`
- `androidx.compose.runtime:runtime:1.10.3`
- `androidx.compose.runtime:runtime-annotation:1.10.3`
- `androidx.compose.runtime:runtime-retain:1.10.3`
- `androidx.compose.runtime:runtime-saveable:1.10.3`
- `androidx.compose.ui:ui:1.10.3`
- `androidx.compose.ui:ui-geometry:1.10.3`
- `androidx.compose.ui:ui-graphics:1.10.3`
- `androidx.compose.ui:ui-text:1.10.3`
- `androidx.compose.ui:ui-unit:1.10.3`
- `androidx.compose.ui:ui-util:1.10.3`
- `androidx.lifecycle:lifecycle-common:2.9.4`
- `androidx.lifecycle:lifecycle-runtime:2.9.4`
- `androidx.lifecycle:lifecycle-runtime-compose:2.9.4`
- `androidx.lifecycle:lifecycle-runtime-ktx:2.9.4`
- `androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4`
- `androidx.lifecycle:lifecycle-viewmodel-savedstate:2.9.4`
- `androidx.savedstate:savedstate:1.3.2`
- `androidx.savedstate:savedstate-compose:1.3.2`
- `androidx.window:window-core:1.5.0`
- `com.squareup.okio:okio:3.6.0`
- `org.jetbrains.kotlin:kotlin-stdlib-common:2.3.21`
- `org.jetbrains.kotlinx:kotlinx-collections-immutable:0.5.2`
- `org.jetbrains.kotlinx:kotlinx-coroutines-bom:1.9.0`
- `org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0`
- `org.jetbrains.kotlinx:kotlinx-serialization-bom:1.7.3`
- `org.jetbrains.kotlinx:kotlinx-serialization-core:1.7.3`
- `org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3`

## 再分发说明

请将应用源码与依赖源码包的链接一并放在 APK 下载处，并保持可用。源码包中每个原始归档的校验值见 `SHA256SUMS`；配套包还提供精确坐标和制品/源文件校验清单。有关许可证边界见 [COPYRIGHT](COPYRIGHT.md)、[第三方说明](THIRD_PARTY_NOTICES.md) 及 [OCR 说明](OCR-NOTICES.md)。源代码可按各自适用的许可证修改和再分发。

## 下一版本待归档（不属于上述 v5 安装包）

共同空闲时间引入 ZXing Core 3.5.3（Apache-2.0）。发布包含该功能的 APK 前，除重新核对完整运行依赖列表外，需在该版本依赖源码配套包归档 [core-3.5.3-sources.jar](https://repo.maven.apache.org/maven2/com/google/zxing/core/3.5.3/core-3.5.3-sources.jar)、[对应 tag 的构建文件及许可证](https://github.com/zxing/zxing/tree/zxing-3.5.3)，记录校验值。当前变更未发布，不应把 v5 的旧依赖包当作下一版本的完整对应源码。
