package com.wusper.dec

import com.wusper.dec.engine.DecisionQuestion
import com.wusper.dec.engine.DecisionsApiClient
import com.wusper.dec.model.AppConfig
import com.wusper.dec.model.ImageResolution
import com.wusper.dec.model.ProviderPreset
import com.wusper.dec.model.RequestFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DecisionsApiClientTest {

    private val sampleQuestions = mapOf(
        "is_done" to DecisionQuestion.Noul(
            instructions = "Is the task completed?",
            trueDescription = "Goal achieved",
            falseDescription = "Still in progress",
        ),
        "region" to DecisionQuestion.Choice(
            instructions = "Select screen region",
            criteria = mapOf("top_left" to "Top left", "center" to "Center"),
        ),
    )

    @Test
    fun otherProviderDefaultsToGeminiDecision2RequestFormat() {
        assertEquals(RequestFormat.GEMINI_DECISION_2, ProviderPreset.OTHER.defaultRequestFormat)
        assertEquals(RequestFormat.OPENROUTER_DECISIONS, ProviderPreset.OPENROUTER_DECISION_2.defaultRequestFormat)
    }

    @Test
    fun geminiDecision2PayloadContainsOnlyOfficialFields() {
        val cfg = AppConfig(
            provider = ProviderPreset.OTHER,
            requestFormat = RequestFormat.GEMINI_DECISION_2,
            modelId = "gemini-decision-2",
            imageResolution = ImageResolution.MEDIUM,
        )
        val payload = DecisionsApiClient.buildGeminiDecision2Payload(
            config = cfg,
            textContext = "Tap settings",
            imageBase64Jpeg = "AAAA",
            questions = sampleQuestions,
        )

        assertEquals("gemini-decision-2", payload.getString("model"))
        assertTrue(payload.has("input"))
        assertTrue(payload.has("questions"))
        assertFalse(payload.has("temperature"))
        assertFalse(payload.has("response_format"))
        assertFalse(payload.has("max_tokens"))
        assertFalse(payload.has("messages"))
        assertFalse(payload.has("state"))

        val input = payload.getJSONArray("input")
        assertEquals(2, input.length())
        assertEquals("image", input.getJSONObject(1).getString("type"))
        assertEquals("medium", input.getJSONObject(1).getString("resolution"))

        val noulCriteria = payload.getJSONObject("questions").getJSONObject("is_done").getJSONObject("criteria")
        assertEquals("Goal achieved", noulCriteria.getString("true_description"))
        assertEquals("Still in progress", noulCriteria.getString("false_description"))
    }

    @Test
    fun openRouterDecisionsPayloadUsesStateAndImageUrl() {
        val cfg = AppConfig(
            provider = ProviderPreset.OPENROUTER_DECISION_2,
            requestFormat = RequestFormat.OPENROUTER_DECISIONS,
            modelId = "google/gemini-decision-2",
        )
        val payload = DecisionsApiClient.buildOpenRouterDecisionsPayload(
            config = cfg,
            textContext = "Tap settings",
            imageBase64Jpeg = "BBBB",
            questions = sampleQuestions,
        )

        assertEquals("google/gemini-decision-2", payload.getString("model"))
        assertTrue(payload.has("state"))
        assertTrue(payload.has("questions"))
        assertFalse(payload.has("input"))
        assertFalse(payload.has("temperature"))
        assertFalse(payload.has("response_format"))

        val stateArr = payload.getJSONArray("state")
        assertEquals("Tap settings", stateArr.getString(0))
        assertEquals("image_url", stateArr.getJSONObject(1).getString("type"))
        assertEquals("data:image/jpeg;base64,BBBB", stateArr.getJSONObject(1).getJSONObject("image_url").getString("url"))

        val noulCriteria = payload.getJSONObject("questions").getJSONObject("is_done").getJSONObject("criteria")
        assertEquals("Goal achieved", noulCriteria.getString("true"))
        assertEquals("Still in progress", noulCriteria.getString("false"))
    }

    @Test
    fun openAiCompatPayloadOmitsInapplicableParameters() {
        val cfg = AppConfig(
            provider = ProviderPreset.OTHER,
            requestFormat = RequestFormat.OPENAI_COMPAT,
            modelId = "gpt-5-mini",
        )
        val payloadTextOnly = DecisionsApiClient.buildOpenAiCompatPayload(
            config = cfg,
            textContext = "Tap settings",
            imageBase64Jpeg = null,
            questions = sampleQuestions,
        )

        assertEquals("gpt-5-mini", payloadTextOnly.getString("model"))
        assertTrue(payloadTextOnly.has("messages"))
        assertFalse(payloadTextOnly.has("temperature"))
        assertFalse(payloadTextOnly.has("response_format"))
        assertFalse(payloadTextOnly.has("max_tokens"))
        assertFalse(payloadTextOnly.has("max_completion_tokens"))
        assertFalse(payloadTextOnly.has("top_p"))
        assertFalse(payloadTextOnly.has("n"))
        assertFalse(payloadTextOnly.has("resolution"))

        val msg = payloadTextOnly.getJSONArray("messages").getJSONObject(0)
        assertEquals("user", msg.getString("role"))
        assertTrue(msg.get("content") is String)

        val payloadWithImage = DecisionsApiClient.buildOpenAiCompatPayload(
            config = cfg,
            textContext = "Tap settings",
            imageBase64Jpeg = "CCCC",
            questions = sampleQuestions,
        )
        val contentArr = payloadWithImage.getJSONArray("messages").getJSONObject(0).getJSONArray("content")
        assertEquals(2, contentArr.length())
        assertEquals("text", contentArr.getJSONObject(0).getString("type"))
        assertEquals("image_url", contentArr.getJSONObject(1).getString("type"))
        assertEquals("data:image/jpeg;base64,CCCC", contentArr.getJSONObject(1).getJSONObject("image_url").getString("url"))
    }

    @Test
    fun openAiCompatResponseParserHandlesFencedAndProseWrappedJson() {
        val raw = """
            {
              "choices": [
                {
                  "message": {
                    "content": "Here is the decision:\n```json\n{\"is_done\":{\"noul\":0.92,\"confidence\":0.92},\"region\":{\"choice\":\"center\",\"confidence\":0.88}}\n```"
                  }
                }
              ],
              "usage": { "prompt_tokens": 120 }
            }
        """.trimIndent()

        val res = DecisionsApiClient.parseOpenAiCompatResponse(raw, sampleQuestions, System.currentTimeMillis())
        assertEquals(0.92f, res.answers["is_done"]!!.noul, 0.001f)
        assertEquals("center", res.answers["region"]!!.choice)
        assertEquals(120, res.totalInputTokens)
    }
}
