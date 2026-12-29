package jp.healthsync.daily.drive

/** Drive v3 `q` fragments. Names are escaped so a quote cannot break the query. */
object DriveQuery {
    fun folderInParent(name: String, parentId: String): String {
        return "mimeType = 'application/vnd.google-apps.folder' and name = '${escape(name)}' " +
            "and '${escape(parentId)}' in parents and trashed = false"
    }

    fun fileInParent(name: String, parentId: String): String {
        return "name = '${escape(name)}' and '${escape(parentId)}' in parents and trashed = false"
    }

    fun escape(value: String): String = value.replace("\\", "\\\\").replace("'", "\\'")
}
