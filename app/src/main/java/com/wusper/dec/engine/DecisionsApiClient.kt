package com.wusper.dec.engine

import com.wusper.dec.model.AppConfig
import com.wusper.dec.model.AuthHeaderMode
import com.wusper.dec.model.RequestFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

sealed class DecisionQuestion {
    abstract val instructions: String

    data class Noul(
        override val instructions: String,
        val trueDescription: String? = null,
        val falseDescription: String? = null,
    ) : DecisionQuestion()

    data class Choice(
        override val instructions: String,
        val criteria: Map<String, String>,
    ) : DecisionQuestion()

    data class Score(
        override val instructions: String,
        val criteria: List<String>,
    ) : DecisionQuestion()
}

data class DecisionAnswer(
    val type: String,
    val noul: Float = 0f,
    val choice: String = "",
    val score: Float = 0f,
    val confidence: Float = 0f,
    val probabilities: Map<String, Float> = emptyMap(),
)

data class DecisionBatchResponse(
    val answers: Map<String, DecisionAnswer>,
    val totalInputTokens: Int,
    val latencyMs: Long,
)

data class ConnectionTestResult(
    val ok: Boolean,
    val latencyMs: Long,
    val detail: String,
)

object DecisionsApiClient {

    suspend fun evaluate(
        config: AppConfig,
        textContext: String,
        imageBase64Jpeg: String? = null,
        questions: Map<String, DecisionQuestion>,
    ): DecisionBatchResponse = withContext(Dispatchers.IO) {
        require(config.isApiConfigured) { "請先設定模型網址、模型名稱與 API Key" }
        val startMs = System.currentTimeMillis()
        when (config.requestFormat) {
            RequestFormat.GEMINI_DECISION_2 -> {
                val payload = buildGeminiDecision2Payload(config, textContext, imageBase64Jpeg, questions)
                parseDecisionsResponse(postJson(config, payload.toString()), startMs)
            }
            RequestFormat.OPENROUTER_DECISIONS -> {
                val payload = buildOpenRouterDecisionsPayload(config, textContext, imageBase64Jpeg, questions)
                parseDecisionsResponse(postJson(config, payload.toString()), startMs)
            }
            RequestFormat.OPENAI_COMPAT -> {
                val payload = buildOpenAiCompatPayload(config, textContext, imageBase64Jpeg, questions)
                parseOpenAiCompatResponse(postJson(config, payload.toString()), questions, startMs)
            }
        }
    }

    suspend fun testConnection(config: AppConfig): ConnectionTestResult = withContext(Dispatchers.IO) {
        if (!config.isApiConfigured) {
            return@withContext ConnectionTestResult(false, 0L, "請完整填入網址、模型名稱與 API Key")
        }
        return@withContext runCatching {
            val res = evaluate(
                config = config,
                textContext = "Connection health check for Wusper Dec.",
                imageBase64Jpeg = null,
                questions = mapOf(
                    "ping" to DecisionQuestion.Noul(
                        instructions = "Is the text a connection health check?",
                    ),
                ),
            )
            val ans = res.answers["ping"]
            val prob = ans?.noul ?: 0f
            ConnectionTestResult(
                ok = true,
                latencyMs = res.latencyMs,
                detail = "連線正常 · ${config.requestFormat.shortLabel} · ${res.latencyMs}ms · P(yes)=${"%.2f".format(prob)}",
            )
        }.getOrElse { err ->
            ConnectionTestResult(false, 0L, err.message ?: "連線失敗")
        }
    }

    /**
     * Official Google Gemini Decision 2 request format (`POST /v1beta/decisions`).
     * Only includes applicable fields: `model`, `input`, and `questions`.
     * Excludes generative/chat parameters (temperature, max_tokens, response_format, system_instruction, etc.).
     */
    internal fun buildGeminiDecision2Payload(
        config: AppConfig,
        textContext: String,
        imageBase64Jpeg: String?,
        questions: Map<String, DecisionQuestion>,
    ): JSONObject {
        val inputArr = JSONArray().apply {
            put(
                JSONObject().apply {
                    put("type", "text")
                    put("text", textContext)
                },
            )
            if (!imageBase64Jpeg.isNullOrBlank()) {
                put(
                    JSONObject().apply {
                        put("type", "image")
                        put("data", imageBase64Jpeg)
                        put("mime_type", "image/jpeg")
                        put("resolution", config.imageResolution.id)
                    },
                )
            }
        }

        val questionsObj = JSONObject()
        for ((key, q) in questions) {
            val qObj = JSONObject()
            when (q) {
                is DecisionQuestion.Noul -> {
                    qObj.put("type", "noul")
                    qObj.put("instructions", q.instructions)
                    if (!q.trueDescription.isNullOrBlank() || !q.falseDescription.isNullOrBlank()) {
                        qObj.put(
                            "criteria",
                            JSONObject().apply {
                                if (!q.trueDescription.isNullOrBlank()) put("true_description", q.trueDescription)
                                if (!q.falseDescription.isNullOrBlank()) put("false_description", q.falseDescription)
                            },
                        )
                    }
                }
                is DecisionQuestion.Choice -> {
                    qObj.put("type", "choice")
                    qObj.put("instructions", q.instructions)
                    val crit = JSONObject()
                    for ((optKey, optDesc) in q.criteria) {
                        crit.put(optKey, optDesc)
                    }
                    qObj.put("criteria", crit)
                }
                is DecisionQuestion.Score -> {
                    qObj.put("type", "score")
                    qObj.put("instructions", q.instructions)
                    val arr = JSONArray()
                    q.criteria.forEach { arr.put(it) }
                    qObj.put("criteria", arr)
                }
            }
            questionsObj.put(key, qObj)
        }

        return JSONObject().apply {
            put("model", config.modelId.trim())
            put("input", inputArr)
            put("questions", questionsObj)
        }
    }

    /**
     * Official OpenRouter Decisions API request format (`POST /api/v1/decisions`).
     * Uses `state` (string or multimodal array with `image_url`) and `questions`.
     * Excludes Google-only `input`/`resolution` and generative chat parameters.
     */
    internal fun buildOpenRouterDecisionsPayload(
        config: AppConfig,
        textContext: String,
        imageBase64Jpeg: String?,
        questions: Map<String, DecisionQuestion>,
    ): JSONObject {
        val questionsObj = JSONObject()
        for ((key, q) in questions) {
            val qObj = JSONObject()
            when (q) {
                is DecisionQuestion.Noul -> {
                    qObj.put("type", "noul")
                    qObj.put("instructions", q.instructions)
                    if (!q.trueDescription.isNullOrBlank() || !q.falseDescription.isNullOrBlank()) {
                        qObj.put(
                            "criteria",
                            JSONObject().apply {
                                if (!q.trueDescription.isNullOrBlank()) put("true", q.trueDescription)
                                if (!q.falseDescription.isNullOrBlank()) put("false", q.falseDescription)
                            },
                        )
                    }
                }
                is DecisionQuestion.Choice -> {
                    qObj.put("type", "choice")
                    qObj.put("instructions", q.instructions)
                    val crit = JSONObject()
                    for ((optKey, optDesc) in q.criteria) {
                        crit.put(optKey, optDesc)
                    }
                    qObj.put("criteria", crit)
                }
                is DecisionQuestion.Score -> {
                    qObj.put("type", "score")
                    qObj.put("instructions", q.instructions)
                    val arr = JSONArray()
                    q.criteria.forEach { arr.put(it) }
                    qObj.put("criteria", arr)
                }
            }
            questionsObj.put(key, qObj)
        }

        return JSONObject().apply {
            put("model", config.modelId.trim())
            if (imageBase64Jpeg.isNullOrBlank()) {
                put("state", textContext)
            } else {
                put(
                    "state",
                    JSONArray().apply {
                        put(textContext)
                        put(
                            JSONObject().apply {
                                put("type", "image_url")
                                put(
                                    "image_url",
                                    JSONObject().put("url", "data:image/jpeg;base64,$imageBase64Jpeg"),
                                )
                            },
                        )
                    },
                )
            }
            put("questions", questionsObj)
        }
    }

    /**
     * Official OpenAI Chat Completions compatible request format (`POST .../chat/completions`).
     * Strictly removes inapplicable/model-restricted parameters per official OpenAI & Gemini OpenAI-compat docs:
     * - No `temperature` (unsupported on reasoning models and inapplicable to deterministic decision routing)
     * - No `response_format` (not universally supported across reasoning/vision/custom OpenAI-compatible endpoints)
     * - No deprecated `max_tokens`, `n`, `top_p`, `frequency_penalty`, `presence_penalty`, or `resolution`
     * Keeps only the universally valid `model` + `messages` schema.
     */
    internal fun buildOpenAiCompatPayload(
        config: AppConfig,
        textContext: String,
        imageBase64Jpeg: String?,
        questions: Map<String, DecisionQuestion>,
    ): JSONObject {
        val sb = StringBuilder()
        sb.append("You are a strict decision engine. Return ONLY a valid JSON object mapping each question key to its answer object, with no extra text.\n")
        sb.append("Context:\n").append(textContext).append("\n\nQuestions:\n")
        for ((key, q) in questions) {
            when (q) {
                is DecisionQuestion.Noul -> {
                    sb.append("- ").append(key).append(" [boolean]: ").append(q.instructions)
                    if (!q.trueDescription.isNullOrBlank() || !q.falseDescription.isNullOrBlank()) {
                        sb.append(" (true: ").append(q.trueDescription.orEmpty())
                            .append("; false: ").append(q.falseDescription.orEmpty()).append(")")
                    }
                    sb.append(" -> return {\"noul\": 0.0..1.0, \"confidence\": 0.5..1.0}\n")
                }
                is DecisionQuestion.Choice -> {
                    sb.append("- ").append(key).append(" [choice]: ").append(q.instructions)
                        .append(" Options: ").append(q.criteria.keys.joinToString(", "))
                        .append(" -> return {\"choice\": \"<option_id>\", \"confidence\": 0.0..1.0}\n")
                }
                is DecisionQuestion.Score -> {
                    sb.append("- ").append(key).append(" [score 0..").append(q.criteria.size - 1).append("]: ")
                        .append(q.instructions)
                        .append(" -> return {\"score\": number, \"confidence\": 0.0..1.0}\n")
                }
            }
        }

        val userMessage = JSONObject().apply {
            put("role", "user")
            if (imageBase64Jpeg.isNullOrBlank()) {
                put("content", sb.toString())
            } else {
                put(
                    "content",
                    JSONArray().apply {
                        put(
                            JSONObject().apply {
                                put("type", "text")
                                put("text", sb.toString())
                            },
                        )
                        put(
                            JSONObject().apply {
                                put("type", "image_url")
                                put(
                                    "image_url",
                                    JSONObject().put("url", "data:image/jpeg;base64,$imageBase64Jpeg"),
                                )
                            },
                        )
                    },
                )
            }
        }

        return JSONObject().apply {
            put("model", config.modelId.trim())
            put("messages", JSONArray().put(userMessage))
        }
    }

    internal fun parseDecisionsResponse(rawBody: String, startMs: Long): DecisionBatchResponse {
        val root = JSONObject(rawBody)
        val answersObj = root.optJSONObject("answers") ?: JSONObject()
        val parsed = LinkedHashMap<String, DecisionAnswer>()
        val keys = answersObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val item = answersObj.optJSONObject(k) ?: continue
            val type = item.optString("type", "")
            val probsObj = item.optJSONObject("probabilities")
            val probs = LinkedHashMap<String, Float>()
            if (probsObj != null) {
                val pk = probsObj.keys()
                while (pk.hasNext()) {
                    val pKey = pk.next()
                    probs[pKey] = probsObj.optDouble(pKey, 0.0).toFloat()
                }
            }
            parsed[k] = DecisionAnswer(
                type = type,
                noul = item.optDouble("noul", 0.0).toFloat(),
                choice = item.optString("choice", ""),
                score = item.optDouble("score", 0.0).toFloat(),
                confidence = item.optDouble("confidence", 0.0).toFloat(),
                probabilities = probs,
            )
        }

        val usageObj = root.optJSONObject("usage")
        val inputTokens = usageObj?.let {
            if (it.has("total_input_tokens")) it.optInt("total_input_tokens", 0)
            else it.optInt("input_tokens", 0)
        } ?: 0
        return DecisionBatchResponse(
            answers = parsed,
            totalInputTokens = inputTokens,
            latencyMs = System.currentTimeMillis() - startMs,
        )
    }

    internal fun parseOpenAiCompatResponse(
        rawBody: String,
        questions: Map<String, DecisionQuestion>,
        startMs: Long,
    ): DecisionBatchResponse {
        val root = JSONObject(rawBody)
        val contentText = root.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?.optString("content", "{}")
            ?: "{}"

        val parsedJson = extractFirstJsonObject(contentText)
        val answers = LinkedHashMap<String, DecisionAnswer>()
        for ((key, q) in questions) {
            val item = parsedJson.optJSONObject(key)
            answers[key] = when (q) {
                is DecisionQuestion.Noul -> {
                    val p = item?.optDouble("noul", 0.0)?.toFloat() ?: 0f
                    val c = item?.optDouble("confidence", maxOf(p, 1f - p).toDouble())?.toFloat() ?: 0.5f
                    DecisionAnswer("noul", noul = p, confidence = c)
                }
                is DecisionQuestion.Choice -> {
                    val ch = item?.optString("choice", "")?.ifBlank { q.criteria.keys.firstOrNull().orEmpty() }
                        ?: q.criteria.keys.firstOrNull().orEmpty()
                    val c = item?.optDouble("confidence", 0.7)?.toFloat() ?: 0.7f
                    DecisionAnswer("choice", choice = ch, confidence = c)
                }
                is DecisionQuestion.Score -> {
                    val sc = item?.optDouble("score", 0.0)?.toFloat() ?: 0f
                    val c = item?.optDouble("confidence", 0.7)?.toFloat() ?: 0.7f
                    DecisionAnswer("score", score = sc, confidence = c)
                }
            }
        }
        val tokens = root.optJSONObject("usage")?.optInt("prompt_tokens", 0) ?: 0
        return DecisionBatchResponse(
            answers = answers,
            totalInputTokens = tokens,
            latencyMs = System.currentTimeMillis() - startMs,
        )
    }

    internal fun extractFirstJsonObject(raw: String): JSONObject {
        val trimmed = raw.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        runCatching { return JSONObject(trimmed) }
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start >= 0 && end > start) {
            runCatching { return JSONObject(trimmed.substring(start, end + 1)) }
        }
        return JSONObject()
    }

    private fun postJson(config: AppConfig, body: String): String {
        val url = URL(config.endpointUrl.trim())
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 45_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            when (config.authHeaderMode) {
                AuthHeaderMode.X_GOOG_API_KEY -> setRequestProperty("x-goog-api-key", config.apiKey.trim())
                AuthHeaderMode.BEARER -> setRequestProperty("Authorization", "Bearer ${config.apiKey.trim()}")
            }
        }
        try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = if (stream != null) {
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            } else {
                ""
            }
            if (code !in 200..299) {
                val snippet = text.take(240).replace("\n", " ")
                throw IllegalStateException("HTTP $code: $snippet")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }
}
