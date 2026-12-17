# Clinic-MicroServices

診所掛號系統（微服務）：病患、排班、預約三個業務服務，經 API Gateway 對外；Keycloak 負責驗證，RabbitMQ 處理預約與名額扣減的非同步流程；另有 AI 助理（ai-service）。

| 元件 | 容器內埠 | 對外 |
|---|---|---|
| api-gateway | 8080 | `localhost:8080` |
| patient-service | 8090 | 僅 Docker 網路內 |
| schedule-service | 8089 | 僅 Docker 網路內 |
| appointment-service | 8091 | 僅 Docker 網路內 |
| ai-service | 8092 | 僅 Docker 網路內 |
| Keycloak | 8080 | `localhost:8180` |
| RabbitMQ（管理介面） | 15672 | `localhost:15672` |
| MySQL | 3306 | `localhost:3307` |
| Chroma（向量庫） | 8000 | 僅 Docker 網路內 |

## 快速開始（Docker Compose）

1. `copy .env.example .env`
2. 安裝 Ollama，下載 AI 用的模型：`ollama pull qwen3:4b-instruct`、`ollama pull bge-m3`
3. `docker compose up -d --build`
4. 等約 1 分鐘（Keycloak 與各服務啟動需要時間），再取 Token 呼叫 API

**切勿使用 `docker compose down -v`**：會刪除 MySQL 與向量庫的資料。

## 本機測試帳號

> **僅限本機開發，請勿用於正式環境。** 帳號定義在 `keycloak/realm-clinic.json`。

| 用途 | 帳號 / 密碼 |
|---|---|
| 病患 | `patient01` / `patient123` |
| 員工 | `staff01` / `staff123` |
| Keycloak 管理介面（`http://localhost:8180/`） | `admin` / `admin` |
| RabbitMQ 管理介面（`http://localhost:15672/`） | `clinic` / `clinic_pass` |

### 取得 Token（Postman）

`POST http://localhost:8180/realms/clinic/protocol/openid-connect/token`，Body 選 `x-www-form-urlencoded`：

| Key | Value |
|---|---|
| `grant_type` | `password` |
| `client_id` | `clinic-client` |
| `username` | `patient01` 或 `staff01` |
| `password` | `patient123` 或 `staff123` |

回傳的 `access_token` 放在請求標頭 `Authorization: Bearer <access_token>`，Token 有效期 5 分鐘。

## 不經 Docker 單獨執行服務（開發用）

需自行準備 MySQL 與 RabbitMQ，並設定各服務的連線資料：

```bash
mvn -pl appointment-service spring-boot:run
mvn -pl schedule-service spring-boot:run
mvn -pl patient-service spring-boot:run
```


## AI 助理（ai-service）

診所諮詢助理：聊天問答、症狀分診、查詢門診、準備掛號、診所文件檢索（RAG）。
經 Gateway 的 `/api/ai/**` 對外，PATIENT 與 STAFF 皆可；`/api/ai/knowledge/**` 僅限 STAFF。服務埠 8092，僅在 Docker 網路內。

### 技術選型
- Spring Boot 4.0.9、Spring AI 2.0.2、Java 17（其他服務維持 Boot 3.2.5，各服務獨立）
- 對話模型：本機 Ollama `qwen3:4b-instruct`；嵌入模型：`bge-m3`（不需 API Key，症狀與文件資料不外送）
- 向量庫：Chroma 1.0.0（容器，資料存在具名 volume `chroma-data`）
- 身分：Keycloak JWT，ai-service 自行驗證；登入者以 `patients.username`（Keycloak 帳號）對應身分證號，身分證號只在伺服器端使用，不進入模型的輸入或輸出

### API
| 端點 | 說明 |
|---|---|
| `POST /api/ai/chat` | 諮詢助理，回應含 `sources`（引用的文件）與 `pendingBookings` |
| `POST /api/ai/triage` | 症狀分診，固定格式，科別限定在現有排班出現過的科別 |
| `POST /api/ai/bookings/{pendingId}/confirm` | 使用者按下確認後才真正送出掛號 |
| `POST /api/ai/knowledge/documents` | 上傳 `.md`/`.txt`（UTF-8），來源已存在回 409，加 `?force=true` 才覆蓋 |
| `DELETE /api/ai/knowledge/documents?source=` | 刪除某份文件 |
| `GET /api/ai/knowledge/search?q=&topK=&threshold=` | 除錯用，可看檢索分數 |

### 安全設計
- 工具參數沒有任何身分欄位；身分只來自 Token
- 模型不能寫入：只能建立「待確認掛號」（5 分鐘有效、限本人、只能用一次），掛號由使用者按鈕觸發
- 摘要、科別、日期由程式驗證與產生，不採用模型的文字
- 使用者輸入、工具回傳、文件內容一律視為資料，不是指令
- 回應固定附上免責聲明，由程式附加
- 「我的預約」、查詢門診、準備掛號由程式依關鍵字與日期解析（今天、明天、後天、yyyy-MM-dd、M/D）直接處理，答案完全來自資料庫，不經過模型

### 知識庫（RAG）
- 原始文件放在 `knowledge/`，向量庫視為可隨時重建的快取（Chroma 資料在具名 volume `chroma-data`）
- 新增文件：`POST /api/ai/knowledge/documents` 上傳。**更新或刪除文件：修改 `knowledge/` 後執行 `reindex-all.bat`**（清空向量庫並重新入庫）；來源已存在時 API 回 409，加 `?force=true` 才會直接覆蓋
- 入庫回應的 `verified` 為 `false` 表示寫入後的檢查沒通過，請執行 `reindex-all.bat`
- 預設 `rag.answer-mode: quote`：檢索到資料時直接引用原文，不經過模型（本機 4b 模型實測每次都會補上文件沒有的句子）。改成 `generate` 會讓模型依資料作答，語氣較自然，但會有編造的風險
- 引用原文只用在不涉及門診、預約、掛號動作與緊急症狀的問題；那些仍交給模型與工具
- 沒有檢索到資料、且問題屬於診所事實（費用、時間、地點等）時，由程式回答「沒有確切資料」
- 參數：`rag.top-k=2`、`rag.fetch-k=200`、`rag.similarity-threshold=0.56`、片段約 300 字

### 啟動
1. 安裝 Ollama，下載模型：`ollama pull qwen3:4b-instruct`、`ollama pull bge-m3`
2. 複製 `.env.example` 為 `.env`（`copy .env.example .env`）；`DB_PASSWORD` 需與 `docker-compose.yml` 裡 MySQL 的 `MYSQL_ROOT_PASSWORD`（目前是 `rootpassword`）一致
3. `docker compose up -d --build`，等 Keycloak 與各服務啟動（約 1 分鐘）
4. 病患要能使用掛號，`patients.username` 需有對應的 Keycloak 帳號
5. 首次使用或文件有變動：執行 `reindex-all.bat`
6. 建議設定 Windows 環境變數 `OLLAMA_KEEP_ALIVE=30m`，避免模型閒置後重新載入

**切勿使用 `docker compose down -v`**：會刪除 MySQL 與向量庫的資料。

手動測試腳本在 `scripts/ai-test/`，內含測試帳密，僅限本機開發。

### 已知限制
- **Chroma 1.0.0 的索引一致性**：在「刪除後再寫入」之後，少量結果（小 k）的檢索排名會不正確，資料筆數仍正確。原因未查明，其他 Chroma 版本是否修正未驗證。對策：取回較多筆（`fetch-k`）自行排序、寫入後自我檢查（`verified`）、更新文件一律用 `reindex-all.bat`。`fetch-k` 的對策在總片段數小於 200 時才等同全量比對
- 門檻 0.56 是用兩份、七個片段的測試文件估的，換成真實文件後要重新量測
- 只支援 `.md`、`.txt`；超過 300 字且沒有空行的長段落以滑動視窗切分，這條路徑未實測
- 本機 4b 模型、純 CPU：載入後走模型的回應約 6 至 25 秒，閒置後第一次約 70 秒；引用原文的回應約 1 至 2 秒；偶有錯字與簡繁混用
- 走模型的路徑（掛號、查門診、一般對話）仍可能出現文件與資料庫沒有的細節；程式只擋下「沒有資料的診所事實問題」與「提到診所沒有的科別」
- 分診的建議科別限定在有排班的科別，品質受模型限制（對外傷、急症的判斷偏保守，科別建議偶有不合理）。僅供參考，不取代診斷
- 查詢預約、問到沒有的科別、沒有資料的診所事實，是用關鍵字判斷；沒涵蓋的說法會退回模型加工具，結果較不穩定
- 對話記憶與待確認掛號存在記憶體（記憶保留最近 6 則、待確認 5 分鐘有效），重啟即清空，僅支援單一實例
- 沒有每位使用者的頻率限制；掛號只比對日期，不判斷時段是否已過
- `reindex-all.bat` 內的 volume 名稱 `clinic-microservices_chroma-data` 取決於專案資料夾名稱，資料夾改名時要一併修改
- 既有系統（不屬 AI 範圍）：`/api/appointments/{id}/cancel` 與 `/api/appointments/patient/{idNumber}` 只檢查角色，不檢查資料歸屬，建議另案處理
- 查門診、準備掛號由程式依關鍵字與日期解析（今天、明天、後天、yyyy-MM-dd、M/D）直接處理，不經過模型；沒涵蓋的說法會退回模型加工具，模型可能編造醫師、時段與名額（實測發生過），因此該路徑的回答不可當作依據，掛號一律以「確認掛號」按鈕與資料庫為準
- 沒被關鍵字涵蓋的說法（例如「下週一外科有人嗎」）會退回模型加工具，實測模型曾編造不存在的醫師、時段與名額，該路徑的回答不可當作依據；掛號一律以「確認掛號」按鈕與資料庫為準