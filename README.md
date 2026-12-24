# 🎵 Amazing Music House · V3

基于 Vue3 + TypeScript + Spring Boot 的自托管音乐平台（V3）。

> V3.3.5 工作线快照 · 2026-12-24

## 仓库内容

- `music-platform/`：Spring Boot 后端、Vue3 + Element Plus 管理端、FastAPI 推荐服务端（Recommend AI）
- `vue3-cloud-music-master/`：Vue3 + TypeScript + Vite 听歌端（网页 / 桌面 Electron）
- `docs/screenshots/v3/`：本机测试实拍截图

## V3 主要特性

- **听歌端**：搜索、发现、歌单、评论、逐字歌词/增强 LRC、响应式窗口适配；V8 玻璃反射唱盘 + 专辑色高光与 halo
- **推荐系统**：五类受控标签召回、向量召回、AI 决策层、每日推荐、风格推荐、AI 伴听/角色人设
- **管理端**：歌曲/歌手/专辑、标签、推荐、运营状态总览、评论与用户管理
- **后端**：Spring Boot 3.x（Boot 3 升级线）+ Flyway 数据库迁移 + 本地文件存储 / OBS 兼容
- **曲库增强**：酷狗曲库导入与去重、封面对齐、逐字 LRC、标签台账落库（`song_tag` 受控标签 + `song_ledger_profile` 原始台账）、BGE-M3 向量、向量自动补算与删歌派生数据清理
- **隐私**：性别/生日/地区/简介可见性开关，公开主页按可见性过滤；管理员资料编辑限制

## 截图

### V8 唱盘 + 专辑色高光

![V8 唱盘](docs/screenshots/v3/01-v8-disc-gloss.png)

### 增强逐字歌词（KRC → LRC 行内时间戳）

![逐字歌词](docs/screenshots/v3/02-enhanced-lyric.png)

### 发现页

![发现页](docs/screenshots/v3/03-listener-discovery.png)

### 资料可见性设置

![资料可见性](docs/screenshots/v3/04-profile-privacy.png)

## 本地启动（概要）

环境：MySQL 3307（本地测试库）、Redis 6379、JDK 17+、Node.js、Python 虚拟环境。

```powershell
# 后端（在 music-platform/music-server，先加载 .env.local 并指向本地 3307）
java -jar target\music-server-1.0.1.jar

# 推荐服务端
cd music-platform\recommend-ai
.\.venv\Scripts\python.exe -m uvicorn app:app --host 127.0.0.1 --port 8090

# 听歌端
cd vue3-cloud-music-master
npm run dev          # 开发模式 http://localhost:5175
# 或 npm run preview # 构建后预览 http://localhost:5050

# 管理端
cd music-platform\music-web
npm run dev          # http://localhost:5174
```

各目录内 `.env.example` 是配置模板；**本仓库不包含 `.env.local`、密钥、数据库 dump、音频/封面/歌词素材**。

## 说明

本仓库是源代码与界面截图备份；曲库媒体与数据库不随代码分发。演示截图来自本机测试环境。
