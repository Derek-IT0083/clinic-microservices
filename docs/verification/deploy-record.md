# 部署驗證紀錄

- 日期：2026-12-23 21:10
- 版本：b67a87d（分支 m3）
- 環境：Microsoft Windows NT 10.0.19045.0；Docker 29.9.1；Compose 5.6.0
- 驗證方式：全新 clone、`copy .env.example .env`、`docker compose up -d --build`

## 時間

| 項目 | 秒數 |
|---|---|
| `up -d --build`（含建置） | 182 |
| 建置完成後再等到所有服務 healthy（`up -d` 已先等過 `service_healthy` 相依，這是剩餘時間） | 26 |
| `down` 後 `up -d` 返回 | 139 |
| `down` 後重啟到所有服務 healthy（總計） | 151 |

## 服務狀態與映像大小

建置階段映像 `maven:3.9-eclipse-temurin-17` 為 - MB；多階段建置後，各服務最終映像只含 JRE 與 jar：

| 服務 | 映像 | 狀態 | 大小(MB) |
|---|---|---|---|
| ai-service | clinic-m3-verify-ai-service | running / healthy | 521 |
| api-gateway | clinic-m3-verify-api-gateway | running / healthy | 338 |
| appointment-service | clinic-m3-verify-appointment-service | running / healthy | 365 |
| chroma | ghcr.io/chroma-core/chroma:1.0.0 | running / healthy | 613 |
| keycloak | quay.io/keycloak/keycloak:26.8.2 | running / healthy | 715 |
| mysql | mysql:8.0 | running / healthy | 1035 |
| patient-service | clinic-m3-verify-patient-service | running / healthy | 360 |
| rabbitmq | rabbitmq:3.11-management-alpine | running / healthy | 262 |
| schedule-service | clinic-m3-verify-schedule-service | running / healthy | 365 |

## Volume

- `clinic-m3-verify_chroma-data`
- `clinic-m3-verify_mysql-data`

## 檢查項目

| 區塊 | 項目 | 預期 | 實際 | 結果 |
|---|---|---|---|---|
| Dockerfile | patient-service | 多階段(FROM>=2)、非 root、快取掛載 | FROM x2、USER=True、快取掛載=True | PASS |
| Dockerfile | schedule-service | 多階段(FROM>=2)、非 root、快取掛載 | FROM x2、USER=True、快取掛載=True | PASS |
| Dockerfile | appointment-service | 多階段(FROM>=2)、非 root、快取掛載 | FROM x2、USER=True、快取掛載=True | PASS |
| Dockerfile | api-gateway | 多階段(FROM>=2)、非 root、快取掛載 | FROM x2、USER=True、快取掛載=True | PASS |
| Dockerfile | ai-service | 多階段(FROM>=2)、非 root、快取掛載 | FROM x2、USER=True、快取掛載=True | PASS |
| compose | healthcheck 數量等於服務數 | 9 | 9 | PASS |
| compose | depends_on 使用 service_healthy | >= 1 | 14 | PASS |
| compose | 具名 volume mysql-data 與 chroma-data | 存在 | True | PASS |
| repo | init-db 初始化腳本已提交（clone 後存在） | >= 1 個檔案 | 1 個 | PASS |
| ollama | 主機 Ollama 可連線且已有 bge-m3 | 含 bge-m3 | qwen2.5:7b, qwen3:4b-instruct, qwen3:4b, bge-m3:latest, gemma4:31b-cloud | PASS |
| startup | docker compose up -d --build | 結束代碼 0 | 0（182 秒） | PASS |
| startup | 所有服務 healthy | 900 秒內 | 26 秒（建置完成後） | PASS |
| auth | 取得員工與病患 Token | 兩者都成功 | 員工=True、病患=True | PASS |
| gateway | GET /actuator/health | 200 | 200 | PASS |
| swagger | GET /swagger-ui.html | 200 | 200 | PASS |
| swagger | GET /docs/patient/v3/api-docs | 200 | 200 | PASS |
| swagger | GET /docs/schedule/v3/api-docs | 200 | 200 | PASS |
| swagger | GET /docs/appointment/v3/api-docs | 200 | 200 | PASS |
| swagger | GET /docs/ai/v3/api-docs | 200 | 200 | PASS |
| security | 未帶 Token 查病患 | 401 | 401 | PASS |
| security | 病患身分查病患清單 | 403 | 403 | PASS |
| data | 員工新增病患 | 200 | 200 | PASS |
| data | 員工新增明天的內科排班 | 200 | 200 | PASS |
| data | 科別清單含內科 | 含「內科」 | ["內科"] | PASS |
| ai | 「我想掛號」（程式處理，不經模型） | 200 且回覆列出內科 | 200 | PASS |
| booking | 「我想掛明天內科」建立待確認掛號 | pendingBookings 有 1 筆 | 有 | PASS |
| booking | 確認掛號 | 200 | 200 | PASS |
| booking | 非同步流程（RabbitMQ）後預約變成 CONFIRMED | 60 秒內 | 已確認 | PASS |
| rag | 員工上傳知識庫文件 | 200 且 verified:true | 200 {"source":"clinic-guide.md","chunks":3,"verified":true} | PASS |
| rag | 檢索問答（引用原文） | 回覆含「停車」且來源為 clinic-guide.md | 200 | PASS |
| persist | docker compose down（不加 -v） | 結束代碼 0 | 0 | PASS |
| persist | docker compose up -d（不重建） | 結束代碼 0 | 0（139 秒） | PASS |
| persist | 重啟後所有服務 healthy | 900 秒內 | up -d 139 秒 + 之後 12 秒 = 共 151 秒 | PASS |
| persist | 重啟後舊 Token 失效（Keycloak 重新匯入 realm） | 401 | 401 | PASS |
| persist | MySQL：病患資料仍在 | 含 L123456789 | 200 | PASS |
| persist | MySQL：預約資料仍在 | 含 CONFIRMED | 200 | PASS |
| persist | Chroma：不重新入庫，檢索仍有結果 | 含 clinic-guide.md | 200 | PASS |

**結果：通過 37、失敗 0、略過 0**

## 注意事項

- BuildKit 快取在同一台機器的專案之間共享，本次建置不是完全冷啟動（Maven 套件與映像層可能命中既有快取）。
- Ollama 與模型在主機上，不在 compose 內；沒有它時，RAG 與模型回答的檢查會略過。
- Keycloak 為開發模式，資料在容器內：`down` 再 `up` 之後 realm 會由 `keycloak/realm-clinic.json` 重新匯入，舊 Token 失效，在管理介面手動做的修改不會保留。
- 驗證用的帳號是 `keycloak/realm-clinic.json` 內的本機測試帳號，不可用於正式環境。
