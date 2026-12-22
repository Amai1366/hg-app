# 河工教务 · HG App

河工教务是由学生独立开发的 Android 校园综合服务应用，作者 Amai。它不是河北工程大学的官方应用，也没有代表学校的授权或背书。

## 安装

Android 8.0 及以上。正式发行版 APK 请从以下渠道获取：

- [GitHub Releases（主发行）](https://github.com/Amai1366/hg-app/releases)
- [Gitee Releases（国内镜像）](https://gitee.com/YJAmai/hg-app-releases/releases)

同一版本安装包应有相同的 SHA-256 与签名证书。安装与覆盖更新由 Android 系统安装器确认。若旧版签名不同，请先备份个人本地资料，不要直接卸载。学校账号与服务数据不随本安装包分发。

需要自行编译的开发者请参阅以下说明及 [发行流程](docs/RELEASING.md)。

## 开发环境

- JDK 17
- Android SDK API 36、Build Tools 35.0.0
- Gradle Wrapper 9.1.0（有分发校验值）
- Python 3.12（用于辅助测试与发行工具）

```powershell
.\gradlew.bat :app:assembleDemo :app:testDemoUnitTest :app:lintDemo
```

macOS/Linux 下使用 `./gradlew` 替换 `.\gradlew.bat`。

离线演示使用合成数据，不需要教务账号，不访问校园网络。实际接入能力以当时版本说明及软件界面为准；未配置或未获明确许可的第三方服务不会自动启用。请勿在 Issue、日志或截图中公开学号、手机号、登录凭证、课表个人信息或宿舍号。

## 公开版的服务边界

- 核心教务、课表、成绩、考试、待办、校园信息与 AI 助手依然由应用的相应模块提供；是否能够联网取数取决于账号权限和服务可用性。
- 校园卡目前只演示合成的余额和消费记录，不收集校园卡账号、密码或验证码。
- 宿舍用电使用本人手动录入、历史与预测，不从未经授权的匿名查询接口获取他人数据。
- 快递支持本地记录、粘贴与端侧 OCR 候选识别，识别结果请自行核对；平台聚合需要独立、授权的网关。
- AI 助手可配置自己信任的服务，使用前了解实际发送的数据范围；不填服务地址时不调用外部模型。
- 公开版独立构建，保留原设计方向；不包含旧版限制性 UI / OCR 组件。

## 许可

本项目自有源代码采用 GNU General Public License v3.0 only，见 [LICENSE](LICENSE)。第三方组件及素材保留它们自己的许可，见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。学校名称仅用于说明适用范围，不代表官方关系。本项目的公开源码和正式安装包均不包含开发者私有签名密钥、测试账号或内部数据。

版本对应的完整应用源码与依赖源包见 [对应源码说明](CORRESPONDING_SOURCES.md)。

## 反馈与贡献

请先阅读 [CONTRIBUTING.md](CONTRIBUTING.md)、[SECURITY.md](SECURITY.md)。公开问题仅描述非敏感的软件现象及合成复现步骤。

感谢体验、测试和提出建议的同学。
