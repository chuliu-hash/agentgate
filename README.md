# ToolGate · 工具开放与调用治理平台

ToolGate 是面向业务应用的工具开放与调用治理平台，统一管理工具 API 注册、应用 AK/SK、订阅审批、签名认证、QPS 与额度、HTTP 转发、敏感数据脱敏和调用审计。

技术栈：Java 21、Spring Boot 4、Spring Cloud 2025.1、Spring Cloud Alibaba 2025.1、MyBatis-Plus、MySQL、Redis、RabbitMQ。后端拆成 Gateway、management、invocation、observability 和 contracts 五个 Maven 模块；Nginx 继续托管原生 HTML/CSS/JavaScript 前端。平台登录使用 Redis Token，开放调用使用 AK/SK + HMAC-SHA256。

## 快速启动

准备 JDK 21、Maven 3.9+ 和 Docker Desktop，在项目根目录执行：

```powershell
# 首次运行且尚无 .env 时复制；已有文件不要覆盖
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
docker compose -f docker-compose.yml up -d
docker compose -f docker-compose.yml ps
```

Compose 会构建并启动四个服务、Nacos、Sentinel Dashboard、MySQL、Redis 和 RabbitMQ。首次创建 MySQL 数据卷时自动初始化两个数据库及服务账号。ToolGate 的宿主机映射端口使用 13306、16379、5673、15673、8849、9849 和 8850，避免与同机 AgentGate 依赖冲突；端口均可通过 `.env` 覆盖。Nacos 3.x 控制台位于独立的 8850 端口（容器内 8080，路径 `/`）。

另开 PowerShell 检查：

```powershell
curl.exe http://127.0.0.1:8081/actuator/health
```

Nginx 独立启动后访问 http://localhost:8088/。迁移架构、端口、启动检查及验证边界见[微服务部署说明](docs/spring-cloud-deployment.md)。默认开发管理员 admin/admin123；生产必须替换管理员密码、AES 主密钥及内部服务令牌，并关闭 SSRF 回环放行，仅在可信代理后启用代理信任。

## 功能与业务闭环

开发者注册登录 → 创建应用取得 AK/SK → 浏览 API 并申请订阅 → 管理员审批 → 签名调用 → 查看日志和用量。管理员负责 API 上下架、配额套餐、订阅审批及审计。

开放调用链路：`Nginx → Gateway → invocation → management`；验签、Nonce、防重放、额度预占与代理仍由调用服务执行。HTTP 2xx 且处理完成时确认额度，其他状态或异常释放。事件先写调用服务本地 outbox，再等待 RabbitMQ publisher confirm；observability 用 `eventId` 幂等落日志和统计。

## 文档入口

| 目标 | 入口 |
| --- | --- |
| 全部文档与阅读路线 | [文档中心](docs/README.md) |
| 部署与页面操作 | [启动说明](docs/getting-started/README.md)、[控制台](docs/usage/console.md) |
| 学习核心实现 | [原理教程](docs/guide/README.md) |
| 额度失败不计次的实现 | [预占、确认与释放](docs/guide/quota-accounting.md) |
| 调试 HTTP 接口 | [接口契约](docs/reference/api.md)、[Apifox](docs/reference/apifox/README.md) |
| 项目与 Java 面试 | [分层面试手册](docs/interview/README.md) |
| 定位类和关键方法 | [源码导读](docs/code-reading/README.md) |

## 开发与验证

生产源码在 src/main/java/com/agentgate/，配置、SQL 和 Lua 在 src/main/resources/，测试在 src/test/java/com/agentgate/，页面和 Nginx 配置在 nginx/。

```powershell
mvn test
mvn clean package
```

端到端演示可在依赖和后端启动后执行 `bash scripts/demo.sh`，运行前检查脚本命令依赖。真实 Redis 可选测试与中间件故障排查见[测试排错](docs/guide/troubleshooting.md)。

## 实现边界

当前已切为多服务部署。上游连接/读取超时仍由调用服务统一设置为 3 秒/5 秒；API 独立超时字段尚未动态应用。额度预占在进程崩溃或 Redis 结算失败时可能残留，没有计费级后台自动对账。outbox 依赖持久卷；RabbitMQ 消费失败最多重试三次后进入死信队列，仍需监控并人工处理死信。
