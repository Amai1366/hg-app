# HUE v13 · GPL 开放源码

河北工程大学学生自主开发、非官方校园助手。本快照包含 v13 的校园工作流、AI、本机学习资料、课表/提醒、备份、分享、桌面组件、开源校园伙伴和宿舍用电页面体验优化。

公开源码不包含本地私有角色图、签名密钥、账号、测试数据或私有服务配置。运营方未提供经过账户授权的宿舍用电查询接口，公开联网版仅保留本人小程序查询结果的本地导入；选择目录的演示功能使用合成数据。充值由用户前往官方小程序完成。

正式发行版本 13，1.2.9-open，源代码标签 v13。正式 APK 已发布至 [GitHub](https://github.com/Amai1366/hg-app/releases/tag/v13) 和 [Gitee](https://gitee.com/YJAmai/hg-app-releases/releases/tag/v13)。与 v5 同正式签名，覆盖安装及冷启动均已验证。公开版与个人预览的签名、包名及资源不同，请勿卸载正式版或使用调试签名覆盖正式版。

执行 `./gradlew.bat :app:testDemoUnitTest :app:testDebugUnitTest :app:lintDemo :app:lintDebug` 验证；真实第三方服务、品牌桌面及后台通知仍需真机确认。Release 442/442、Demo 444/444、Debug 449/449，15 项发版工具测试全部通过，各变体 Lint 零错误。配套源码与 APK SHA-256 已核对，详见 [对应源码说明](../CORRESPONDING_SOURCES.md)。