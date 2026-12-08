package com.johankrs.pdfg.backup

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class DriveFile(
    val id: String,
    val name: String,
    val size: Long,
    val modifiedTime: String,
    val props: Map<String, String>,
)

/**
 * Cliente mínimo da API REST do Google Drive v3 (sem bibliotecas extras).
 * Usa o escopo drive.file: o app só enxerga os arquivos que ele mesmo criou.
 */
class DriveClient(private val token: String) {

    private val api = "https://www.googleapis.com/drive/v3"
    private val upload = "https://www.googleapis.com/upload/drive/v3"
    private val fields = "id,name,size,modifiedTime,appProperties"

    private fun open(url: String, method: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = if (method == "PATCH") "POST" else method
            if (method == "PATCH") setRequestProperty("X-HTTP-Method-Override", "PATCH")
            setRequestProperty("Authorization", "Bearer $token")
            connectTimeout = 30_000
            readTimeout = 120_000
        }

    private fun HttpURLConnection.check(): HttpURLConnection {
        val code = responseCode
        if (code !in 200..299) {
            val err = runCatching { errorStream?.bufferedReader()?.readText() }.getOrNull().orEmpty()
            disconnect()
            throw DriveException(code, "Drive HTTP $code: ${err.take(300)}")
        }
        return this
    }

    private fun HttpURLConnection.json(): JSONObject = check().inputStream.use { JSONObject(it.bufferedReader().readText()) }

    private fun HttpURLConnection.sendJson(body: JSONObject) {
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        outputStream.use { it.write(body.toString().toByteArray()) }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun q(s: String) = s.replace("\\", "\\\\").replace("'", "\\'")

    private fun parse(o: JSONObject): DriveFile {
        val propsObj = o.optJSONObject("appProperties")
        val props = buildMap { propsObj?.keys()?.forEach { k -> put(k, propsObj.optString(k)) } }
        return DriveFile(o.getString("id"), o.optString("name"), o.optString("size", "0").toLongOrNull() ?: 0L,
            o.optString("modifiedTime"), props)
    }

    fun query(query: String): List<DriveFile> {
        val out = mutableListOf<DriveFile>()
        var pageToken: String? = null
        do {
            val url = "$api/files?q=${enc(query)}&spaces=drive&pageSize=200&orderBy=modifiedTime%20desc" +
                "&fields=${enc("nextPageToken,files($fields)")}" + (pageToken?.let { "&pageToken=${enc(it)}" } ?: "")
            val res = open(url, "GET").json()
            val arr: JSONArray = res.optJSONArray("files") ?: JSONArray()
            for (i in 0 until arr.length()) out += parse(arr.getJSONObject(i))
            pageToken = res.optString("nextPageToken").ifBlank { null }
        } while (pageToken != null)
        return out
    }

    fun findOrCreateFolder(name: String): String {
        query("name = '${q(name)}' and mimeType = 'application/vnd.google-apps.folder' and trashed = false")
            .firstOrNull()?.let { return it.id }
        val c = open("$api/files?fields=id", "POST")
        c.sendJson(JSONObject().put("name", name).put("mimeType", "application/vnd.google-apps.folder"))
        return c.json().getString("id")
    }

    fun listIn(folderId: String): List<DriveFile> = query("'${q(folderId)}' in parents and trashed = false")

    /**
     * Envia um arquivo (upload "resumable", próprio para arquivos grandes).
     * Se [existingId] for informado, atualiza o mesmo arquivo: o Drive guarda as
     * versões anteriores no histórico de versões.
     */
    fun uploadFile(
        folderId: String, name: String, mime: String, props: Map<String, String>,
        length: Long, input: InputStream, existingId: String?,
    ): String {
        val meta = JSONObject().put("name", name)
        meta.put("appProperties", JSONObject(props))
        val init = if (existingId == null) {
            meta.put("parents", JSONArray().put(folderId))
            open("$upload/files?uploadType=resumable&fields=id", "POST")
        } else {
            open("$upload/files/${enc(existingId)}?uploadType=resumable&fields=id", "PATCH")
        }
        init.setRequestProperty("X-Upload-Content-Type", mime)
        init.setRequestProperty("X-Upload-Content-Length", length.toString())
        init.sendJson(meta)
        init.check()
        val location = init.getHeaderField("Location") ?: throw IOException("Drive não devolveu o endereço de upload")
        init.disconnect()

        val put = (URL(location).openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            doOutput = true
            connectTimeout = 30_000
            readTimeout = 300_000
            setRequestProperty("Content-Type", mime)
            setFixedLengthStreamingMode(length)
        }
        put.outputStream.use { out -> copyExactly(input, out, length) }
        return put.json().getString("id")
    }

    fun download(id: String, out: OutputStream) {
        val c = open("$api/files/${enc(id)}?alt=media", "GET").check()
        c.inputStream.use { it.copyTo(out, 1 shl 20) }
    }

    fun delete(id: String) {
        open("$api/files/${enc(id)}", "DELETE").check().disconnect()
    }

    private fun copyExactly(input: InputStream, out: OutputStream, length: Long) {
        val buf = ByteArray(1 shl 20)
        var left = length
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) throw IOException("Arquivo terminou antes do esperado")
            out.write(buf, 0, n)
            left -= n
        }
    }
}

class DriveException(val code: Int, message: String) : IOException(message)
