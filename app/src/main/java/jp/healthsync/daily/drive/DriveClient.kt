package jp.healthsync.daily.drive

import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class DriveFileRef(
    val id: String,
    val name: String,
)

class DriveHttpException(
    val status: Int,
    val body: String,
    message: String,
) : IOException(message)

/**
 * Drive REST v3 with the drive.file scope. The app can only see files it created.
 */
class DriveClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build(),
) {
    fun find(accessToken: String, query: String): List<DriveFileRef> {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name()).replace("+", "%20")
        val url = "https://www.googleapis.com/drive/v3/files" +
            "?pageSize=10&fields=files(id,name)&q=$encoded"
        val body = execute(accessToken, Request.Builder().url(url).get().build())
        val files = JSONObject(body).optJSONArray("files") ?: JSONArray()
        return buildList {
            for (index in 0 until files.length()) {
                val item = files.getJSONObject(index)
                add(DriveFileRef(item.getString("id"), item.optString("name")))
            }
        }
    }

    fun createFolder(accessToken: String, name: String, parentId: String?): DriveFileRef {
        val metadata = JSONObject().apply {
            put("name", name)
            put("mimeType", FOLDER_MIME)
            if (parentId != null) put("parents", JSONArray().put(parentId))
        }
        val request = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?fields=id,name")
            .post(metadata.toString().toRequestBody(JSON))
            .build()
        val body = execute(accessToken, request)
        val json = JSONObject(body)
        return DriveFileRef(json.getString("id"), json.optString("name"))
    }

    fun createFile(
        accessToken: String,
        name: String,
        parentId: String,
        content: String,
        mimeType: String,
    ): DriveFileRef {
        val metadata = JSONObject().apply {
            put("name", name)
            put("parents", JSONArray().put(parentId))
            put("mimeType", mimeType)
        }
        return upload(
            accessToken = accessToken,
            url = "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,name",
            method = "POST",
            metadataJson = metadata.toString(),
            content = content,
            mimeType = mimeType,
        )
    }

    fun updateFile(
        accessToken: String,
        fileId: String,
        content: String,
        mimeType: String,
    ): DriveFileRef {
        return upload(
            accessToken = accessToken,
            url = "https://www.googleapis.com/upload/drive/v3/files/$fileId?uploadType=multipart&fields=id,name",
            method = "PATCH",
            metadataJson = "{}",
            content = content,
            mimeType = mimeType,
        )
    }

    fun ensureFolder(accessToken: String, name: String, parentId: String): DriveFileRef {
        val existing = find(accessToken, DriveQuery.folderInParent(name, parentId))
        if (existing.isNotEmpty()) return existing.first()
        return createFolder(accessToken, name, parentId)
    }

    fun upsertDayFile(
        accessToken: String,
        folderId: String,
        fileName: String,
        content: String,
        knownFileId: String?,
    ): DriveFileRef {
        val mime = JSONL_MIME
        if (!knownFileId.isNullOrBlank()) {
            try {
                return updateFile(accessToken, knownFileId, content, mime)
            } catch (error: DriveHttpException) {
                if (error.status != 404) throw error
            }
        }
        val matches = find(accessToken, DriveQuery.fileInParent(fileName, folderId))
        if (matches.isNotEmpty()) {
            val keep = matches.first()
            return updateFile(accessToken, keep.id, content, mime)
        }
        return createFile(accessToken, fileName, folderId, content, mime)
    }

    private fun upload(
        accessToken: String,
        url: String,
        method: String,
        metadataJson: String,
        content: String,
        mimeType: String,
    ): DriveFileRef {
        val bytes = DriveMultipart.body(metadataJson, content, mimeType)
        val body = bytes.toRequestBody(DriveMultipart.contentTypeHeader().toMediaType())
        val builder = Request.Builder().url(url)
        val request = if (method == "PATCH") builder.patch(body).build() else builder.post(body).build()
        val response = execute(accessToken, request)
        val json = JSONObject(response)
        return DriveFileRef(json.getString("id"), json.optString("name"))
    }

    private fun execute(accessToken: String, request: Request): String {
        val authed = request.newBuilder()
            .header("Authorization", "Bearer $accessToken")
            .header("User-Agent", "HealthDaily/1.0")
            .build()
        http.newCall(authed).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw DriveHttpException(
                    status = response.code,
                    body = body,
                    message = driveErrorMessage(response.code, body),
                )
            }
            return body
        }
    }

    companion object {
        const val ROOT = "root"
        const val FOLDER_MIME = "application/vnd.google-apps.folder"
        const val JSONL_MIME = "application/x-ndjson"
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}

fun driveErrorMessage(status: Int, body: String): String {
    val detail = body.replace("\n", " ").trim().take(240)
    return if (detail.isEmpty()) "Drive HTTP $status" else "Drive HTTP $status $detail"
}
