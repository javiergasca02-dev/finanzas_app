package com.javier.finanzas.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class PricePoint(val t: Long, val v: Double)

data class ChartData(
    val symbol: String,
    val currency: String,
    val name: String?,
    val exchange: String?,
    val regularPrice: Double?,
    val previousClose: Double?,
    val regularTime: Long?,
    val marketState: String?,
    val points: List<PricePoint>,
    val volumes: List<Long> = emptyList(),
    val regularStart: Long? = null,
    val regularEnd: Long? = null,
)

data class SearchResult(
    val symbol: String,
    val name: String,
    val exchange: String?,
    val type: String?,
)

/** Cliente de los endpoints públicos (sin clave) de Yahoo Finance. */
class YahooClient(private val http: OkHttpClient = defaultHttp()) {

    companion object {
        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()

        private const val UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    }

    private fun get(url: String): JsonObject {
        val req = Request.Builder().url(url).header("User-Agent", UA).header("Accept", "application/json").build()
        http.newCall(req).execute().use { r ->
            val body = r.body?.string() ?: ""
            if (!r.isSuccessful) throw java.io.IOException("Yahoo ${r.code}: ${body.take(120)}")
            return json.parseToJsonElement(body).jsonObject
        }
    }

    /**
     * range: 1d,5d,1mo,6mo,1y,5y,max · interval: 1m,5m,15m,60m,1d,1wk
     */
    suspend fun chart(symbol: String, range: String, interval: String, prePost: Boolean = false): ChartData =
        withContext(Dispatchers.IO) {
            val s = URLEncoder.encode(symbol, "UTF-8")
            val hosts = listOf("query1", "query2")
            var last: Exception? = null
            for (h in hosts) {
                try {
                    val o = get("https://$h.finance.yahoo.com/v8/finance/chart/$s?range=$range&interval=$interval&includePrePost=$prePost&events=div%2Csplit")
                    return@withContext parseChart(symbol, o)
                } catch (e: Exception) {
                    last = e
                }
            }
            throw last ?: java.io.IOException("Sin datos")
        }

    private fun parseChart(symbol: String, o: JsonObject): ChartData {
        val res = o["chart"]!!.jsonObject["result"]!!.jsonArray[0].jsonObject
        val meta = res["meta"]!!.jsonObject
        val ts = (res["timestamp"] as? JsonArray)?.map { it.jsonPrimitive.longOrNull ?: 0L } ?: emptyList()
        val quote = (res["indicators"]?.jsonObject?.get("quote") as? JsonArray)?.firstOrNull()?.jsonObject
        val closes = (quote?.get("close") as? JsonArray)?.map { (it as? JsonPrimitive)?.doubleOrNull } ?: emptyList()
        val vols = (quote?.get("volume") as? JsonArray)?.map { (it as? JsonPrimitive)?.longOrNull ?: 0L } ?: emptyList()
        val pts = ArrayList<PricePoint>(ts.size)
        val vv = ArrayList<Long>(ts.size)
        for (i in ts.indices) {
            val c = closes.getOrNull(i) ?: continue
            if (c.isNaN()) continue
            pts.add(PricePoint(ts[i], c))
            vv.add(vols.getOrNull(i) ?: 0L)
        }
        val period = meta["currentTradingPeriod"]?.jsonObject?.get("regular")?.jsonObject
        return ChartData(
            symbol = symbol,
            currency = meta.str("currency") ?: "EUR",
            name = meta.str("longName") ?: meta.str("shortName"),
            exchange = meta.str("fullExchangeName") ?: meta.str("exchangeName"),
            regularPrice = meta.num("regularMarketPrice"),
            previousClose = meta.num("chartPreviousClose") ?: meta.num("previousClose"),
            regularTime = meta["regularMarketTime"]?.jsonPrimitive?.longOrNull,
            marketState = meta.str("marketState"),
            points = pts,
            volumes = vv,
            regularStart = period?.get("start")?.jsonPrimitive?.longOrNull,
            regularEnd = period?.get("end")?.jsonPrimitive?.longOrNull,
        )
    }

    suspend fun search(q: String): List<SearchResult> = withContext(Dispatchers.IO) {
        val enc = URLEncoder.encode(q, "UTF-8")
        val o = get("https://query2.finance.yahoo.com/v1/finance/search?q=$enc&quotesCount=12&newsCount=0&lang=es-ES&region=ES")
        (o["quotes"] as? JsonArray)?.mapNotNull { e ->
            val j = e.jsonObject
            val sym = j.str("symbol") ?: return@mapNotNull null
            SearchResult(
                symbol = sym,
                name = j.str("longname") ?: j.str("shortname") ?: sym,
                exchange = j.str("exchDisp") ?: j.str("exchange"),
                type = j.str("quoteType"),
            )
        } ?: emptyList()
    }
}

internal fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
internal fun JsonObject.num(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull
internal fun JsonObject.bool(k: String): Boolean? = (this[k] as? JsonPrimitive)?.booleanOrNull
