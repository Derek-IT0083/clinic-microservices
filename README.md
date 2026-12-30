# Clinic-MicroServices

診所掛號系統（微服務）：病患、排班、預約三個業務服務，經 API Gateway 對外，Keycloak 負責驗證；預約與名額扣減透過 RabbitMQ 非同步處理；另有 AI 助理（聊天、症狀分診、查詢門診與掛號、診所文件檢索）。

- 技術：Spring Boot 3.2.5（業務服務與 Gateway）、Spring Boot 4.0.9 ＋ Spring AI 2.0.2（ai-service）、MySQL 8、RabbitMQ、Keycloak 26、Chroma 1.0、Ollama（本機模型）
- 文件：[架構決策文件 v2](docs/architecture/architecture-decisions-v2.md)、[RAG 效果對照報告](docs/reports/rag-comparison.md)、[部署驗證紀錄](docs/verification/deploy-record.md)、[功能示範指南](docs/demo/demo-guide.md)

## 架構

```mermaid
flowchart LR
    U["使用者 / Swagger UI"] -->|"HTTP + JWT"| GW["api-gateway :8080"]
    GW -->|"驗證簽章"| KC[("Keycloak")]
    GW --> P["patient-service :8090"]
    GW --> S["schedule-service :8089"]
    GW --> A["appointment-service :8091"]
    GW --> AI["ai-service :8092"]
    A -->|"REST：查病患、查排班、加回名額"| P
    A -->|"REST"| S
    A <-->|"掛號請求 / 結果 / 釋放名額"| MQ{{"RabbitMQ"}}
    S <--> MQ
    P --> DB[("MySQL<br/>patient_db / schedule_db / appointment_db")]
    S --> DB
    A --> DB
    AI -->|"REST：查排班、查預約、查身分證號"| S
    AI -->|"REST"| A
    AI -->|"REST（內部端點）"| P
    AI -->|"向量檢索"| CH[("Chroma")]
    AI -->|"對話與嵌入"| OL["Ollama（主機上）"]
```

### 掛號流程（非同步）

```mermaid
sequenceDiagram
    participant C as 使用者
    participant A as appointment-service
    participant Q as RabbitMQ
    participant S as schedule-service
    C->>A: POST /api/appointments（經 Gateway）
    A->>A: 驗證病患、預檢名額、檢查重複，存成 PENDING
    A->>Q: 掛號請求
    A-->>C: 202 Accepted（已受理，不是成功）
    Q->>S: 掛號請求
    S->>S: 處理過就回覆原結果；否則原子扣名額並記錄
    S->>Q: 處理結果
    Q->>A: 處理結果
    A->>A: PENDING 變成 CONFIRMED 或 REJECTED
    Note over A,S: 逾時沒收到結果 → FAILED；之後才收到成功 → 送出釋放名額訊息
```

### AI 助理的處理順序

答案完全由資料庫決定的問題，由程式直接回答，不交給模型；模型只處理剩下的對話。原因見架構決策文件。

```mermaid
flowchart TD
    M["使用者訊息"] --> Q1{"我的預約？"}
    Q1 -->|是| R1["程式查資料庫回答"]
    Q1 -->|否| Q2{"提到診所沒有的科別？"}
    Q2 -->|是| R2["程式回答現有科別"]
    Q2 -->|否| Q3{"查門診或掛號？"}
    Q3 -->|是| R3["程式查資料庫，必要時建立待確認掛號"]
    Q3 -->|否| Q4["檢索診所文件"]
    Q4 --> Q5{"有可靠的片段？"}
    Q5 -->|"沒有，且是診所事實問題"| R4["程式回答：沒有確切資料"]
    Q5 -->|"有，引用原文模式"| R5["直接引用文件原文"]
    Q5 -->|"其他"| R6["模型回答，程式把關"]
```

掛號的寫入由使用者把關：模型和程式只能建立「待確認掛號」（5 分鐘有效、限本人、只能用一次），使用者按下確認後，`POST /api/ai/bookings/{pendingId}/confirm` 才會呼叫既有的掛號 API。身分證號只存在伺服器端，不會進入模型的輸入或輸出。

## 快速開始

需要：Docker（含 Compose 與 BuildKit）、[Ollama](https://ollama.com)（在主機上執行）。

```bat
git clone https://github.com/Derek-IT0083/clinic-microservices.git
cd clinic-microservices
copy .env.example .env
ollama pull qwen3:4b-instruct
ollama pull bge-m3
docker compose up -d --build
```

- 第一次建置約 2 到 3 分鐘（有建置快取時約 130 秒）；啟動到全部服務 healthy 約 2 到 3 分鐘（Keycloak 最慢）。不經 `--build` 的重啟，兩次驗證實測分別為 151 秒與 104 秒（見[部署驗證紀錄](docs/verification/deploy-record.md)）。
- 建議設定 Windows 環境變數 `OLLAMA_KEEP_ALIVE=30m`，避免模型閒置後重新載入。
- 要使用 AI 助理的診所文件問答：`reindex-all.bat`（把 `knowledge/` 的文件重新入庫）。
- 病患要能使用掛號，`patients.username` 必須是對應的 Keycloak 帳號（測試資料見下）。
- 建立示範資料（病患與未來三天的排班）：`powershell -NoProfile -ExecutionPolicy Bypass -File scripts\seed-demo-data.ps1`

**切勿使用 `docker compose down -v`**：會刪除 MySQL 與向量庫的資料。一般的 `down` 與 `up` 不會。

### 本機測試帳號

> **僅限本機開發，請勿用於正式環境。** 帳號定義在 `keycloak/realm-clinic.json`。

| 用途 | 帳號 / 密碼 |
|---|---|
| 病患 | `patient01` / `patient123` |
| 員工 | `staff01` / `staff123` |
| Keycloak 管理介面（`http://localhost:8180/`） | `admin` / `admin` |
| RabbitMQ 管理介面（`http://localhost:15672/`） | `clinic` / `clinic_pass` |

取得 Token：`POST http://localhost:8180/realms/clinic/protocol/openid-connect/token`，Body 用 `x-www-form-urlencoded`：`grant_type=password`、`client_id=clinic-client`、`username`、`password`。回傳的 `access_token` 放在 `Authorization: Bearer <access_token>`，有效期 5 分鐘。

### 端點與埠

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
| Chroma | 8000 | 僅 Docker 網路內 |

## 環境變數

複製 `.env.example` 成 `.env`，`.env` 已被 `.gitignore` 排除，不會進 Git。

| 變數 | 預設 | 說明 |
|---|---|---|
| `DB_HOST` | 無，必填 | MySQL 主機。Docker 網路內用服務名稱 `mysql` |
| `DB_PORT` | 無，必填 | 容器內的 `3306`（對外的 3307 只給本機工具連線） |
| `DB_USER` | 無，必填 | 資料庫使用者，目前是 `root` |
| `DB_PASSWORD` | 無，必填 | **必須與 `docker-compose.yml` 裡 MySQL 的 `MYSQL_ROOT_PASSWORD`（`rootpassword`）一致**。MySQL 的密碼只在資料庫第一次建立時生效，之後改 `.env` 不會改掉它 |
| `RABBITMQ_USER` / `RABBITMQ_PASSWORD` | `clinic` / `clinic_pass` | RabbitMQ 帳密 |
| `APPOINTMENT_TIMEOUT_MINUTES` | `5` | 掛號停在 `PENDING` 超過這個分鐘數就標成 `FAILED` |
| `KEYCLOAK_ADMIN` / `KEYCLOAK_ADMIN_PASSWORD` | `admin` / `admin` | Keycloak 管理員 |
| `OLLAMA_MODEL` | `qwen3:4b-instruct` | 對話模型（須在主機的 Ollama 裡存在） |
| `OLLAMA_EMBEDDING_MODEL` | `bge-m3` | 嵌入模型 |
| `RAG_ENABLED` | `true` | 評測用：關閉檢索 |
| `RAG_ANSWER_MODE` | `quote` | `quote` 檢索到就直接引用原文；`generate` 交給模型依檢索內容作答 |
| `RAG_QUOTE_MIN_SCORE` | `0.605` | 引用原文模式的最低檢索分數；低於它視為沒有可靠的資料 |

其餘（服務之間的網址、`JWK_SET_URI`、`SPRING_DATASOURCE_*` 等）寫在 `docker-compose.yml`，一般不需要改。檢索參數（`top-k=2`、`fetch-k=200`、`similarity-threshold=0.56`、片段約 300 字）在 `ai-service/src/main/resources/application.yaml`，需要重建映像才會生效。

## API 清單

互動式文件（Swagger UI）：`http://localhost:8080/swagger-ui.html`，右上角下拉選單切換四個服務；先取得 Token，按 **Authorize** 貼上（不要加 `Bearer`）。

Swagger UI 操作截圖（四個服務各試一個端點）：

| ai-service：聊天 | patient-service：病患清單 |
|---|---|
| ![ai-service](docs/images/ai-service-chat.png) | ![patient-service](docs/images/patient-service-patients.png) |

| appointment-service：查某病患的掛號 | schedule-service：科別清單 |
|---|---|
| ![appointment-service](docs/images/appointment-service-patient_idNumber.png) | ![schedule-service](docs/images/schedule-service-departments.png) |

文件只列出 Gateway 會轉發的端點；`/api/internal/**` 是服務之間使用的內部端點，Gateway 一律拒絕，因此不在文件裡。GraphQL（patient、schedule 兩個服務各有）沒有經過 Gateway，只能在 Docker 網路內使用。

### Gateway 的授權規則

| 路徑 | 允許的角色 |
|---|---|
| `/api/patients/**` | STAFF |
| `GET /api/schedules/**` | PATIENT、STAFF |
| `POST /api/schedules/**` | STAFF |
| `/api/appointments/staff/**` | STAFF |
| `/api/appointments/**` | PATIENT、STAFF |
| `/api/ai/knowledge/**` | STAFF |
| `/api/ai/**` | PATIENT、STAFF |
| `/api/internal/**` | 一律拒絕 |
| 其餘 | 一律拒絕 |

### patient-service

| 方法與路徑 | 說明 |
|---|---|
| `GET /api/patients` | 查詢所有病患 |
| `POST /api/patients` | 新增病患 |
| `GET /api/patients/id-number/{idNumber}` | 依身分證字號查詢病患 |

### schedule-service

| 方法與路徑 | 說明 |
|---|---|
| `POST /api/schedules` | 新增排班（同醫師、同日、同診別不可重複） |
| `GET /api/schedules?date=` | 查詢某日所有排班 |
| `GET /api/schedules/search` | 依科別、醫師與日期區間查詢 |
| `GET /api/schedules/departments` | 列出今天起有排班的科別 |

### appointment-service

| 方法與路徑 | 說明 |
|---|---|
| `POST /api/appointments?idNumber=&scheduleId=` | 建立掛號。非同步處理，回 `202`，表示已受理，不是成功 |
| `GET /api/appointments/{id}` | 查詢單筆掛號 |
| `GET /api/appointments/patient/{idNumber}` | 查詢某病患的掛號紀錄 |
| `GET /api/appointments/schedule/{scheduleId}` | 查詢某診次的掛號紀錄 |
| `PUT /api/appointments/{id}/cancel` | 取消掛號並釋出名額 |
| `GET /api/appointments/staff` | 員工查詢（依病患、診次，或醫師與日期） |
| `POST /api/appointments/staff/rebuild` | 重建員工查詢用的讀取資料 |

掛號狀態：`PENDING`（處理中）、`CONFIRMED`、`REJECTED`（名額已滿等）、`FAILED`（逾時、系統錯誤）、`CANCELLED`。

### ai-service

| 方法與路徑 | 說明 |
|---|---|
| `POST /api/ai/chat` | 諮詢助理。回應含 `reply`、`disclaimer`、`pendingBookings`（待確認的掛號）與 `sources`（引用的文件） |
| `DELETE /api/ai/chat/memory` | 開新對話：清除自己的對話記憶 |
| `POST /api/ai/triage` | 症狀分診。科別限定在有排班的科別，回傳 `suggestedDepartment`、`urgency`、`reason`、`disclaimer` |
| `POST /api/ai/bookings/{pendingId}/confirm` | 使用者確認後才真正送出掛號 |
| `POST /api/ai/knowledge/documents` | 上傳 `.md` 或 `.txt`（UTF-8）。來源已存在回 `409`，加 `?force=true` 才覆蓋（見已知限制） |
| `DELETE /api/ai/knowledge/documents?source=` | 刪除某份文件 |
| `GET /api/ai/knowledge/search?q=&topK=&threshold=` | 檢索除錯，可看分數 |

## 知識庫（RAG）

- 原始文件放在 `knowledge/`，向量庫視為可隨時重建的快取。
- 新增文件：用 API 上傳。**更新或刪除文件：修改 `knowledge/` 後執行 `reindex-all.bat`**（清空向量庫並重新入庫）。
- 入庫回應的 `verified` 為 `false`，代表寫入後的檢查沒通過，請執行 `reindex-all.bat`。
- 效果對照見 [RAG 效果對照報告](docs/reports/rag-comparison.md)；重跑：`scripts\eval\rag-eval.ps1`（約 30 到 45 分鐘）。
- 引用原文模式的門檻與驗證見 [RAG 效果對照報告](docs/reports/rag-comparison.md)（含分析與限制）。

## 測試與品質

```bat
mvn verify
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify\coverage-gate.ps1
```

| 模組 | 測試數 | 行覆蓋率 |
|---|---|---|
| patient-service | 6 | 100% |
| schedule-service | 27 | 100% |
| appointment-service | 56（1 個 `@Disabled`，記錄已知缺陷） | 100% |
| ai-service | 94 | 91.3% |

- 全部是單元測試：Mockito，不啟動 Spring、不連資料庫；ai-service 呼叫下游的部分用 JDK 內建的 `HttpServer` 驗證實際的 HTTP 請求。
- 每個模組的 JaCoCo 行覆蓋率下限是 60%，低於就讓 `mvn verify` 失敗；`coverage-gate.ps1` 另外檢查「完全沒有測試的模組」（JaCoCo 對沒有測試的模組不會報錯）。
- 排除項目：啟動類別 `*Application`、`OpenApiConfig`、Lombok 產生的程式碼（`lombok.config`）。
- 覆蓋率只代表程式被執行過，不代表斷言足夠。

## 部署驗證

在**全新的 clone** 裡執行（避免工作目錄裡的 `target\`、`.env` 與舊容器掩蓋缺漏）：
執行前要先在原專案 docker compose down（不加 -v），因為兩份專案共用固定的容器名稱。
```bat
docker compose down
git clone --branch main <本機路徑或網址> clinic-verify
cd clinic-verify
copy .env.example .env
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify\verify-deploy.ps1 -Cleanup -OutFile "<要存放紀錄的完整路徑>"
```

腳本檢查 Dockerfile（多階段、非 root、快取掛載）、compose（健康檢查、`service_healthy`、具名 volume）、啟動、煙霧測試（驗證、授權、掛號走完 RabbitMQ 到 `CONFIRMED`、RAG），以及 `down`（不加 `-v`）再 `up` 之後 MySQL 與 Chroma 的資料仍在。最近一次結果：37 項全部通過，見 [部署驗證紀錄](docs/verification/deploy-record.md)。

## 已知限制

完整說明與證據在[架構決策文件 v2](docs/architecture/architecture-decisions-v2.md)。

- **Chroma 1.0.0 的索引一致性**：在「刪除後再寫入」之後，少量結果的檢索排名會不正確，資料筆數仍正確，原因未查明。對策：取回較多筆自行排序、寫入後自我檢查（`verified`）、更新文件一律用 `reindex-all.bat`。
- **本機 4b 模型、純 CPU**：走模型的回應約 6 到 40 秒；偶有錯字、簡繁混用，並可能編造文件與資料庫沒有的細節。所以查門診、掛號、我的預約、診所文件問答都由程式直接處理；沒被關鍵字涵蓋的說法會退回模型，結果較不可靠。
- 引用原文模式用檢索分數判斷「有沒有可靠的資料」，分界很窄（見報告）；與診所有關但不在文件裡的問題，可能被貼出不相關的段落。
- 對話記憶與待確認掛號存在記憶體，重啟即清空，僅支援單一實例。
- Keycloak 為開發模式，資料在容器內：`down` 再 `up` 之後 realm 由 `keycloak/realm-clinic.json` 重新匯入，舊 Token 失效。
- 既有系統：取消掛號與依身分證查預約只檢查角色，不檢查資料歸屬；取消狀態為 `REJECTED`、`FAILED` 的預約仍會通知排班服務加回名額；`GlobalExceptionHandler` 把例外訊息直接回給呼叫端，並把用戶端錯誤（缺少參數、不支援的 HTTP 方法）也變成 500。
- 業務服務與 Gateway 仍是 Spring Boot 3.2.5，已停止開源支援，建議另案升級。
- 沒有每位使用者的頻率限制；GraphQL 沒有經過 Gateway。