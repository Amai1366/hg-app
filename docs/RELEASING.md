# HUE助手 · 版本发行与升级

正式签名密钥存放在维护者本机的私有目录，并做好离线加密备份。该目录不得加入 Git 或发行资产。

1. 仅从通过脱敏和许可证检查的公开源码仓库构建，确认工作树干净；更新版本代码与版本名，版本代码严格递增。
2. 用 Gradle 构建并运行单元测试和 lint。发行前从实际 APK 核对对应源代码、依赖、识别模型及其授权文本；若来源或权限尚未确定，不发布对应安装包。
3. 使用 SDK 的 zipalign、apksigner 和长期签名密钥完成签名。验证包名、版本、签名证书和 SHA-256，下载端必须使用相同文件。
4. 为发布的 APK 在公开源代码仓库打一个精确且不可变的标签，并在 GitHub / Gitee 的下载旁提供该构建对应的完整源码和构建说明，包括适用的非系统第三方组成部分与补丁；不要使用不断变动的 main 分支冒充对应版本。参见 [第三方声明](../THIRD_PARTY_NOTICES.md)。
5. 使用 tools/release_assets.py prepare 生成升级清单。安装包必须先上传到真正可匿名下载的发行渠道，确认实际链接，再生成或更新 version.json。执行 tools/release_assets.py check 检验下载文件哈希和大小。
6. 将清单放入已核准的稳定、匿名 HTTPS 地址；可配置多个 GitHub / Gitee 镜像。应用打开或回到前台（自动检查间隔至少 30 分钟），或用户手动检查更新时会读取配置好的清单，比对版本代码、APK 摘要、包名与签名证书。只有通过验证的软件包才会交给 Android 系统安装器，安装仍由用户确认。应用完全退出后不会即时推送。
7. 任一下载或校验失败立即暂停发布；无需强制卸载旧版。对于已有正式同签名安装，使用更高版本代码实现覆盖升级。

构建时可以传入以下参数：

    .\gradlew.bat :app:assembleRelease "-PreleaseVersionCode=5" "-PreleaseVersionName=1.2.1-open" "-PupdateManifestUrls=<经匿名访问核验的稳定清单地址>" "-PparcelGateways=[]" "-PserviceBaseUrl="

上面是结构示例，不能将尖括号占位符直接用于生产构建。应用反馈若未配置自有 HTTPS 服务，仅供本地复制，勿把含个人资料的反馈放入公开 GitHub/Gitee Issues。公开源码不等于立即对外宣传或发布 APK。
