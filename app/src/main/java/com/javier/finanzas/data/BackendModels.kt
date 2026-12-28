package com.javier.finanzas.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Lo que calcula el servidor (GitHub Actions) y la app descarga cifrado. */
val BackendJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
    encodeDefaults = true
}

@Serializable
data class BackendOutput(
    @SerialName("generated_at") val generatedAt: String? = null,
    @SerialName("market_open") val marketOpen: Boolean? = null,
    val market: List<MarketItem> = emptyList(),
    val assets: Map<String, BAsset> = emptyMap(),
    val news: List<BNews> = emptyList(),
    val funds: Map<String, BFundOut> = emptyMap(),
    val alerts: List<BAlert> = emptyList(),
    val agenda: List<BEvent> = emptyList(),
    val week: BWeek? = null,
    val morning: JsonObject? = null,
    val llm: BLlm? = null,
    @SerialName("run_seconds") val runSeconds: Double? = null,
)

/** Cita de la agenda. type: resultados, dividendo, banco_central, macro, festivo. */
@Serializable
data class BEvent(
    val id: String = "",
    val date: String = "",
    val time: String? = null,
    val type: String = "macro",
    val title: String = "",
    val detail: String = "",
    val importance: String = "media",
    val role: String = "mercado",
    val ticker: String? = null,
    val estimate: Boolean = false,
)

@Serializable
data class BWeek(val texto: String = "", @SerialName("generated_by") val generatedBy: String? = null)

@Serializable
data class BAnalystCounts(val strongBuy: Int = 0, val buy: Int = 0, val hold: Int = 0, val sell: Int = 0, val strongSell: Int = 0) {
    val total get() = strongBuy + buy + hold + sell + strongSell
}

@Serializable
data class BAnalystChange(
    val date: String = "",
    val firm: String = "",
    val grade: String = "",
    val action: String = "",
    val target: Double? = null,
    @SerialName("prior_target") val priorTarget: Double? = null,
)

@Serializable
data class BAnalysts(
    val score: Int = 50,
    val label: String = "",
    val trust: String = "media",
    val n: Int = 0,
    val counts: BAnalystCounts? = null,
    @SerialName("upside_pct") val upsidePct: Double? = null,
    @SerialName("target_mean") val targetMean: Double? = null,
    @SerialName("target_ref") val targetRef: Double? = null,
    @SerialName("target_high") val targetHigh: Double? = null,
    @SerialName("target_low") val targetLow: Double? = null,
    val price: Double? = null,
    val changes: List<BAnalystChange> = emptyList(),
    val pros: List<String> = emptyList(),
    val cons: List<String> = emptyList(),
    val note: String = "",
)

@Serializable
data class BScore(val key: String = "", val name: String = "", val score: Int = 0, val text: String = "")

@Serializable
data class BHolding(val symbol: String = "", val name: String = "", val weight: Double = 0.0)

@Serializable
data class MarketItem(
    val symbol: String = "",
    val name: String = "",
    val price: Double? = null,
    @SerialName("change_pct") val changePct: Double? = null,
)

@Serializable
data class BAsset(
    val symbol: String = "",
    val name: String? = null,
    val role: String? = null,
    val fundamentals: BFundamentals? = null,
    val technical: BTechnical? = null,
    val overnight: BOvernight? = null,
    val signal: BSignal? = null,
    val analysts: BAnalysts? = null,
    val scorecard: List<BScore> = emptyList(),
    /** Cotización de la que salen las cuentas y los analistas, si no es la tuya. */
    @SerialName("data_symbol") val dataSymbol: String? = null,
    val analysis: JsonObject? = null,
    val entorno: JsonObject? = null,
    @SerialName("news_ids") val newsIds: List<String> = emptyList(),
)

@Serializable
data class BFundamentals(
    val name: String? = null,
    val sector: String? = null,
    @SerialName("sector_es") val sectorEs: String? = null,
    val country: String? = null,
    val industry: String? = null,
    val currency: String? = null,
    @SerialName("market_cap") val marketCap: Double? = null,
    val pe: Double? = null,
    @SerialName("forward_pe") val forwardPe: Double? = null,
    val peg: Double? = null,
    @SerialName("price_to_book") val priceToBook: Double? = null,
    @SerialName("profit_margin") val profitMargin: Double? = null,
    @SerialName("revenue_growth") val revenueGrowth: Double? = null,
    @SerialName("earnings_growth") val earningsGrowth: Double? = null,
    @SerialName("debt_to_equity") val debtToEquity: Double? = null,
    @SerialName("dividend_yield") val dividendYield: Double? = null,
    val beta: Double? = null,
    @SerialName("analyst_mean") val analystMean: Double? = null,
    @SerialName("analyst_key") val analystKey: String? = null,
    @SerialName("analyst_count") val analystCount: Double? = null,
    @SerialName("target_mean") val targetMean: Double? = null,
    @SerialName("target_high") val targetHigh: Double? = null,
    @SerialName("target_low") val targetLow: Double? = null,
    @SerialName("fifty_two_high") val high52: Double? = null,
    @SerialName("fifty_two_low") val low52: Double? = null,
    @SerialName("next_earnings") val nextEarnings: String? = null,
    @SerialName("pe_comment") val peComment: String? = null,
)

@Serializable
data class BTechnical(
    @SerialName("as_of") val asOf: String? = null,
    val price: Double? = null,
    val indicators: BIndicators? = null,
    val levels: List<BLevel> = emptyList(),
    val trendlines: List<BTrend> = emptyList(),
    val patterns: List<BPattern> = emptyList(),
    val signals: List<BSig> = emptyList(),
    val score: Double? = null,
    val bias: String? = null,
    @SerialName("method_es") val method: String? = null,
)

@Serializable
data class BIndicators(
    val price: Double? = null,
    val sma20: Double? = null,
    val sma50: Double? = null,
    val sma200: Double? = null,
    val rsi: Double? = null,
    val macd: Double? = null,
    @SerialName("macd_signal") val macdSignal: Double? = null,
    @SerialName("bb_upper") val bbUpper: Double? = null,
    @SerialName("bb_lower") val bbLower: Double? = null,
    val atr: Double? = null,
    @SerialName("volume_ratio") val volumeRatio: Double? = null,
    @SerialName("obv_trend") val obvTrend: String? = null,
    @SerialName("change_1d") val change1d: Double? = null,
    @SerialName("change_1w") val change1w: Double? = null,
    @SerialName("change_1m") val change1m: Double? = null,
    @SerialName("change_ytd") val changeYtd: Double? = null,
)

@Serializable
data class BLevel(
    val price: Double = 0.0,
    val low: Double? = null,
    val high: Double? = null,
    val kind: String = "soporte",
    val touches: Int = 0,
    @SerialName("last_touch") val lastTouch: String? = null,
    @SerialName("first_touch") val firstTouch: String? = null,
    val strength: Double? = null,
    @SerialName("distance_pct") val distancePct: Double? = null,
    val explanation: String = "",
)

@Serializable
data class BTrend(
    val kind: String = "soporte",
    val direction: String? = null,
    @SerialName("start_date") val startDate: String = "",
    @SerialName("start_price") val startPrice: Double = 0.0,
    @SerialName("anchor_date") val anchorDate: String? = null,
    @SerialName("anchor_price") val anchorPrice: Double? = null,
    @SerialName("end_date") val endDate: String = "",
    @SerialName("end_price") val endPrice: Double = 0.0,
    @SerialName("slope_pct_month") val slopePctMonth: Double? = null,
    val touches: Int = 0,
    val broken: Boolean = false,
    val explanation: String = "",
)

@Serializable
data class BPattern(
    val name: String = "",
    val status: String = "descartado",
    val confidence: String? = null,
    val explanation: String = "",
    val why: String = "",
    val confirmed: Boolean? = null,
    val neckline: Double? = null,
)

@Serializable
data class BSig(val weight: Double = 0.0, val text: String = "")

@Serializable
data class BOvernight(
    @SerialName("regular_price") val regularPrice: Double? = null,
    @SerialName("previous_close") val previousClose: Double? = null,
    @SerialName("regular_change_pct") val regularChangePct: Double? = null,
    @SerialName("post_price") val postPrice: Double? = null,
    @SerialName("post_change_pct") val postChangePct: Double? = null,
    @SerialName("pre_price") val prePrice: Double? = null,
    @SerialName("pre_change_pct") val preChangePct: Double? = null,
    @SerialName("market_state") val marketState: String? = null,
    @SerialName("as_of") val asOf: String? = null,
)

@Serializable
data class BSignal(
    val action: String = "mantener",
    val score: Double = 0.0,
    val confidence: String = "baja",
    val components: Map<String, Double> = emptyMap(),
    val reasons: List<String> = emptyList(),
    val risks: List<String> = emptyList(),
    val deteriorating: Boolean = false,
    @SerialName("method_es") val method: String? = null,
)

@Serializable
data class BSource(val name: String = "", val url: String = "", val tier: String = "baja")

@Serializable
data class BNews(
    val id: String = "",
    val title: String = "",
    val url: String = "",
    val source: String = "",
    val published: String = "",
    val snippet: String? = null,
    val sources: List<BSource> = emptyList(),
    val tickers: List<String> = emptyList(),
    val relation: String? = null,
    val category: String? = null,
    val sentiment: Double? = null,
    val impact: String? = null,
    val figures: List<String> = emptyList(),
    @SerialName("summary_es") val summary: String? = null,
    @SerialName("why_es") val why: String? = null,
    val verification: String = "una_fuente",
    @SerialName("verification_text") val verificationText: String? = null,
    @SerialName("warning_es") val warning: String? = null,
    @SerialName("classified_by") val classifiedBy: String? = null,
    val origins: List<String> = emptyList(),
    val hints: List<String> = emptyList(),
    val funds: List<String> = emptyList(),
    val score: Double = 0.0,
)

@Serializable
data class BContrib(
    val symbol: String = "",
    val name: String = "",
    val weight: Double? = null,
    @SerialName("return_pct") val returnPct: Double? = null,
    @SerialName("contribution_pts") val contributionPts: Double? = null,
    val sector: String? = null,
)

@Serializable
data class BSector(val sector: String = "", val pts: Double? = null)

@Serializable
data class BFundOut(
    val id: String? = null,
    val name: String? = null,
    val symbol: String? = null,
    val proxy: String? = null,
    @SerialName("session_date") val sessionDate: String? = null,
    @SerialName("index_change_pct") val indexChangePct: Double? = null,
    @SerialName("fx_effect_pts") val fxEffectPts: Double? = null,
    @SerialName("estimated_change_pct") val estimatedChangePct: Double? = null,
    val nav: Double? = null,
    @SerialName("nav_change_pct") val navChangePct: Double? = null,
    @SerialName("nav_date") val navDate: String? = null,
    @SerialName("contributors_pos") val contributorsPos: List<BContrib> = emptyList(),
    @SerialName("contributors_neg") val contributorsNeg: List<BContrib> = emptyList(),
    @SerialName("explained_pts") val explainedPts: Double? = null,
    @SerialName("coverage_pct") val coveragePct: Double? = null,
    @SerialName("rest_pts") val restPts: Double? = null,
    val sectors: List<BSector> = emptyList(),
    @SerialName("sector_weights") val sectorWeights: Map<String, Double> = emptyMap(),
    @SerialName("top_holdings") val topHoldings: List<BHolding> = emptyList(),
    @SerialName("method_es") val method: String? = null,
    @SerialName("explanation_es") val explanation: String? = null,
    val brief: JsonObject? = null,
    @SerialName("drivers_news") val driversNews: Map<String, List<String>> = emptyMap(),
)

@Serializable
data class BAlert(
    val id: String = "",
    val level: String = "media",
    val title: String = "",
    val body: String = "",
    val ticker: String? = null,
)

@Serializable
data class BLlmStat(
    val ok: Int = 0,
    val fail: Int = 0,
    @SerialName("rate_limited") val rateLimited: Int = 0,
    val model: String? = null,
)

@Serializable
data class BLlm(
    val available: List<String> = emptyList(),
    val stats: Map<String, BLlmStat> = emptyMap(),
    val calls: Int = 0,
)

// ------------------------------------------------------------ utilidades JSON flexibles
/** Convierte cualquier valor JSON (texto, lista, objeto) en texto legible. */
fun JsonElement?.asText(): String = when (this) {
    null, is JsonNull -> ""
    is JsonPrimitive -> content
    is JsonArray -> joinToString("\n") { "• " + it.asText() }
    is JsonObject -> entries.joinToString("\n") { (k, v) -> "$k: ${v.asText()}" }
}

fun JsonElement?.asStringList(): List<String> = when (this) {
    null, is JsonNull -> emptyList()
    is JsonArray -> map { it.asText() }.filter { it.isNotBlank() }
    is JsonPrimitive -> content.split(",").map { it.trim() }.filter { it.isNotBlank() }
    is JsonObject -> values.map { it.asText() }
}
