<div align="center">

# 📁 Archives Management — 学生成绩单电子档案管理系统

<p>
  <b>基于 Spring Boot 3（JDK 25）+ Vue 3 + FastAPI + RapidOCR 的全栈电子档案管理平台</b><br/>
  离线 OCR 自动识别 · SHA-256 查重与防篡改核验 · 全量操作审计 · 高级检索与 Excel/ZIP 导出 · HTTPS 安全部署
</p>

<p>
  <img src="https://img.shields.io/badge/Java-25_LTS-ED8B00?style=flat-square&logo=openjdk&logoColor=white" alt="Java 25" />
  <img src="https://img.shields.io/badge/Spring_Boot-3.5.3-6DB33F?style=flat-square&logo=spring-boot&logoColor=white" alt="Spring Boot 3.5.3" />
  <img src="https://img.shields.io/badge/MyBatis--Plus-3.5.12-007ACC?style=flat-square" alt="MyBatis-Plus 3.5.12" />
  <img src="https://img.shields.io/badge/Vue-3.5-4FC08D?style=flat-square&logo=vuedotjs&logoColor=white" alt="Vue 3" />
  <img src="https://img.shields.io/badge/Element_Plus-2.9-409EFF?style=flat-square&logo=element&logoColor=white" alt="Element Plus" />
  <img src="https://img.shields.io/badge/MySQL-8.0-4479A1?style=flat-square&logo=mysql&logoColor=white" alt="MySQL 8" />
  <img src="https://img.shields.io/badge/FastAPI-RapidOCR-009688?style=flat-square&logo=fastapi&logoColor=white" alt="FastAPI RapidOCR" />
  <img src="https://img.shields.io/github/stars/zyy-17/archives-management?style=flat-square&logo=github" alt="Stars" />
</p>

<p>
  <a href="#-项目简介">项目简介</a> •
  <a href="#-系统架构">系统架构</a> •
  <a href="#-技术栈">技术栈</a> •
  <a href="#-功能模块">功能模块</a> •
  <a href="#-数据库设计">数据库设计</a> •
  <a href="#-api-接口">API 接口</a> •
  <a href="#-快速开始">快速开始</a> •
  <a href="#-生产部署与-https">生产部署</a>
</p>

</div>

---

## 📖 项目简介

**Archives Management** 是一套面向高校场景的完整学生成绩单电子档案管理系统，围绕电子档案全生命周期设计，打通 **「批量上传扫描件 → 本地离线 OCR 自动解析 → SHA-256 查重与自动建号 → 多条件高级检索 → 人工校对与完整性核验 → Excel/ZIP 批量导出 → 全链路审计留痕」** 完整业务闭环。

### 核心特性
- 🔍 **本地离线 OCR 自动识别**：基于 RapidOCR（PaddleOCR ONNX Runtime）纯 CPU 推理，**数据不出本机、零公网上传**；支持 JPG / PNG / WEBP / PDF 单文件与 ZIP 批量解压识别，并支持手动指定与失败重试。
- 🛡️ **SHA-256 重复拦截与防篡改核验**：入库前计算字节流 `SHA-256`，自动拦截完全重复的文件并提示已有归档学号；详情页支持一键实时重算磁盘文件哈希与入库记录比对，校验档案是否被篡改。
- 📊 **实时数据可视化看板**：指标卡与 ECharts 图表均源自 MySQL 实时聚合，柱状图支持 **「专业 / 学院」双维度动态切换**，配合档案完整度与状态环形图及最近归档动态。
- 🔎 **多条件高级检索与批量导出**：支持按学院、专业、班级、入学年份、GPA 区间、四六级通过状态、档案完整度与关键词组合检索；支持勾选或按筛选结果一键导出 **`.xlsx` 汇总表**（Apache POI）及 **规范命名 `.zip` 档案原件包**（`学号-姓名-学院-成绩单.jpg`）。
- 📜 **全量操作审计日志**：完整记录登录（含失败/拦截）、修改密码、上传识别、查重拦截、重试识别、指定归档、人工校对、编辑学生、查看详情、下载原件、Excel/ZIP 导出、防篡改核验及删除操作，内置 **离线 `ip2region` 归属地解析**（自动显示 `省 · 市 · 运营商` 或国家），支持按动作、角色、结果、日期范围与关键词/IP 检索。
- 🔐 **双角色权限隔离与会话安全**：无状态 JWT（免 Redis）+ Spring Security 双重角色/归属校验；内置 **登录防爆破锁定**（同一账号与 IP 连续失败 5 次锁定 10 分钟）、**`token_version` 实时校验**（修改或重置密码后旧设备立即下线）及管理员一键重置学生密码；预览原件通过 Axios 携带 Bearer Token 拉取 `blob:` URL，并动态叠加含用户名、姓名与时间的防泄露半透明水印。
- 📱 **可折叠侧边栏与多端适配**：桌面端支持侧边栏一键收起为图标模式并记住偏好；手机与平板浏览器自动切换抽屉导航、精简顶栏、自适应筛选栏与卡片布局。

---

## 🌍 解决的业务痛点

| 传统档案管理痛点 | 本系统解决方案 |
| :--- | :--- |
| 扫描件文件名随机编号、与学号名单脱节，人工核对效率低 | 本地离线 RapidOCR 直接解析图像头部元数据与右下学业汇总，自动建档并创建学生账号 |
| 调用第三方云端 OCR API 存在学号、姓名、成绩外泄风险 | 独立 FastAPI + RapidOCR ONNX 微服务纯 CPU 本地离线推理，零数据外发 |
| 反复上传相同扫描件导致冗余与版本混乱 | 存盘前计算 SHA-256 哈希查重，命中已有档案立即拦截并回显冲突学生 |
| 缺乏电子档案完整性与操作可追溯性 | 支持实时 SHA-256 防篡改核验，并内置 `audit_log` 全量操作审计日志检索页 |
| 仅能单张翻看，难以统计与批量交付 | 提供多维高级筛选、专业/学院双维度看板、格式化 Excel 汇总导出及规范命名 ZIP 批量打包 |
| 裸露 `<img src="/api/...">` 容易越权查看他人档案 | 接口严格校验资源归属（403），前端带 Token 拉取 Blob 预览并叠加 Canvas 水印 |

---

## 🏗️ 系统架构

```mermaid
flowchart LR
    U["浏览器 (管理员 / 学生)"] -->|"HTTPS 443 / HTTP 301"| NGX["Nginx 反向代理 & 静态托管\n(Let's Encrypt 免费 IP/域名证书)"]
    NGX --> FE["Vue 3 + Vite 构建产物\n(/opt/archives/frontend/dist)"]
    NGX -->|"/api/* (forward-headers-strategy)"| BE["Spring Boot 3.5.3 + MyBatis-Plus\n(127.0.0.1:8080, JDK 25)"]
    BE --> DB[("MySQL 8.0\narchives_management")]
    BE --> FS["本地文件存储\nstorage/archives/YYYY/MM/"]
    BE -->|"POST /ocr/transcript (127.0.0.1)"| OCR["RapidOCR FastAPI 服务\n(127.0.0.1:8009)"]
    OCR -->|"ONNX CPU 离线推理"| MODEL["RapidOCR 本地模型\n+ PyMuPDF PDF 渲染"]
```

---

## 🛠️ 技术栈

### 后端（`backend/`）
| 技术 | 版本 | 说明 |
| :--- | :--- | :--- |
| Java | 25 LTS | 开发与运行环境 |
| Spring Boot | 3.5.3 | 核心应用框架 |
| Spring Security | 6.x | 无状态认证与角色权限控制 |
| MyBatis-Plus | 3.5.12 | 持久层框架与分页插件（含 `mybatis-plus-jsqlparser`） |
| MySQL | 8.0 | 关系型数据库（`utf8mb4_unicode_ci`） |
| Apache POI | 5.4.0 | `poi-ooxml` 格式化 Excel（`.xlsx`）汇总表导出 |
| ip2region | 2.7.0 | 本地离线 IP 归属地解析（`省 · 市 · 运营商`，零外网调用） |
| JJWT | 0.12.6 | 无状态 JWT 签发与校验（HS256） |
| BCrypt | — | 密码安全哈希 |
| Lombok | 1.18.48 | 简化样板代码（兼容 JDK 25） |
| JUnit 5 | — | 核心安全、哈希与导出单元测试 |

### 前端（`frontend/`）
| 技术 | 版本 | 说明 |
| :--- | :--- | :--- |
| Vue | 3.5.x | 组合式 API（`<script setup>`） |
| Vite | 6.4.x | 构建工具与开发服务器 |
| Vue Router | 4.5.x | 路由与双角色导航守卫 |
| Pinia | 2.3.x | 认证状态管理 |
| Element Plus | 2.9.x | UI 组件库（含 `el-image-viewer` 全屏灯箱预览） |
| ECharts | 5.6.x | 专业/学院双维度柱状图与完整度环形图 |
| Axios | 1.7.x | 拦截器、Token 注入、401 跳转与 Blob 下载 |

### OCR 服务（`ocr-service/`）
| 技术 | 版本 | 说明 |
| :--- | :--- | :--- |
| Python | 3.12 | 独立 `.venv` 虚拟环境 |
| FastAPI | 0.115+ | OCR HTTP 接口与 Swagger 调试页 |
| Uvicorn | 0.32+ | ASGI 服务器（仅监听 `127.0.0.1:8009`） |
| rapidocr-onnxruntime | 1.4.4 | 轻量离线中文印刷体 OCR 引擎 |
| PyMuPDF (`fitz`) | 1.24+ | PDF 页面转高清 RGB 图像（200 DPI） |
| Pillow / NumPy | — | 方向矫正、ROI 区域裁剪与自适应缩放 |

---

## 🧩 功能模块

```text
👑 管理员 ADMIN
   ├─ 数据概览
   │    └─ 档案总览 (/dashboard)
   │         ├─ 4 张实时 KPI 卡片（在籍建档学生、学院/专业数、完整档案率、待处理事项）
   │         ├─ 柱状图支持「专业 / 学院」一键切换 + 档案完整度与状态环形图（ECharts）
   │         └─ 最近归档记录（点击直达档案详情）
   ├─ 档案管理
   │    ├─ 成绩档案 (/student/records)
   │    │    ├─ 基础筛选：学院、专业、班级联动、姓名/学号/档案编号搜索
   │    │    ├─ 高级筛选：入学年份、档案完整度、GPA 区间、CET4 / CET6 通过状态
   │    │    ├─ 批量导出：支持勾选指定学生或按当前筛选条件导出 Excel (.xlsx) / 规范命名 ZIP
   │    │    └─ 行操作：查看、下载、补充上传、人工校对编辑、级联删除
   │    ├─ 上传文档 (/file/upload)
   │    │    ├─ 模式切换：「自动识别归档」 / 「给指定学生上传」
   │    │    ├─ 支持 JPG / PNG / WEBP / PDF / ZIP 拖拽批量上传（单文件 ≤ 50MB）
   │    │    ├─ SHA-256 自动查重拦截（重复文件跳过入库并明确提示已有档案）
   │    │    └─ 上传与识别记录表（置信度展示、重试识别、手动指定学生、删除）
   │    ├─ 文档列表 (/document/list)
   │    │    └─ 查看本人上传的档案清单
   │    └─ 档案详情 (/document/detail/:id)
   │         ├─ 左侧鉴权 Blob 预览（灯箱放大/缩小/旋转、PDF 内嵌、半透明防泄露水印）
   │         ├─ 一键「完整性核验」：重算磁盘 SHA-256 与入库记录实时比对
   │         ├─ 右侧元数据与学业汇总人工校对表单 + OCR 原始识别行排错折叠面板
   │         └─ 支持下载原件
   ├─ 安全审计
   │    └─ 操作日志 (/audit/logs)
   │         └─ 按动作类型、角色、结果（成功/失败/已拦截）、日期范围与关键词/IP 多维筛选
   └─ 账户功能：修改密码弹窗、退出登录

👤 学生 STUDENT（菜单精简，严格数据隔离）
   ├─ 我的档案 (/document/list)
   │    ├─ 首次使用初始密码（学号）登录时顶部提示修改密码
   │    └─ 检索、查看与下载本人名下已归档电子档案
   ├─ 档案详情 (/document/detail/:id)
   │    ├─ 鉴权原件预览（叠加包含本人学号、姓名与时间的防泄露水印） + 完整性核验
   │    └─ 只读元数据与学业汇总描述表（无编辑表单与 OCR 排错信息）
   └─ 越权拦截：前端路由守卫与后端接口归属校验双重拦截（403）
```

---

## 📁 项目结构

```text
archives-management/
├── backend/                          # Spring Boot 3.5.3 后端
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/archives/
│       │   ├── ArchivesApplication.java
│       │   ├── common/               # Result、BizException、GlobalExceptionHandler
│       │   ├── config/               # ArchiveProperties、MybatisPlusConfig、DataInitializer
│       │   ├── controller/           # AuthController、StudentController、ArchiveController、AuditController
│       │   ├── dto/                  # AuthDtos、ArchiveDtos、OcrResultDto
│       │   ├── entity/               # SysUser、StudentProfile、ArchiveDocument、ArchiveFile、AuditLog
│       │   ├── mapper/               # MyBatis-Plus BaseMapper 接口
│       │   ├── security/             # AuthUser、JwtUtil、JwtAuthenticationFilter、SecurityConfig
│       │   └── service/              # AuthService、ArchiveService、AuditLogService、ExcelExportService、FileStorageService、OcrClient、WatermarkUtil
│       ├── main/resources/
│       │   ├── application.yml
│       │   └── application-local.yml.example
│       └── test/java/com/archives/
│           └── ArchiveCoreTests.java # JWT、Zip-Slip 防护、SHA-256 与 Excel 导出单元测试
├── frontend/                         # Vue 3 + Vite 前端
│   ├── package.json
│   ├── vite.config.js
│   └── src/
│       ├── components/               # SecureFilePreview.vue、WatermarkOverlay.vue
│       ├── layouts/                  # MainLayout.vue
│       ├── router/                   # 路由与角色守卫
│       ├── stores/                   # Pinia 认证状态
│       ├── utils/                    # request.js、fileHelper.js
│       └── views/                    # Login、Dashboard、StudentRecords、FileUpload、DocumentList、DocumentDetail、AuditLogs
├── ocr-service/                      # 本地离线 RapidOCR FastAPI 服务
│   ├── requirements.txt
│   ├── main.py                       # HTTP 服务入口（127.0.0.1:8009）
│   ├── parser.py                     # 双区域 ROI 裁剪 + 锚点正则 + 整图兜底解析器
│   └── benchmark_100.py              # 本地批量识别基准脚本
├── sql/
│   ├── schema.sql                    # 完整 5 表建库 DDL
│   └── migrate-v2-audit.sql          # 已有库增量创建 audit_log 迁移脚本
├── deploy/                           # Linux 生产部署脚本与配置
│   ├── setup-server.sh               # Ubuntu 24.04 一键部署脚本
│   ├── nginx.conf                    # Nginx 反向代理与 HTTPS 模板
│   ├── archives-backend.service      # systemd 后端服务
│   └── archives-ocr.service          # systemd OCR 服务
├── scripts/
│   ├── start-all.ps1                 # Windows 一键启动脚本
│   └── start-all.bat
└── .gitignore
```

---

## 🗄️ 数据库设计

数据库名：`archives_management`（`utf8mb4` / `utf8mb4_unicode_ci`），共 **5 张核心表**（建表脚本：`sql/schema.sql`）。

```mermaid
erDiagram
    sys_user ||--o| student_profile : "STUDENT 关联"
    student_profile ||--o{ archive_document : "拥有档案文档"
    archive_document ||--o{ archive_file : "关联附件文件"
    sys_user ||--o{ archive_document : "上传操作人"
    sys_user ||--o{ audit_log : "审计留痕"

    sys_user {
        bigint id PK
        varchar username UK "admin 或 学号"
        varchar password_hash "BCrypt"
        varchar real_name
        varchar role "ADMIN / STUDENT"
        tinyint must_change_pwd
        tinyint status
        datetime created_at
    }
    student_profile {
        bigint id PK
        bigint user_id FK
        varchar student_no UK
        varchar archive_code UK "ARC-学号"
        varchar name
        varchar gender
        varchar college
        varchar major
        varchar class_name
        date enrollment_date
        varchar duration
        decimal total_credits
        decimal avg_score
        decimal gpa
        int cet4_score
        int cet6_score
        decimal pe_score
        tinyint archive_complete
    }
    archive_document {
        bigint id PK
        bigint student_id FK
        varchar archive_code
        varchar doc_type
        varchar title
        varchar status "PENDING/RECOGNIZING/ARCHIVED/UNRECOGNIZED/FAILED"
        varchar source_mode "AUTO_OCR/MANUAL"
        decimal ocr_confidence
        json ocr_raw_json
        varchar remark
        bigint uploaded_by FK
        datetime archived_at
    }
    archive_file {
        bigint id PK
        bigint document_id FK
        varchar original_name
        varchar display_name
        varchar storage_path
        varchar mime_type
        varchar ext
        bigint file_size
        char sha256 "索引，用于查重与防篡改核验"
        int sort_order
    }
    audit_log {
        bigint id PK
        bigint user_id
        varchar username
        varchar real_name
        varchar role
        varchar action
        varchar target_type
        varchar target_id
        varchar detail
        varchar ip_addr
        varchar result "SUCCESS / FAIL / BLOCKED"
        datetime created_at
    }
```

---

## 🔌 API 接口

| 分组 | 方法与路径 | 权限 | 说明 |
| :--- | :--- | :--- | :--- |
| 健康检查 | `GET /api/health` | 公开 | 服务健康检查 |
| 认证 | `POST /api/auth/login` | 公开 | 登录签发 JWT（记录审计） |
| 认证 | `GET /api/auth/me` | 已登录 | 当前用户信息与学号 |
| 认证 | `POST /api/auth/change-password` | 已登录 | 修改密码并清除首次改密提示 |
| 统计看板 | `GET /api/dashboard/stats` | `ADMIN` | 实时 KPI、学院分布、专业分布、近期归档 |
| 学生档案 | `GET /api/student/records` | `ADMIN` | 多条件高级分页查询（院系/班级/年份/GPA/四六级/完整度/关键词） |
| 学生档案 | `GET /api/student/options` | `ADMIN` | 学院、专业、班级联动及入学年份筛选选项 |
| 批量导出 | `GET /api/student/export/excel` | `ADMIN` | 导出勾选或当前筛选学生的 `.xlsx` 汇总表 |
| 批量导出 | `GET /api/student/export/zip` | `ADMIN` | 打包导出规范命名的原件 `.zip`（单次上限 200 人） |
| 学生维护 | `PUT /api/student/{id}` | `ADMIN` | 人工校对更新学生档案信息 |
| 学生维护 | `DELETE /api/student/{id}` | `ADMIN` | 级联删除学生档案、账号与物理文件 |
| 上传与 OCR | `POST /api/file/upload` | `ADMIN` | 多文件/ZIP 上传、SHA-256 查重与自动识别归档 |
| 上传与 OCR | `GET /api/file/uploads` | `ADMIN` | 查询上传与识别任务记录 |
| 上传与 OCR | `POST /api/file/uploads/{docId}/recognize` | `ADMIN` | 重新触发单条 OCR 识别 |
| 上传与 OCR | `POST /api/file/uploads/{docId}/assign` | `ADMIN` | 手动指定已有学生或新建档案并归档 |
| 文档与附件 | `GET /api/document/user/list` | 已登录 | 本人名下档案分页列表 |
| 文档与附件 | `GET /api/document/detail/{docId}` | 本人/`ADMIN` | 档案详情、元数据、OCR 原始行与附件列表 |
| 文档与附件 | `PUT /api/document/{docId}/proofread` | `ADMIN` | 保存人工校对并更新归档 |
| 文档与附件 | `DELETE /api/document/{docId}` | `ADMIN` | 删除文档及物理文件 |
| 完整性核验 | `GET /api/file/{fileId}/verify` | 本人/`ADMIN` | 实时重算文件 SHA-256 并与入库值比对 |
| 文件流 | `GET /api/file/preview/{fileId}` | 本人/`ADMIN` | 鉴权流式预览（`X-Content-Type-Options: nosniff`） |
| 文件流 | `GET /api/file/download/{fileId}` | 本人/`ADMIN` | 鉴权下载（可选开启下载图片水印） |
| 操作审计 | `GET /api/audit/logs` | `ADMIN` | 分页筛选全量操作审计日志 |

---

## 🔍 OCR 识别服务详解

服务位于 `ocr-service/`，监听 `http://127.0.0.1:8009`（提供 `GET /health`、`POST /ocr/transcript` 与 Swagger 调试页 `/docs`）。

- **双区域 ROI 紧凑裁剪**：
  - 头部元数据区（`y: 6.8%~11.8%`，宽缩至 `1600px`，关闭非必要方向分类器）：按坐标行聚合后通过锚点边界正则提取 `学号 / 姓名 / 性别 / 学院 / 专业 / 班级 / 入学日期 / 学制`，并针对 `入学口期`、`平均学分积` 等常见 OCR 形近错字自动归一化。
  - 右下学业汇总区（`x: 62%~98%, y: 48%~80%`，宽缩至 `860px`）：提取 `获得总学分 / 平均学分绩 / GPA / CET4 / CET6 / 体测`；未命中时自动扩宽重试。
- **整图兜底**：当头部未提取出学号时自动缩放整图（长边 ≤ 1600px）并开启方向分类器进行整图 OCR。
- **PDF 支持**：通过 PyMuPDF 按 200 DPI 将第 1 页渲染为图像后走同一识别管线。
- **性能与精度**：采用 `RapidOCR(intra_op_num_threads=2)`，在 `3648×2728` 横版成绩单样本上 14 项核心字段提取成功率达 **100%**，正常单张耗时约 **3~6 秒**。

---

## 🚀 快速开始

### 1. 环境要求
- JDK **25** · Maven **3.9+** · MySQL **8.0+**
- Node.js **20+** / npm · Python **3.12+**

### 2. 初始化数据库与本地配置
```sql
SOURCE sql/schema.sql;
```
> 若为已有旧库升级，仅需执行增量脚本 `sql/migrate-v2-audit.sql` 创建 `audit_log` 表即可，无损保留原有档案与账号。

复制配置模板并填写数据库账密与至少 32 字节随机 JWT 密钥（`application-local.yml` 已被 `.gitignore` 排除，切勿入库）：
```bash
Copy-Item backend/src/main/resources/application-local.yml.example backend/src/main/resources/application-local.yml
# Linux/macOS 使用: cp backend/src/main/resources/application-local.yml.example backend/src/main/resources/application-local.yml
```

同时在 `application-local.yml` 中按需覆盖本地文件存储路径（默认配置可通过环境变量或 `local` profile 调整）：
```yaml
archive:
  storage-root: /path/to/storage
```

### 3. 安装依赖并启动
```bash
# 1) 创建 OCR 虚拟环境并安装依赖
cd ocr-service
python -m venv .venv
# Windows: .venv\Scripts\python.exe  |  Linux/macOS: .venv/bin/python
.venv/bin/pip install -r requirements.txt

# 2) 安装前端依赖
cd ../frontend
npm install

# 3) 启动 OCR 服务（127.0.0.1:8009）
cd ../ocr-service
.venv/bin/python main.py

# 4) 新终端启动 Spring Boot 后端（localhost:8080）
cd backend
mvn spring-boot:run

# 5) 新终端启动前端开发服务（localhost:5173）
cd frontend
npm run dev
```

启动后访问 `http://localhost:5173`（后端健康检查：`http://localhost:8080/api/health`；OCR 调试文档：`http://127.0.0.1:8009/docs`）。

### 4. 运行测试与构建
```bash
# 后端单元测试与打包（JWT、Zip-Slip 防护、SHA-256、Excel 导出）
cd backend && mvn test package

# 前端生产构建
cd ../frontend && npm run build
```

---

## 🌐 生产部署与 HTTPS

仓库 `deploy/` 目录内置了完整的 **Ubuntu 24.04（建议 2核4G）** 部署方案：
- `deploy/setup-server.sh`：自动配置 2GB Swap、安装 Nginx / MySQL 8 / JDK 25 / Python RapidOCR venv、生成随机强 MySQL 账密与 JWT 密钥、配置 `systemd` 开机自启并自检。
- `deploy/nginx.conf`：SPA 路由兜底、`client_max_body_size 200m`（防止上传原图报 413）、`proxy_read_timeout 180s`（防止批量 OCR 报 504）以及 `http -> https` 301 重定向。
- `application.yml` 已启用 `server.forward-headers-strategy: native`，确保 Nginx 反代 HTTPS 时 Spring Security 正确识别 `https://` Origin，避免登录触发 `403 Invalid CORS request`。
- **零域名免费 HTTPS**：支持使用 `acme.sh` + Let's Encrypt `shortlived` 配置为公网 IP 签发受浏览器信任的免费 SSL 证书并配置 cron 自动续期；若拥有已备案域名，可替换 `server_name` 签发标准 90 天证书。

---

## 🛡️ 安全与默认账号说明

- **管理员账号**：后端首次启动由 `DataInitializer` 自动以 BCrypt 加密创建初始管理员账号（用户名与初始密码均为 `admin`，如已存在则不会覆盖）；**公网部署后请务必第一时间登录修改密码**。
- **学生账号**：通过 OCR 自动归档或手动建档时自动创建 `学号 / 学号` 账号，学生首次登录后页面顶部会弹出修改密码提醒条。
- **安全边界**：
  - 除 `/api/health` 与 `/api/auth/login` 外全部接口均需 JWT 鉴权；MySQL（`3306`）、OCR（`8009`）、后端（`8080`）仅监听 `127.0.0.1`，仅对外开放 `80` / `443`。
  - 上传校验文件类型白名单与 50MB 单文件上限，ZIP 解压防御 Zip-Slip 路径穿越与压缩炸弹。
  - 在线预览默认采用前端 Canvas 半透明水印（不篡改原件），后端预留 `archive.watermark.on-download` 开关（默认 `false`），按需可改为服务端实时合成下载水印。
  - `.gitignore` 已严格排除 `application-local.yml`、`storage/`、原始测试样本目录及本地识别报告。

---

## 🤝 参与贡献

欢迎提交 Issue 与 Pull Request：
1. Fork 本仓库
2. 创建特性分支（`git checkout -b feat/your-feature`）
3. 提交更改（`git commit -m "feat:描述你的改动"`）
4. 推送分支并发起 Pull Request

## 📄 开源说明

本项目仅供学习与交流使用。如需在生产环境部署，请务必修改所有默认口令与密钥，并确保符合所在地区的数据安全与隐私合规要求。
