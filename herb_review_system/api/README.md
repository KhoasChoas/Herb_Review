# 中草药智能复核 API（本地 / 预留上线）

## 功能概览

- **版本前缀**：`/api/v1`（便于网关与灰度）
- **数据库**：默认 **SQLite**（`../data/herb_review.db`）；设置 `DATABASE_URL` 即可切换 **PostgreSQL**（需安装 `psycopg[binary]` 等驱动后自行调整 URL 前缀）
- **认证**：`POST /api/v1/auth/login` 签发 JWT；开发环境可配合 `X-Dev-Pharmacist-Id`（见 `.env.example`）
- **业务**：处方检索与详情（含**全量**药材行）、复核会话创建（自动为每味药生成 `session_steps` 占位）、步骤 PATCH、科主任汇总只读接口
- **分析接口**：`director_work_overview` 与 `director_error_resolution_timeline` 都已开放只读 API
- **识图落盘**：`POST /api/v1/recognition/herb` 成功后会把本次上传的图写入本地目录（默认 `herb_review_system/data/herb_step_images/`，可用环境变量 **`HERB_STEP_IMAGE_DIR`** 改为本机任意路径），目录按 `YYYY/MM/DD` 分层；同一步再次识别时会替换旧图并清理旧文件。`session_steps.image_uri` 保存为 **`/static/herb-step-images/<年>/<月>/<日>/<文件名>`**；同一进程内已挂载静态文件，浏览器或 App 可用 **`http(s)://<主机>:<端口>/static/herb-step-images/<年>/<月>/<日>/<文件名>`** 访问（App 会按 `herbApi.baseUrl` 自动拼主机）。

## 快速启动

```bash
cd herb_review_system/api
python -m venv .venv
.venv\Scripts\activate
pip install -r requirements.txt
copy .env.example .env
python -m uvicorn app.main:app --reload --host 0.0.0.0 --port 8000
```

浏览器打开：`http://127.0.0.1:8000/docs`（Swagger UI）。可在 Swagger 中调用 **`GET /api/v1/diagnostics/integration`**，返回数据库与 `director_work_overview` 视图是否可用的分步结果（便于对照 App 上的自检面板）。

确保已存在数据库文件（可先运行 `database/import_from_excel.py`）。

### 真机 / 热点联调注意

- **WLAN IPv4 会变**：换 Wi‑Fi 或改连手机热点后，用 `ipconfig` 看 **「无线局域网适配器 WLAN」** 的新地址；不要用 **VMware VMnet** 等虚拟网卡 IP。App 的 `herbApi.baseUrl` 须与该地址一致并**重新编译安装**。
- **若日志里刚出现 `Uvicorn running` 立刻 `Shutting down`**：说明进程已结束——请勿关闭运行 uvicorn 的窗口，也不要误按 **Ctrl+C**；可双击同目录 **`run_uvicorn_8000.bat`**（先 `activate` 虚拟环境）以免误以为「一闪就退出」。
- **本机先验**：服务运行时访问 `http://127.0.0.1:8000/health` 应返回 JSON；再测手机上的 `http://<WLAN_IP>:8000/docs`。

可选：若要用 `fastapi.testclient` 做本地冒烟测试，请额外安装 `httpx`（`pip install httpx`）。

若本地图片目录积累了历史孤儿文件，可先做预览扫描：

```bash
cd herb_review_system/api
python scripts/cleanup_step_images.py
```

确认输出里的 `orphan_files` 无误后，再执行实际删除：

```bash
cd herb_review_system/api
python scripts/cleanup_step_images.py --apply --prune-empty-dirs
```

## 上线预留

- 设置环境变量 `DATABASE_URL` 指向 PostgreSQL
- 设置 `JWT_SECRET`、`CORS_ORIGINS`（逗号分隔具体域名）
- 将 `DEV_ALLOW_HEADER_AUTH=0`
- 可选：在 `API_ROOT_PATH` 填入反向代理子路径（如 `/herb-api`），与 `uvicorn` / Nginx 对齐

## Docker（可选）

```bash
docker build -t herb-review-api ./herb_review_system/api
docker run -p 8000:8000 -e DATABASE_URL=... -e JWT_SECRET=... herb-review-api
```
