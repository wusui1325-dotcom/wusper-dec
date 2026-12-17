# Wusper Dec (`com.wusper.dec`)

現代黑白平面流線體 Android 懸浮自動操作引擎，以 **Gemini Decision 2**（`gemini-decision-2`）原生決策模型為初代模板，支援 BYOK（自備金鑰與自訂 API 網址）。

## 核心架構

- **BYOK 多模型支援**：
  - 預設推薦 **Gemini Decision 2**（`https://generativelanguage.googleapis.com/v1beta/decisions`，0 輸出 token、毫秒級多選與布林決策）
  - 內建 **Gemini Decision 1**、**OpenRouter Decisions**、**自訂決策 API** 與 **自訂 OpenAI 相容視覺模型**
- **隨時隨地懸浮操作窗**：
  - 單擊懸浮球展開任務輸入框，跨應用執行自動化
  - 預設上限 **200 輪**，可於引擎設定自由調整至最高 **5000 輪**
- **每輪多階段決策 → 單次精準操作**：
  1. **平行路由與邏輯閘**：單次請求同時評估 `task_completed`（`noul`）、`is_stuck`（`noul`）、`needs_wait`（`noul`）、`action_type`（13 類動作 `choice`）與 `progress`（`score`），含連續卡頓自動返回恢復與載入等待
  2. **5 大區域定位**：針對點擊／雙擊／長按／輸入等座標操作，先判定 `TOP_LEFT`、`TOP_RIGHT`、`BOTTOM_LEFT`、`BOTTOM_RIGHT` 或 `CENTER`（含邊緣重疊防切斷）
  3. **255 / 256 格網精準點擊**：將選定區域裁切並疊加編號格網——支援 `15×17 = 255 格`（Gemini Decision 2 單次 `choice` 原生上限）或 `16×16 = 256 格`（自動分半 128 格雙階段），低信心自動觸發 `3×3` 微距複核
- **極簡黑白平面流線體 UI**：
  - 全黑白灰階無彩度干擾、每項按鈕具獨立圖示、重要參數旁附圓形 `?` 說明鈕，附初次使用四步驟引導

## 權限需求

1. **顯示在其他應用程式上層（懸浮窗）**：常駐懸浮球與展開輸入框
2. **無障礙服務（AccessibilityService）**：執行手勢點擊、滑動、系統導覽、文字輸入及 Android 11+ 原生螢幕擷取
3. **通知權限（Android 13+）**：維持前台懸浮服務穩定運行

## 自動建置與發布

推送 `v*` 標籤（例如 `v1.0.0`）或手動觸發 GitHub Actions `Build and Release APK & AAB` 工作流，即會自動執行單元測試、使用 PKCS12 正式金鑰簽名 APK 與 AAB 並發布 GitHub Release。

## License

MIT
