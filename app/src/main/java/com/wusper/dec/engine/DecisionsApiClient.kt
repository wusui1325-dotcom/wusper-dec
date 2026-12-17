package com.wusper.dec.engine

import com.wusper.dec.model.AppConfig
import com.wusper.dec.model.AuthHeaderMode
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
        if (config.provider.isDecisionsApi) {
            callDecisionsApi(config, textContext, imageBase64Jpeg, questions, startMs)
        } else {
            callOpenAiCompatibleFallback(config, textContext, imageBase64Jpeg, questions, startMs)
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
                detail = "連線正常 · ${res.latencyMs}ms · P(yes)=${"%.2f".format(prob)}",
            )
        }.getOrElse { err ->
            ConnectionTestResult(false, 0L, err.message ?: "連線失敗")
        }
    }

    private fun callDecisionsApi(
        config: AppConfig,
        textContext: String,
        imageBase64Jpeg: String?,
        questions: Map<String, DecisionQuestion>,
        startMs: Long,
    ): DecisionBatchResponse {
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

        val payload = JSONObject().apply {
            put("model", config.modelId.trim())
            put("input", inputArr)
            put("questions", questionsObj)
        }

        val rawBody = postJson(config, payload.toString())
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
        val inputTokens = usageObj?.optInt("total_input_tokens", 0) ?: 0
        return DecisionBatchResponse(
            answers = parsed,
            totalInputTokens = inputTokens,
            latencyMs = System.currentTimeMillis() - startMs,
        )
    }

    private fun callOpenAiCompatibleFallback(
        config: AppConfig,
        textContext: String,
        imageBase64Jpeg: String?,
        questions: Map<String, DecisionQuestion>,
        startMs: Long,
    ): DecisionBatchResponse {
        val sb = StringBuilder()
        sb.append("You are a strict decision engine. Return ONLY valid JSON mapping each question key to its answer object.\n")
        sb.append("Context:\n").append(textContext).append("\n\nQuestions:\n")
        for ((key, q) in questions) {
            when (q) {
                is DecisionQuestion.Noul -> {
                    sb.append("- ").append(key).append(" [boolean]: ").append(q.instructions)
                        .append(" -> return {\"noul\": 0.0..1.0, \"confidence\": 0.5..1.0}\n")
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

        val contentArr = JSONArray().apply {
            put(JSONObject().apply {
                put("type", "text")
                put("text", sb.toString())
            })
            if (!imageBase64Jpeg.isNullOrBlank()) {
                put(JSONObject().apply {
                    put("type", "image_url")
                    put(
                        "image_url",
                        JSONObject().put("url", "data:image/jpeg;base64,$imageBase64Jpeg"),
                    )
                })
            }
        }

        val payload = JSONObject().apply {
            put("model", config.modelId.trim())
            put("temperature", 0.0)
            put("response_format", JSONObject().put("type", "json_object"))
            put(
                "messages",
                JSONArray().put(
                    JSONObject().apply {
                        put("role", "user")
                        put("content", contentArr)
                    },
                ),
            )
        }

        val rawBody = postJson(config, payload.toString())
        val root = JSONObject(rawBody)
        val contentText = root.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?.optString("content", "{}")
            ?: "{}"

        val cleaned = contentText
            .trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val parsedJson = runCatching { JSONObject(cleaned) }.getOrDefault(JSONObject())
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
