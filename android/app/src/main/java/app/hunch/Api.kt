package app.hunch

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** An error the Hunch proxy reported, with its machine code (e.g. "closed", "already-sealed"). */
class ApiException(val status: Int, val code: String, message: String) : IOException(message)

/**
 * Talks to the Hunch proxy. The proxy holds the Coingecko key, builds the rounds, sponsors devnet
 * seals and scores them; the app never sees an API key.
 */
class ProxyClient(base: String) {
    private val base = base.trimEnd('/')

    suspend fun today(wallet: String?): Today =
        parseToday(get("/v1/today" + (wallet?.let { "?wallet=${enc(it)}" } ?: "")))

    suspend fun round(id: String, wallet: String?): Round =
        parseRound(get("/v1/round/${enc(id)}" + (wallet?.let { "?wallet=${enc(it)}" } ?: "")))

    suspend fun live(id: String): Live = parseLive(get("/v1/live/${enc(id)}"))

    suspend fun practice(wallet: String): Round =
        parseRound(post("/v1/practice", JSONObject().put("wallet", wallet)))

    suspend fun buildSeal(roundId: String, wallet: String, network: String, calls: List<Call>): BuiltSeal {
        val o = post("/v1/seal/build", sealBody(roundId, wallet, network, calls))
        return BuiltSeal(
            roundId = o.getString("roundId"),
            network = o.getString("network"),
            memo = o.getString("memo"),
            sponsored = o.optBoolean("sponsored"),
            transaction = Base64.decode(o.getString("transaction"), Base64.DEFAULT),
            closesAt = o.optLong("closesAt"),
        )
    }

    /** The stored seal, or null while the transaction is not yet visible to the proxy's RPC. */
    suspend fun confirmSeal(roundId: String, wallet: String, network: String, calls: List<Call>, signature: String): Seal? {
        val o = post("/v1/seal/confirm", sealBody(roundId, wallet, network, calls).put("signature", signature))
        return if (o.optBoolean("ok")) parseSeal(o.getJSONObject("seal")) else null
    }

    suspend fun me(wallet: String): Me = parseMe(get("/v1/me/${enc(wallet)}"))

    suspend fun league(period: String): League = parseLeague(get("/v1/league?period=${enc(period)}"))

    suspend fun pnl(wallet: String): Pnl = parsePnl(get("/v1/pnl/${enc(wallet)}"))

    private fun sealBody(roundId: String, wallet: String, network: String, calls: List<Call>) = JSONObject()
        .put("roundId", roundId)
        .put("wallet", wallet)
        .put("network", network)
        .put("calls", JSONArray(calls.map { JSONObject().put("dir", it.dir.toString()).put("conf", it.conf) }))

    private suspend fun get(path: String): JSONObject = request("GET", path, null)

    private suspend fun post(path: String, body: JSONObject): JSONObject = request("POST", path, body)

    private suspend fun request(method: String, path: String, body: JSONObject?): JSONObject = withContext(Dispatchers.IO) {
        val conn = URL(base + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 10_000
            conn.readTimeout = 25_000
            conn.setRequestProperty("Accept", "application/json")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (status !in 200..299) {
                throw ApiException(status, json?.str("error") ?: "http-$status", json?.str("message") ?: json?.str("error") ?: "Request failed ($status)")
            }
            json ?: throw IOException("Bad response from the Hunch server")
        } finally {
            conn.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
