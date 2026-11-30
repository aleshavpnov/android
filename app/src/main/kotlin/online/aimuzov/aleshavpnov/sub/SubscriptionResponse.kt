package online.aimuzov.aleshavpnov.sub

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Что бот прислал на `/s`: серверы, заглушку с текстом или пустой ответ на мёртвую ссылку. */
sealed interface SubscriptionResponse {
	data class DeadLink(val announce: String?) : SubscriptionResponse

	data class Stub(val text: String?) : SubscriptionResponse

	data class Profiles(val profiles: JsonArray) : SubscriptionResponse

	companion object {
		// Аутбаунды, которые действительно куда-то ведут. Остальное — служебные.
		private val PROXY_PROTOCOLS = setOf("vless", "vmess", "trojan", "shadowsocks", "hysteria")
		private val RETIRED_PROTOCOLS = setOf("wireguard", "amneziawg")

		fun classify(body: String, headers: Map<String, String>): SubscriptionResponse {
			val info = SubscriptionHeaders.parse(headers)
			val profiles =
				runCatching { Json.parseToJsonElement(body).jsonArray }.getOrNull()
					?: return DeadLink(info.announce)
			if (profiles.isEmpty()) return DeadLink(info.announce)

			// Смешанный профиль отклоняем целиком, чтобы не нарушать его маршрутизацию.
			val supported = profiles.map { it.jsonObject }.filterNot { it.hasRetiredProtocol() }
			val hasProxy = supported.any { p -> p.endpoints("outbounds").any { it.protocol() in PROXY_PROTOCOLS } }

			if (!hasProxy) {
				val text = supported.firstOrNull()?.get("remarks")?.jsonPrimitive?.content
				return Stub(text ?: info.announce)
			}
			return Profiles(JsonArray(supported))
		}

		private fun JsonObject.hasRetiredProtocol(): Boolean =
			endpoints("inbounds").any { it.protocol()?.lowercase() in RETIRED_PROTOCOLS } ||
				endpoints("outbounds").any { it.protocol()?.lowercase() in RETIRED_PROTOCOLS }

		private fun JsonObject.endpoints(key: String): List<JsonObject> =
			this[key]?.jsonArray?.map { it.jsonObject } ?: emptyList()

		private fun JsonObject.protocol(): String? = this["protocol"]?.jsonPrimitive?.content
	}
}
