// SPDX-License-Identifier: GPL-3.0-or-later
package id.kdm.app

import java.security.MessageDigest
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** Mengubah link halaman gofile.io/d/<id> menjadi link file langsung + cookie yang dibutuhkan. */
object Gofile {
    class Entry(val name: String, val link: String)
    class Result(val token: String, val files: List<Entry>)

    private const val UA = "Mozilla/5.0"
    private const val SALT = "12af056dacea0b"
    private val http = OkHttpClient()

    fun contentId(url: String): String? =
        Regex("""^https?://(?:www\.)?gofile\.io/d/([A-Za-z0-9]+)""").find(url.trim())?.groupValues?.get(1)

    private fun sha256(s: String) =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun websiteToken(accountToken: String) =
        sha256("$UA::en-US::$accountToken::${System.currentTimeMillis() / 1000 / 14400}::$SALT")

    private fun Request.Builder.common(accountToken: String) = this
        .header("User-Agent", UA).header("Origin", "https://gofile.io").header("Referer", "https://gofile.io/")
        .header("X-BL", "en-US").header("X-Website-Token", websiteToken(accountToken))

    private fun call(req: Request): JSONObject = http.newCall(req).execute().use { r ->
        val body = r.body.string()
        val json = try { JSONObject(body) } catch (e: Exception) { throw Exception("Respons gofile tidak valid (${r.code})") }
        if (json.optString("status") != "ok") throw Exception("Gofile: ${json.optString("status", "error")}")
        json
    }

    fun resolve(id: String): Result {
        val acc = call(Request.Builder().url("https://api.gofile.io/accounts")
            .post("".toRequestBody()).common("").build())
        val token = acc.getJSONObject("data").getString("token")
        val files = ArrayList<Entry>()
        walk(id, token, files, 0)
        if (files.isEmpty()) throw Exception("Tidak ada file di link gofile ini")
        return Result(token, files)
    }

    private fun walk(id: String, token: String, out: MutableList<Entry>, depth: Int) {
        val json = call(Request.Builder()
            .url("https://api.gofile.io/contents/$id?cache=true&sortField=createTime&sortDirection=1")
            .header("Authorization", "Bearer $token").common(token).build())
        val data = json.getJSONObject("data")
        val children = data.optJSONObject("children")
        if (children == null) {
            // satu file saja
            if (data.optString("type") == "file") out += Entry(data.getString("name"), data.getString("link"))
            return
        }
        for (key in children.keys()) {
            val c = children.getJSONObject(key)
            if (c.optString("type") == "folder") { if (depth < 3) walk(c.getString("id"), token, out, depth + 1) }
            else out += Entry(c.getString("name"), c.getString("link"))
        }
    }
}
