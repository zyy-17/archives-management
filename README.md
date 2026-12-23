# 📁 Archives Management — 学生成绩单电子档案管理系统

<p align="center">
  <b>基于 Spring Boot 3（JDK 25）+ Vue 3 + FastAPI + RapidOCR 的全栈电子档案管理平台</b><br/>
  离线 OCR 自动识别 · 智能归档建号 · 双角色权限隔离 · 安全预览水印 · 真实数据看板
</p>

---

## 📖 目录

- [项目简介](#-项目简介)
- [项目背景](#-项目背景)
- [系统架构](#-系统架构)
- [技术栈](#-技术栈)
- [功能模块](#-功能模块)
- [项目结构](#-项目结构)
- [数据库设计](#-数据库设计)
- [前端设计](#-前端设计)
- [后端 API 接口](#-后端-api-接口)
- [OCR 识别服务详解](#-ocr-识别服务详解)
- [快速开始](#-快速开始)
- [在 IntelliJ IDEA 中启动](#-在-intellij-idea-中启动)
- [默认账号](#-默认账号)
- [安全与隐私说明](#-安全与隐私说明)
- [后续可扩展方向](#-后续可扩展方向)

---

## 📝 项目简介

Archives Management 是一套面向高校场景的**学生成绩单电子档案管理系统**，打通「批量上传扫描件 → 本地离线 OCR 自动提取元数据与学业汇总 → 自动建档与生成学生账号 → 人工校对 / 手动指定归档 → 双角色检索预览与下载」的完整业务闭环：

- 🔍 **本地离线 OCR 自动识别**：基于 RapidOCR（ONNX Runtime）纯 CPU 推理，零公网上传保护学生隐私；支持 JPG / PNG / WEBP / PDF 单文件与 ZIP 批量解压识别
- ⚡ **自动建档与建号**：从成绩单图像提取学号、姓名、性别、学院、专业、班级、入学日期、学制及学业汇总（总学分、平均学分绩、GPA、CET4、CET6、体测），自动建立档案并创建 `学号 / 学号` 登录账号
- 🧑‍💻 **人工校对与手动兜底**：未识别或异常文件可一键重新识别、手动指定已有学生或新建档案；管理员可在详情页对照原图直接修改并保存识别字段
- 📊 **真实数据可视化看板**：指标卡与 ECharts 图表均实时聚合自 MySQL 数据库（建档学生数、学院/专业数、档案完整率、待处理/失败统计、最近归档动态）
- 🔐 **双角色与资源级权限隔离**：无状态 JWT（免 Redis）+ Spring Security 角色鉴权，学生端仅可见与下载本人名下档案，杜绝越权访问与裸 URL 泄露
- 🛡️ **防泄露水印与安全上传**：文件预览通过 Axios 携带 Bearer Token 拉取 Blob 并叠加半透明斜向水印；ZIP 解压防御 Zip-Slip 路径穿越与超限压缩包

---

## 🌍 项目背景

传统学生成绩单存档依赖人工核对文件名与手动录入，存在以下痛点，本项目逐一解决：

| 痛点 | 本项目解决方案 |
| :--- | :--- |
| 扫描件文件名与学号脱节（如独立随机编号），无法靠文件名映射名单 | 采用离线 RapidOCR 直接识别图像内容，提取真实学号与学生信息自动归档 |
| 调用云端 OCR API 存在学生姓名、学号、成绩外泄风险 | 本地独立 FastAPI + RapidOCR ONNX 服务，全程离线推理，数据不出本机 |
| 传统后台强依赖 Redis，课程演示与本地部署繁琐 | 无状态 JWT + BCrypt 方案，仅需 MySQL 8 即可完整运行 |
| 仪表盘数据静态写死，与实际档案脱节 | 全部统计指标、学院分布、完整度与近期记录均源自数据库实时聚合 |
| 直接 `<img src="/api/...">` 暴露文件 URL 容易越权查看他人档案 | 后端严格校验档案归属，前端带 Token 拉取 Blob URL 预览，并叠加轻量防泄露水印 |
| 单张上传效率低，异常扫描件难以闭环处理 | 支持多文件与 ZIP 批量上传，异常/未识别项支持一键重试识别或手动指定学生 |

---

## 🏗️ 系统架构

```mermaid
flowchart LR
    U["浏览器 (管理员 / 学生)"] --> FE["Vue 3 + Vite + Element Plus + ECharts\n(http://127.0.0.1:5173)"]
    FE -->|"/api/* (JWT Bearer + Axios Blob)"| BE["Spring Boot 3.5.3 + MyBatis-Plus\n(http://127.0.0.1:8080)"]
    BE --> DB[("MySQL 8.0\narchives_management")]
    BE --> FS["本地归档存储\nstorage/archives/YYYY/MM/"]
    BE -->|"POST /ocr/transcript (仅本机 127.0.0.1)"| OCR["RapidOCR FastAPI 服务\n(http://127.0.0.1:8009)"]
    OCR -->|"ONNX CPU 离线推理"| MODEL["RapidOCR 本地模型\n+ PyMuPDF PDF 渲染"]
```

---

## 🛠️ 技术栈

### 后端（`backend/`）

| 技术 | 版本 | 说明 |
| :--- | :--- | :--- |
| Java | 25 | 编程语言（LTS） |
| Spring Boot | 3.5.3 | 核心 Web 框架 |
| Spring Security | 6.x | 无状态认证与角色权限控制 |
| MyBatis-Plus | 3.5.12 | ORM 持久层与分页插件（含 `mybatis-plus-jsqlparser`） |
| MySQL | 8.0 | 关系型数据库（`utf8mb4_unicode_ci`） |
| mysql-connector-j | 9.3.0 | MySQL 驱动 |
| JJWT | 0.12.6 | 无状态 JWT 签发与校验（HS256） |
| BCrypt | — | 密码哈希加密 |
| Lombok | 1.18.48 | 减少样板代码（兼容 JDK 25） |
| JUnit 5 | — | 核心安全与工具单元测试 |

### 前端（`frontend/`）

| 技术 | 版本 | 说明 |
| :--- | :--- | :--- |
| Vue | 3.5.x | 组合式 API（`<script setup>`） |
| Vite | 6.4.x | 构建与开发服务器（代理 `/api` 至后端 `8080`） |
| Vue Router | 4.5.x | 嵌套路由与角色守卫 |
| Pinia | 2.3.x | 登录态与用户信息管理 |
| Element Plus | 2.9.x | UI 组件库（含 `el-image-viewer` 全屏灯箱预览） |
| ECharts | 5.6.x | 学院分布柱状图与档案完整度环形图 |
| Axios | 1.7.x | 请求拦截（Token 注入 / 401 自动跳登录 / Blob 预览下载） |

### OCR 服务（`ocr-service/`）

| 技术 | 版本 | 说明 |
| :--- | :--- | :--- |
| Python | 3.12 | 运行环境（独立 `.venv` 虚拟环境） |
| FastAPI | 0.115+ | 高性能 OCR HTTP 服务框架 |
| Uvicorn | 0.32+ | ASGI 服务容器（仅监听 `127.0.0.1:8009`） |
| rapidocr-onnxruntime | 1.4.4 | 轻量离线中文 OCR 推理引擎（基于 PaddleOCR ONNX） |
| PyMuPDF (`fitz`) | 1.24+ | PDF 页面转高清图片（200 DPI） |
| Pillow / NumPy | — | 图像方向矫正、ROI 区域裁剪与缩放预处理 |

---

## 🧩 功能模块

### 双角色权限视角

```text
👑 管理员 ADMIN
   ├─ 档案总览 (/dashboard)
   │    ├─ 4 项真实 KPI 指标卡（在籍建档学生、学院/专业数、完整率、待处理事项）
   │    ├─ 各学院学生规模柱状图 + 档案完整度与状态环形图（ECharts）
   │    └─ 最近归档记录（点击直达档案详情）
   ├─ 成绩档案 (/student/records)
   │    ├─ 学院 / 班级联动筛选、完整度筛选、姓名 / 学号 / 档案编号模糊搜索
   │    └─ 查看、下载、补充上传、人工校对编辑、级联删除
   ├─ 上传文档 (/file/upload)
   │    ├─ 模式切换：「自动识别归档」 / 「给指定学生上传」
   │    ├─ 支持 JPG / PNG / WEBP / PDF / ZIP 拖拽多文件批量上传（单文件 ≤ 50MB）
   │    └─ 上传与识别记录表（置信度显示、重试识别、手动指定学生建档/归档、删除）
   ├─ 文档列表 (/document/list)
   │    └─ 当前登录账号上传的文档清单检索与查看下载
   ├─ 档案详情 (/document/detail/:id)
   │    ├─ 左侧鉴权 Blob 原件预览（图片灯箱缩放/旋转、PDF 内嵌预览、半透明防泄露水印）
   │    ├─ 右侧识别字段人工校对表单（学号/姓名/院系/学业汇总等）
   │    └─ OCR 原始识别行折叠面板（排错用）与直接下载
   └─ 通用能力：修改密码弹窗、退出登录

👤 学生 STUDENT（菜单精简为 1 项，数据严格限定本人）
   ├─ 我的档案 (/document/list)
   │    ├─ 首次使用初始密码（学号）登录时顶部提示改密
   │    └─ 按档案编号或标题检索本人名下已归档档案、查看与下载
   ├─ 档案详情 (/document/detail/:id)
   │    ├─ 左侧鉴权预览（叠加包含本人学号、姓名与时间的防泄露水印）
   │    └─ 右侧只读元数据与学业汇总描述表（无编辑表单、无 OCR 排错信息）
   └─ 越权保护：手输管理端路由自动拦截重定向；后端接口严格校验归属（403）
```

---

## 📁 项目结构

```text
archives-management/
├── backend/                          # Spring Boot 3.5.3 + MyBatis-Plus 后端
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/archives/
│       │   ├── ArchivesApplication.java
│       │   ├── common/               # Result、BizException、GlobalExceptionHandler
│       │   ├── config/               # ArchiveProperties、MybatisPlusConfig、DataInitializer
│       │   ├── controller/           # AuthController、StudentController、ArchiveController
│       │   ├── dto/                  # AuthDtos、ArchiveDtos、OcrResultDto
│       │   ├── entity/               # SysUser、StudentProfile、ArchiveDocument、ArchiveFile
│       │   ├── mapper/               # MyBatis-Plus BaseMapper 接口
│       │   ├── security/             # AuthUser、JwtUtil、JwtAuthenticationFilter、SecurityConfig
│       │   └── service/              # AuthService、ArchiveService、FileStorageService、OcrClient、WatermarkUtil
│       ├── main/resources/
│       │   ├── application.yml
│       │   └── application-local.yml.example
│       └── test/java/com/archives/
│           └── ArchiveCoreTests.java # JWT、Zip-Slip 防护、SHA-256 单元测试
├── frontend/                         # Vue 3 + Vite + Element Plus + ECharts 前端
│   ├── package.json
│   ├── vite.config.js
│   └── src/
│       ├── components/               # SecureFilePreview.vue、WatermarkOverlay.vue
│       ├── layouts/                  # MainLayout.vue（深色侧边栏 + 顶部导航 + 改密弹窗）
│       ├── router/                   # 路由与角色守卫
│       ├── stores/                   # Pinia 认证状态
│       ├── utils/                    # request.js、fileHelper.js
│       └── views/                    # Login、Dashboard、StudentRecords、FileUpload、DocumentList、DocumentDetail
├── ocr-service/                      # 本地离线 RapidOCR FastAPI 服务
│   ├── requirements.txt
│   ├── main.py                       # HTTP 服务入口（127.0.0.1:8009）
│   ├── parser.py                     # 双区域 ROI 裁剪 + 锚点正则 + 整图兜底解析器
│   └── benchmark_100.py              # 本地批量识别压测脚本
├── sql/
│   └── schema.sql                    # 建库与 4 张核心表 DDL
├── scripts/
│   ├── start-all.ps1                 # 一键启动 OCR + 后端 + 前端
│   ├── start-all.bat                 # Windows 双击启动入口
│   └── seed_80_samples.py            # 断点续传批量预导入演示脚本
├── storage/                          # [已忽略] 运行时归档文件存储
└── .gitignore
```

---

## 🗄️ 数据库设计

数据库名：`archives_management`（字符集 `utf8mb4` / `utf8mb4_unicode_ci`），脚本位于 `sql/schema.sql`。

```mermaid
erDiagram
    sys_user ||--o| student_profile : "STUDENT 关联"
    student_profile ||--o{ archive_document : "拥有档案文档"
    archive_document ||--o{ archive_file : "关联附件文件"
    sys_user ||--o{ archive_document : "上传操作人"

    sys_user {
        bigint id PK
        varchar username UK "admin 或 学号"
        varchar password_hash "BCrypt 哈希"
        varchar real_name
        varchar role "ADMIN / STUDENT"
        tinyint must_change_pwd "首次登录提示改密"
        tinyint status "1启用 0禁用"
        datetime created_at
    }

    student_profile {
        bigint id PK
        bigint user_id FK
        varchar student_no UK "学号"
        varchar archive_code UK "档案编号 ARC-学号"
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
        tinyint archive_complete "1完整 0缺项"
    }

    archive_document {
        bigint id PK
        bigint student_id FK "未识别待指定时可空"
        varchar archive_code
        varchar doc_type "TRANSCRIPT/SUPPLEMENT/OTHER"
        varchar title
        int version_no
        tinyint is_latest
        varchar status "PENDING/RECOGNIZING/ARCHIVED/UNRECOGNIZED/FAILED"
        varchar source_mode "AUTO_OCR/MANUAL"
        decimal ocr_confidence
        json ocr_raw_json "OCR 原始识别行与告警"
        varchar remark
        bigint uploaded_by FK
        datetime archived_at
    }

    archive_file {
        bigint id PK
        bigint document_id FK
        varchar original_name
        varchar display_name
        varchar storage_path "相对 storage/ 的安全路径"
        varchar mime_type
        varchar ext
        bigint file_size
        char sha256 "SHA-256 哈希"
        int sort_order
    }
```

> 说明：底层表结构保留了 `sha256`、`ocr_raw_json`、`version_no`、`is_latest` 字段，便于后续扩展文件查重、防篡改核验等功能。

---

## 🖥️ 前端设计

- **登录页（`/login`）**：深色蓝紫渐变毛玻璃卡片与柔和动态光晕装饰，支持密码显隐与表单校验。
- **管理工作台**：深色固定侧边栏 + 浅色卡片内容区，整体清晰克制；`档案总览` 使用 ECharts 渲染真实柱状图与环形图。
- **安全预览组件（`SecureFilePreview.vue` + `WatermarkOverlay.vue`）**：
  - 使用 Axios 带 `Authorization: Bearer` 请求 `/api/file/preview/{fileId}` 生成 `blob:` URL，组件卸载自动 `revokeObjectURL` 释放内存。
  - 图片点击弹出 Element Plus `el-image-viewer` 灯箱，支持放大、缩小、原始比例与左右旋转；PDF 直接内嵌预览。
  - 叠加 Canvas 动态生成的斜向半透明水印（显示当前登录用户名、姓名与时间，不修改原文件）。

---

## 后端 API 接口

| 分组 | 方法与路径 | 权限 | 说明 |
| :--- | :--- | :--- | :--- |
| 健康检查 | `GET /api/health` | 公开 | 后端健康检查 |
| 认证 | `POST /api/auth/login` | 公开 | 登录并签发 JWT |
| 认证 | `GET /api/auth/me` | 已登录 | 获取当前用户信息与关联学号 |
| 认证 | `POST /api/auth/change-password` | 已登录 | 修改密码并清除首次改密提醒 |
| 统计看板 | `GET /api/dashboard/stats` | `ADMIN` | 实时聚合统计、学院分布与最近归档记录 |
| 学生档案 | `GET /api/student/records` | `ADMIN` | 多条件分页查询学生聚合档案 |
| 学生档案 | `GET /api/student/options` | `ADMIN` | 学院/班级联动选项与学生列表 |
| 学生档案 | `PUT /api/student/{id}` | `ADMIN` | 编辑/人工校对学生信息与学业汇总 |
| 学生档案 | `DELETE /api/student/{id}` | `ADMIN` | 级联删除学生档案、账号及物理文件 |
| 上传与识别 | `POST /api/file/upload` | `ADMIN` | 多文件/ZIP 批量上传（`AUTO_OCR` / `MANUAL`） |
| 上传与识别 | `GET /api/file/uploads` | `ADMIN` | 查询上传与识别任务记录 |
| 上传与识别 | `POST /api/file/uploads/{docId}/recognize` | `ADMIN` | 重新触发单条 OCR 识别 |
| 上传与识别 | `POST /api/file/uploads/{docId}/assign` | `ADMIN` | 手动指定已有学生或新建学生并归档 |
| 文档与附件 | `GET /api/document/user/list` | 已登录 | 当前账号名下档案分页列表 |
| 文档与附件 | `GET /api/document/detail/{docId}` | 本人/`ADMIN` | 文档详情、元数据、OCR 原始行与附件列表 |
| 文档与附件 | `PUT /api/document/{docId}/proofread` | `ADMIN` | 保存人工校对字段并完成归档 |
| 文档与附件 | `DELETE /api/document/{docId}` | `ADMIN` | 删除文档及对应物理文件 |
| 文件流 | `GET /api/file/preview/{fileId}` | 本人/`ADMIN` | 鉴权在线预览（`X-Content-Type-Options: nosniff`） |
| 文件流 | `GET /api/file/download/{fileId}` | 本人/`ADMIN` | 鉴权下载（可选开启下载图片水印） |

---

## 🔍 OCR 识别服务详解

服务位于 `ocr-service/`，监听 `http://127.0.0.1:8009`（提供 `GET /health`、`POST /ocr/transcript` 与 Swagger 调试页 `http://127.0.0.1:8009/docs`）。

### 双区域 ROI 裁剪 + 整图兜底策略
1. **紧凑头部元数据区**（比例 `y: 6.8%~11.8%`，宽缩至 `1600px`，关闭非必要方向分类器）：按坐标行聚合后，用锚点边界正则提取 `学号 / 姓名 / 性别 / 学院 / 专业 / 班级 / 入学日期 / 学制`，并对常见形近错字（如 `入学口期` → `入学日期`、`平均学分积` → `平均学分绩`）做归一化容错。
2. **紧凑右下学业汇总区**（比例 `x: 62%~98%, y: 48%~80%`，宽缩至 `860px`）：提取 `获得总学分 / 平均学分绩 / GPA / CET4 / CET6 / 体测`；若未命中关键指标则自动扩宽至中右区域重试。
3. **整图兜底**：若头部未提取到学号，则自动缩放整图（长边 ≤ 1600px）并开启方向分类执行整图 OCR 后再次匹配。
4. **PDF 支持**：使用 PyMuPDF 按 200 DPI 将第 1 页渲染为 RGB 图像后走相同解析管线。

### 本地调优实测表现
在 80 张统一分辨率 `3648×2728` 横版成绩单扫描件样本上，经 ROI 裁剪优化与 `RapidOCR(intra_op_num_threads=2)` 调优后：
- **学号与全部 14 项核心字段提取成功率**：**80 / 80（100%）**
- **单张平均耗时**：由初版整宽区域约 53s 优化至正常运行时约 **3~6 s/张**

---

## 🚀 快速开始

### 1. 环境准备
- JDK **25**（如本机 `D:\develop\java\jdk`）
- Maven **3.9+**
- MySQL **8.0+**（端口 `3306`）
- Node.js **20+** / npm
- Python **3.12+**

### 2. 初始化数据库与本地配置
```sql
-- 在 MySQL 8 中执行 sql/schema.sql，自动创建 archives_management 库与 4 张表
SOURCE sql/schema.sql;
```

复制配置文件模板并填入本机数据库账号密码与随机 JWT 密钥（`application-local.yml` 已在 `.gitignore` 中忽略，**切勿提交到仓库**）：
```powershell
Copy-Item backend\src\main\resources\application-local.yml.example backend\src\main\resources\application-local.yml
```

### 3. 安装 OCR 依赖与前端依赖
```powershell
# 创建 OCR 虚拟环境并安装依赖
cd ocr-service
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -i https://pypi.tuna.tsinghua.edu.cn/simple -r requirements.txt

# 安装前端依赖
cd ..\frontend
npm install --registry=https://registry.npmmirror.com
```

### 4. 一键启动全部服务
方式 A（双击或运行脚本，启动前先执行 `mvn -DskipTests package` 构建后端 jar）：
```powershell
.\scripts\start-all.bat
```

方式 B（分别在 3 个终端启动）：
```powershell
# 1) OCR 服务（127.0.0.1:8009）
cd ocr-service
.\.venv\Scripts\python.exe main.py

# 2) Spring Boot 后端（localhost:8080）
cd backend
mvn spring-boot:run

# 3) Vue 3 前端（localhost:5173）
cd frontend
npm run dev
```

启动后访问：`http://127.0.0.1:5173`

### 5. 运行测试与构建
```powershell
# 后端单元测试与打包
cd backend
mvn test package

# 前端生产构建
cd ..\frontend
npm run build
```

---

## 💻 在 IntelliJ IDEA 中启动

1. **后端（`backend/`）**
   - 在 IDEA 打开 `backend/pom.xml` 导入为 Maven 项目。
   - `File` → `Project Structure` → `SDK` 选择 **JDK 25**。
   - 直接运行 `com.archives.ArchivesApplication`（源码类路径会自动加载 `application-local.yml`）。
2. **OCR 服务（`ocr-service/`）**
   - **免插件方式**：右上角 `Edit Configurations...` → `+` → `Shell Script` → `Execute: Script text` 填入 `D:\develop\java\archives-management\ocr-service\.venv\Scripts\python.exe main.py`，`Working directory` 设为 `ocr-service` 目录；或直接在 IDEA 底部 `Terminal` 运行 `.\.venv\Scripts\python.exe main.py`。
   - **Python 插件方式**：添加 Existing Python interpreter 指向 `ocr-service\.venv\Scripts\python.exe`，直接运行或断点调试 `main.py`。
3. **前端（`frontend/`）**
   - 在另一个 Terminal 标签运行 `cd frontend && npm run dev`（或新增 `npm` Run Configuration 执行 `dev`）。

---

## 🔑 默认账号

| 角色 | 用户名 | 初始密码 | 说明 |
| :--- | :--- | :--- | :--- |
| 管理员 | `admin` | `admin` | 后端首次启动由 `DataInitializer` 自动以 BCrypt 加密创建（若已存在则不覆盖） |
| 学生 | `学号` | `学号` | 通过 OCR 自动归档或手动建档时自动创建；首次登录后顶部提示修改密码 |

> 生产或公网部署前请务必修改默认管理员密码，并替换 `application-local.yml` 中的 `archive.jwt.secret` 为随机强密钥。

---

## 🛡️ 安全与隐私说明

- **离线识别零外泄**：所有学生成绩单扫描件仅在本机 `127.0.0.1:8009` 完成 RapidOCR 推理，不上传至任何第三方云服务。
- **鉴权与越权防护**：除登录与 `/api/health` 外全部接口需携带 JWT；文件预览/下载按学生归属严格校验，返回 `X-Content-Type-Options: nosniff`。
- **上传安全**：白名单校验扩展名（`jpg/jpeg/png/webp/pdf/zip`）、单文件上限 50MB，ZIP 解压拦截 `..`、绝对路径、盘符前缀及超出条目/总大小限制的压缩包。
- **水印边界说明**：当前预览水印由前端 Canvas 半透明平铺渲染（不篡改归档原件）；前端水印可防常规截图泄露但无法阻止开发者工具抓取原图，后端已预留 `archive.watermark.on-download` 配置开关（默认 `false`），如需下载时强制合成图片水印可设为 `true`。
- **公开仓库脱敏**：`.gitignore` 已严格排除 `application-local.yml`、`storage/`、原始测试样本目录与本地识别报告，确保不含真实数据库密码、密钥或学生隐私数据。

---

## 🗺️ 后续可扩展方向

- 操作审计日志与 SHA-256 重复上传查重 / 防篡改核验
- 班级应归档名单（CSV / Excel）导入与缺交自动比对
- 多条件高级检索（GPA 区间、四六级、入学年份）与 Excel 汇总表 / 规范命名 ZIP 批量导出
- 学生信息勘误与电子证明申请审批流、站内消息通知
- 多维度学业分析看板（专业分布、GPA 分段、四六级通过率）
