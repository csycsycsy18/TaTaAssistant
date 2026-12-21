# 塔塔攻略站 · 课程演示
单人版已获教师同意。默认是玩家手册，点右上角管理员登录进入审核台。未发布时仍可搜索图鉴。编辑先筛待核阵容，点下一待核格，再按图选塔。请在刷新前保存，未保存的改动会丢失。

实测环境包括 Windows 的 SQLite，另用 Ubuntu 临时实例 MySQL 8.4.8 + Valkey 9.0.6 独立验证。可通过 MYSQL_PORT 指定端口。integration.py 仅限一次性空测试库，需明确设置 TATA_TEMP_TEST=yes。不要连接已有库。Firefox 测试需先执行 python -m playwright install firefox，再设置环境变量 TEST_BROWSER=firefox 运行 verify.py。未设置时使用 Edge。
在可信的本机环境下，Windows PowerShell 进入本目录执行以下命令。推荐 Python 3.11。
```powershell
python -m venv .venv
.\.venv\Scripts\python -m pip install -r requirements.txt
$env:EDITOR_KEY='请换成至少八位英文数字'
.\.venv\Scripts\python -m uvicorn main:app --host 127.0.0.1 --port 8000
```
口令请用 ASCII 字母数字（示例中的中文提示必须替换）。浏览器访问 http://127.0.0.1:8000 。本机 SQLite 首次生成 demo.db。当前工作区另可直接运行 start.cmd 使用已安装依赖。不要同时启动两个实例。
## 正式部署方案（未实测）
安装 Docker Compose，在 .env 给 EDITOR_KEY 和 MYSQL_PASSWORD 各设一个不同的随机英文数字串，执行 docker compose up --build。使用独立 MySQL 数据卷，不会继承 SQLite 的改动。数据库与 Redis 仅在容器网络中可见。限可信教学局域网，手机同网访问 http://电脑局域网IP:8000 。服务未配置 HTTPS，不可直接公开。缓存只放静态图鉴，换图鉴时删除 tata:forms:v1 或更换版本键，攻略始终读库。
## 演示
1. 电脑管理员登录。选择第 5 关，待核格未补齐时尝试发布，应被拦截。点击第二行第一列选电财喵，第三列选改头浣面，对照原录像后发布。也可直接发布已完整的第 1 关。
2. 在独立手机浏览器刷新并输入覆盖的关卡号，点格查看名称，提交纠错。电脑刷新、核实、改正、重新发布，再点标记已处理。调试接口见 /docs。
3. 编辑变更后先保存再刷新。保存草稿会撤下已发布记录。退出页面不会保留口令。
## 测试
在安装了 Edge 的电脑，另装 pip install playwright httpx，执行 python verify.py。测试使用临时 SQLite 与独立浏览器上下文。文档生成需 python-docx，模板在下载目录。extract.py 仅供持有原始数据的开发环境重建快照，正常运行无需私有数据库或录像。
## 边界
原安卓项目保留在原目录。课程版用 41 章早期 24 段识别快照，未接在线识别、安卓同步和多人账号。图鉴来自已有项目，仅供课程内部演示，公开前确认授权。Vue 3.5.13 来源 npm vue 包。提交前核实组队、选题及技术替换审批、时间记录与学校 AI 使用要求。

## 当前版本
玩家可直接查攻略、发表评论建议和提交阵容。管理员在审核投稿中通过或拒绝，只有通过后才新增公开攻略。臭臭图鉴读取 web/enemies/list.json，包含72条记录，支持名称与技能搜索、类型与属性筛选。全新安装默认使用第41章草稿，本机展示的10套已发布记录不随源码分发。
