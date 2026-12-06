package com.qoriva.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AiModel(
    val id: String,
    val name: String,
    val provider: String,
    val contextLength: Int,
    val promptPrice: String,
    val completionPrice: String,
    val description: String = "",
    val inputModalities: List<String> = emptyList(),
    val outputModalities: List<String> = emptyList()
) {
    val isFree: Boolean get() = id.endsWith(":free") &&
        promptPrice.toBigDecimalOrNull()?.compareTo(java.math.BigDecimal.ZERO) == 0 &&
        completionPrice.toBigDecimalOrNull()?.compareTo(java.math.BigDecimal.ZERO) == 0
}

class OpenRouterClient(private val apiKey: String) {
    companion object { private const val BASE_URL = "https://openrouter.ai/api/v1" }

    private fun request(path: String, method: String, body: JSONObject? = null): JSONObject {
        val connection = (URL(BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 20000
            readTimeout = 90000
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
        }
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val message = try { JSONObject(responseText).optJSONObject("error")?.optString("message") } catch (_: Exception) { null }
                throw IllegalStateException(message?.takeIf { it.isNotBlank() } ?: "Erreur HTTP $status")
            }
            return JSONObject(responseText)
        } finally { connection.disconnect() }
    }

    fun getModels(includePaid: Boolean = false): List<AiModel> {
        val data = request("/models", "GET").optJSONArray("data") ?: JSONArray()
        val result = mutableListOf<AiModel>()
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val id = item.optString("id")
            val pricing = item.optJSONObject("pricing") ?: continue
            val prompt = pricing.optString("prompt", "")
            val completion = pricing.optString("completion", "")
            val model = AiModel(
                id = id,
                name = item.optString("name", id),
                provider = id.substringBefore("/"),
                contextLength = item.optInt("context_length", 0),
                promptPrice = prompt,
                completionPrice = completion,
                description = item.optString("description", ""),
                inputModalities = jsonStrings(item.optJSONObject("architecture")?.optJSONArray("input_modalities")),
                outputModalities = jsonStrings(item.optJSONObject("architecture")?.optJSONArray("output_modalities"))
            )
            if (includePaid || model.isFree) result.add(model)
        }
        return result.sortedBy { it.name.lowercase() }
    }

    private fun jsonStrings(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
    }

    fun getKeyUsage(): JSONObject = request("/auth/key", "GET")

    fun sendMessage(modelId: String, messages: JSONArray, allowPaid: Boolean = false): String {
        val body = JSONObject().put("model", modelId).put("messages", messages).put("stream", false)
        val response = request("/chat/completions", "POST", body)
        val choices = response.optJSONArray("choices") ?: throw IllegalStateException("Réponse OpenRouter invalide.")
        val message = choices.optJSONObject(0)?.optJSONObject("message")
            ?: throw IllegalStateException("Aucune réponse du modèle.")
        val content = message.opt("content")
        return when (content) {
            is String -> content
            is JSONArray -> buildString {
                for (i in 0 until content.length()) {
                    val part = content.optJSONObject(i) ?: continue
                    if (part.optString("type") == "text") append(part.optString("text"))
                }
            }
            else -> ""
        }.ifBlank { "Le modèle a renvoyé une réponse vide." }
    }

    fun sendMessage(modelId: String, userText: String): String {
        val messages = JSONArray().put(JSONObject().put("role", "user").put("content", userText))
        return sendMessage(modelId, messages)
    }
}
