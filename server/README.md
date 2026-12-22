# HUE助手 · 更新与意见反馈服务

这是可独立部署的 Python 标准库服务（Python 3.10+，无需 pip）。它只提供新版信息和主动提交的意见，不负责教务登录、校园卡、快递、AI 或学校账号，也不会代理这些数据。

**现状：本地代码与回归测试，尚未购买服务器、配置域名、开通公网服务、上传 APK 或发布版本。** 默认 Android 未配置服务地址，demo 强制禁用；服务器无发布文件时返回 404，不会出现假更新。此服务不收集登录凭据、学号、设备 ID 或 IP；但用户自行输入的意见和联系信息可能包含隐私，应在填写时提醒不要提交这些内容。联系字段完全自愿。

## 一、第一次部署（一次性）

1. 准备自己控制的服务器与域名，例如（仅占位示例）`https://app.example.org`。向服务器传输本目录的源码；不要同步本机 `private/`。推荐 Linux 专用非 root 用户运行，也能在 Windows 本地测试。
2. 安装 Python，创建仅服务运行账号可读写的持久化目录，例如 `/srv/hg-private`；更新清单和反馈数据库存在其中，务必保护权限。默认目录为本文件夹的 `private/`，已被 Git 忽略；使用自定义目录时也不要放到公开目录或 Git 仓库里。对现有文件设置仅该账号可访问的权限，不允许其他用户读数据库或备份。
3. 在服务端目录运行：
   ```sh
   python3 service.py --port 8765 --data-dir /srv/hg-private
   ```
   服务只监听 `127.0.0.1`，不要修改成公网地址。生产环境应交由系统服务管理器运行并自动重启；不要靠临时终端长期运行。可以把上面的命令作为 systemd 的 ExecStart（绝对路径，专用账号，WorkingDirectory 为本目录）；这个仓库不会自动安装服务或修改系统。
4. 用 Nginx（或同等反向代理）配置真实可信的 HTTPS 证书，仅转发两个 API 路径；APK 存在独立的公开目录（例如 `/srv/hg-public/apk/`）。绝不能站点目录指向源码、反馈数据库、签名文件或私有目录。以下是 **配置模板**，请先替换域名/证书路径并在服务器测试。它不是自动部署命令：

   ```nginx
   # 放在 Nginx http {} 作用域内：
   limit_req_zone $binary_remote_addr zone=hg_feedback:10m rate=6r/m;
   limit_req_zone $binary_remote_addr zone=hg_updates:10m rate=1r/s;
   limit_conn_zone $binary_remote_addr zone=hg_connections:10m;

   server {
       listen 443 ssl;
       server_name app.example.org;
       ssl_certificate /path/to/fullchain.pem;
       ssl_certificate_key /path/to/privkey.pem;
       access_log off;
       # 不保存请求/IP日志；也检查 CDN、云服务商及其他代理的日志设置。
       error_log /dev/null crit;
       client_body_timeout 10s;
       client_header_timeout 10s;
       limit_req_status 429;
       limit_conn_status 429;
       limit_conn hg_connections 10;

       location = /api/v1/update.json {
           limit_req zone=hg_updates burst=10 nodelay;
           proxy_pass http://127.0.0.1:8765;
           proxy_set_header Host 127.0.0.1;
           proxy_set_header Cookie "";
           proxy_set_header Authorization "";
           proxy_set_header X-Forwarded-For "";
           proxy_set_header X-Real-IP "";
           proxy_set_header Forwarded "";
           proxy_read_timeout 15s;
           proxy_cache off;
       }

       location = /api/v1/feedback {
           client_max_body_size 16k;
           limit_req zone=hg_feedback burst=3 nodelay;
           proxy_request_buffering on;
           proxy_pass http://127.0.0.1:8765;
           proxy_set_header Host 127.0.0.1;
           proxy_set_header Cookie "";
           proxy_set_header Authorization "";
           proxy_set_header X-Forwarded-For "";
           proxy_set_header X-Real-IP "";
           proxy_set_header Forwarded "";
           proxy_read_timeout 15s;
           proxy_cache off;
       }

       location /apk/ {
           root /srv/hg-public;
           autoindex off;
           default_type application/vnd.android.package-archive;
           add_header X-Content-Type-Options nosniff;
           add_header Cache-Control "public, max-age=31536000, immutable";
           limit_except GET { deny all; }
           try_files $uri =404;
       }
       location / { return 404; }
   }
   ```
   Nginx 仅用内存中的客户端地址做防刷，不把 IP 传给 Python。若前面还有 CDN/代理，需要正确配置真实来源的可信代理和限流，否则不能保证按来源限流。HTTPS 证书必须真实有效，外网防火墙只开放必要端口，不开放 8765。系统和 TLS 组件需定期更新；低流量个人校园应用适用，不能替代公网大型服务的监控和防攻击。

5. 首次构建 Android 时在仓库根目录使用：
   ```powershell
   .\gradlew.bat assembleRelease "-PserviceBaseUrl=https://app.example.org"
   ```
   也可在项目根下创建 Git 忽略的 `service-base-url.local.txt`，只写一行服务根地址。地址只能是 HTTPS 根域名（可含端口），不能有额外路径、参数、账号、密码或片段。默认空；demo 即使配置也不启用。后续如果要迁移域名，已安装 APK 仍会访问原域名，先保持原域名有效，并通过旧地址发布含新地址的版本。
6. 确认未发布时 `https://app.example.org/api/v1/update.json` 返回 HTTP 404（JSON `{"error":"no_release"}`）；用自己的实机安装同签名测试 APK 进行端到端检查。此模板没有创建/签名 APK，也不会联网测试或上传。

## 二、以后如何发布新版本（操作顺序）

每次版本发布都走相同流程。以下以 Windows PowerShell 为例（换成实际值）：

1. 修改 Android 的 `versionCode`（整数，每次递增）、`versionName`（可读版本名），按发布配置生成 **同一应用 ID、同一签名证书** 的正式 APK。发布前用 Android SDK 的 `apksigner verify --print-certs <APK>` 验证签名，并用 `aapt dump badging <APK>` / `apkanalyzer` 检查实际包名 `com.hebeu.jw`、versionCode、versionName 和 minSdk。不要使用 demo/debug/未签名 APK。请单独备份原签名密钥和恢复密码，绝不上传签名私钥/密码/Git；不同签名的 APK 不能覆盖原安装。
2. 创建 UTF-8 更新说明文件（例如本机临时文件 `release-notes.txt`，不要写入学生信息）。在原 APK 上计算 SHA-256：
   ```powershell
   $apk = 'C:\path\to\signed-release.apk'
   $sha = (Get-FileHash -Algorithm SHA256 -LiteralPath $apk).Hash.ToLowerInvariant()
   $url = "https://app.example.org/apk/hg-3-$sha.apk"
   python server/publish.py $apk --version-code 3 --version-name 1.2.0 --min-sdk 26 --notes-file release-notes.txt --apk-url $url
   ```
   上述命令只预览更新信息，不改变现有版本。脚本会检查 APK ZIP 结构、读取文件字节、计算 SHA-256 和实际大小，检查清单并要求 URL 以 `-完整SHA256.apk` 结尾。它不解析二进制 AndroidManifest、不验证签名；第一步必须由 Android 官方工具完成。
3. 通过你自己的安全文件上传方式将 **刚刚验证的同一个 APK** 上传到公开目录 `/srv/hg-public/apk/`，文件名正好是 `hg-3-完整SHA256.apk`。先上传临时名字，再移动成最终名字；不要直接覆盖最终 URL。最终 URL 必须是 HTTPS 直链，客户端不跟随重定向（301/302等）；APK 大小不得超过 256 MiB。通过 HTTPS 从公网下载该 URL 用 SHA-256 比对原文件和实际大小，检查 200 下载成功及真实证书。**禁止用 latest.apk 这类 URL**；旧 URL 上的文件必须保持原字节不变。
4. 在服务端使用同一个已校验 APK 文件和相同参数（可使用该文件在公开目录的路径），执行发布命令，确保 `--data-dir` 和运行服务时完全一致：
   ```sh
   python3 publish.py /srv/hg-public/apk/hg-3-完整SHA256.apk \
       --version-code 3 --version-name 1.2.0 --min-sdk 26 \
       --notes-file /srv/hg-private/release-notes.txt \
       --apk-url https://app.example.org/apk/hg-3-完整SHA256.apk \
       --data-dir /srv/hg-private --publish
   ```
   脚本会再次进行离线哈希和大小校验，再通过同目录临时文件及原子替换写 `update.json`。已有版本会备份为 `update.previous.json`；同版本不同内容拒绝覆盖，并要求版本号递增。脚本不会上传文件、发出 HTTP 请求或验证 URL 是否已公开，所以第三步不可跳过。发布操作应由一人串行执行；请保存每次已发布的清单与 APK 历史，以免误回滚。
5. 从外网检查 `https://app.example.org/api/v1/update.json` 是否返回 200、版本号正确，并由装有旧正式版的用户实机检查更新提示、下载及安装。

## 三、同学如何收到更新提示？

这不是系统推送或实时广播。已经安装且配置该服务地址的 APP，在打开后主动拉取上述更新清单（首次进入前台立即检查，之后前台恢复时最短间隔 30 分钟；稍后提醒同版本 24 小时内不重复弹出，跳过当前版本直到更新版本，手动检查不限频），发现服务器 `versionCode` 高于本机时可以显示更新弹窗，并提供下载/安装入口。没有网络、未打开 APP、未配置服务地址、服务未发布、同版本或更高版本，不应收到新版提示。不会强制安装，Android 可能要求用户手动授权安装来源并确认安装。

**暂停/回滚：** 先删除或移走私有目录的 `update.json`，接口立即回到 404（无可用更新）；或在服务器同一目录原子恢复先前校验过的 `update.previous.json`，保留旧 APK URL。不要覆盖 APK 地址、不要尝试给已经安装高版本的设备强制降级；若新版有问题，优先发布更高 versionCode 的修复版本。

## 四、如何查看同学意见？

服务没有公网后台或公开列表，也没有学生账户数据库。需要登录自己的服务器，在本地命令行读取，注意不要将反馈终端输出复制到公开渠道。

```sh
# 最新 50 条，JSON Lines 输出；createdAt 为 Unix 秒
python3 feedback.py --data-dir /srv/hg-private list
python3 feedback.py --data-dir /srv/hg-private list --limit 100
# 删除指定反馈 ID，或按照保留期定期清理
python3 feedback.py --data-dir /srv/hg-private delete <实际反馈ID>
python3 feedback.py --data-dir /srv/hg-private prune --older-than-days 90
```

仅保存随机反馈 ID、创建时间、反馈类型、文字内容、可选联系方式、APP 版本和 Android API 级别。联系信息为空表示匿名反馈。请自行提前约定反馈用途、访问权限和保留期（例如 90 天），反馈用户也可通过主动留下的联系方式请求删除。删除脚本启用 SQLite secure_delete；备份和磁盘快照仍需单独清理。注意自由文本可能含有敏感信息，不要在反馈中填写账号密码、学号、个人证件、第三方隐私，也不要长期保存联系信息。

默认最多保留 10000 条，达到上限拒绝新的反馈而不删除旧记录。服务端默认全局每分钟 30 条 POST 请求、初始突发 30 条、最大反馈 JSON 16 KiB、并发连接处理上限 16；可通过 `--max-feedback`、`--feedback-per-minute` 修改。速率限制重启会重置，持续保护必须由反代提供；匿名反馈不能保证防止全部垃圾提交或重复反馈。合理配置服务器磁盘配额，并定期清理和检查容量，必要时暂停反馈入口。

## 五、接口及测试

- `GET /api/v1/update.json`：200 返回 `versionCode` 正整数、`versionName` 字符串、`apkUrl` HTTPS、`sha256`（64位十六进制）、`sizeBytes` 正整数（≤256 MiB）、`notes` 字符串（最长4000 UTF-16单元）、可选 `minSdk`。没有发布时 404；清单损坏 503。
- `POST /api/v1/feedback`：Content-Type 必须为 `application/json`，UTF-8，白名单字段为 `category`（bug/data/suggestion/other）、`description`（必填，1–2000 字符）、`contact`（可省略、空或 null，最长120字符）、`appVersion`（必填，1–64 字符）、`androidApi`（必填正整数，≤1000）。201 返回 `{"id":"随机32位十六进制串"}`；参数错误 400、超大体 413、类型错误 415、频率限制 429、容量或存储失败 503。不会返回用户提交内容，重复或未知字段拒绝。
- API 都发出 `Cache-Control: no-store`，不返回用户凭据，不支持公网管理/读取，Python HTTP 服务不打印请求日志。

本机测试（只启动临时 127.0.0.1 端口和临时 SQLite；关闭后自动清理）：
```powershell
cd server
python -m unittest discover -s tests -v
```

单元/回环测试不能代替真实 HTTPS、签名一致性、公开 APK 下载、Android 实机升级和生产运维验证；目前没有可访问的正式部署地址。