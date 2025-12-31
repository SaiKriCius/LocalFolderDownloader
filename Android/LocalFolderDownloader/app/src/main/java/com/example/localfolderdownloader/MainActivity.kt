package com.example.localfolderdownloader

import android.content.*
import android.net.Uri
import android.os.*
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.documentfile.provider.DocumentFile
import androidx.recyclerview.widget.LinearLayoutManager
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    // UI
    private lateinit var ipInput: EditText
    private lateinit var showFilesBtn: Button
    private lateinit var refreshBtn: Button
    private lateinit var recycler: androidx.recyclerview.widget.RecyclerView

    // Download panel
    private lateinit var downloadPanel: LinearLayout
    private lateinit var currentFileText: TextView
    private lateinit var fileProgressBar: ProgressBar
    private lateinit var folderProgressText: TextView
    private lateinit var cancelBtn: Button

    // Data
    private val files = mutableListOf<FileItem>()
    private lateinit var adapter: FileAdapter

    private var currentPath = ""
    private val pathStack = ArrayDeque<String>()

    // Download state
    private val downloadState = DownloadState()

    // SAF
    private val PREFS = "prefs"
    private val KEY_URI = "download_uri"
    private val PICK_FOLDER = 1001

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        ipInput = findViewById(R.id.ipInput)
        showFilesBtn = findViewById(R.id.showFilesBtn)
        refreshBtn = findViewById(R.id.refreshBtn)
        recycler = findViewById(R.id.fileRecycler)

        downloadPanel = findViewById(R.id.downloadPanel)
        currentFileText = findViewById(R.id.currentFileText)
        fileProgressBar = findViewById(R.id.fileProgressBar)
        folderProgressText = findViewById(R.id.folderProgressText)
        cancelBtn = findViewById(R.id.cancelDownloadBtn)

        adapter = FileAdapter(
            files,
            onFolderClick = { pos -> openFolder(pos) },
            onLongClick = { pos -> showActions(pos) }
        )

        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        ipInput.setText(
            getSharedPreferences(PREFS, MODE_PRIVATE).getString("ip", "")
        )

        restoreTree()

        showFilesBtn.setOnClickListener {
            saveIp()
            currentPath = ""
            pathStack.clear()
            loadFiles()
        }

        refreshBtn.setOnClickListener { loadFiles() }

        cancelBtn.setOnClickListener {
            downloadState.cancelRequested.set(true)
        }
    }

    override fun onBackPressed() {
        if (pathStack.isNotEmpty()) {
            currentPath = pathStack.removeLast()
            loadFiles()
        } else {
            super.onBackPressed()
        }
    }

    // ---------- FILE LIST ----------

    private fun loadFiles() {
        val ip = ipInput.text.toString().trim()
        if (ip.isEmpty()) return

        files.clear()
        adapter.notifyDataSetChanged()

        val url =
            if (currentPath.isEmpty())
                "http://$ip:8888/list"
            else
                "http://$ip:8888/list?path=${Uri.encode(currentPath)}"

        thread {
            try {
                val arr = JSONArray(URL(url).readText())
                runOnUiThread {
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        files.add(
                            FileItem(
                                o.getString("name"),
                                o.getString("type"),
                                o.getLong("size")
                            )
                        )
                    }
                    adapter.notifyDataSetChanged()
                }
            } catch (_: Exception) {}
        }
    }

    private fun resolvePath(name: String): String =
        if (currentPath.isEmpty()) name else "$currentPath/$name"

    private fun openFolder(position: Int) {
        val item = files[position]
        if (item.type != "folder") return

        pathStack.addLast(currentPath)
        currentPath = resolvePath(item.name)
        loadFiles()
    }

    // ---------- ACTIONS ----------

    private fun showActions(position: Int) {
        val item = files[position]

        val opts =
            if (item.type == "folder")
                arrayOf("Download", "Delete", "Rename", "Set Download Folder")
            else
                arrayOf("Download", "Delete", "Rename")

        AlertDialog.Builder(this)
            .setTitle(item.name)
            .setItems(opts) { _, i ->
                when (opts[i]) {
                    "Download" -> {
                        downloadState.reset()
                        if (item.type == "folder")
                            downloadFolder(resolvePath(item.name))
                        else
                            downloadSingle(resolvePath(item.name), item)
                    }
                    "Delete" -> deleteItem(item)
                    "Rename" -> renameItem(item)
                    "Set Download Folder" -> pickFolder()
                }
            }
            .show()
    }

    // ---------- DOWNLOAD ----------

    private fun downloadSingle(path: String, item: FileItem) {
        val tree = getTree() ?: run { pickFolder(); return }

        showDownloadPanel(item.name, item.size, 1, 1)

        thread {
            downloadState.isRunning.set(true)
            streamToSaf(path, tree, item.name, item.size)
            downloadState.isRunning.set(false)
            runOnUiThread { hideDownloadPanel() }
        }
    }

    private fun downloadFolder(path: String) {
        val ip = ipInput.text.toString().trim()
        val rootTree = getTree() ?: run { pickFolder(); return }

        thread {
            downloadState.isRunning.set(true)

            val list = JSONArray(
                URL("http://$ip:8888/list_recursive?path=${Uri.encode(path)}").readText()
            )

            val baseName = path.substringAfterLast("/")
            val targetRoot = createUniqueDir(rootTree, baseName)

            runOnUiThread {
                showDownloadPanel(baseName, 0, 0, list.length())
            }

            for (i in 0 until list.length()) {
                if (downloadState.cancelRequested.get()) break

                val obj = list.getJSONObject(i)
                val rel = obj.getString("path")
                val size = obj.getLong("size")

                runOnUiThread {
                    folderProgressText.text = "${i + 1} / ${list.length()}"
                    currentFileText.text = rel
                    fileProgressBar.progress = 0
                }

                streamToSaf("$path/$rel", targetRoot, rel, size)
            }

            downloadState.isRunning.set(false)
            runOnUiThread { hideDownloadPanel() }
        }
    }

    // ---------- SAF STREAM ----------

    private fun streamToSaf(
        serverPath: String,
        root: DocumentFile,
        rel: String,
        totalSize: Long
    ) {
        if (downloadState.cancelRequested.get()) return

        val ip = ipInput.text.toString().trim()
        var dir = root
        val parts = rel.split("/")

        for (i in 0 until parts.size - 1) {
            dir = dir.findFile(parts[i]) ?: dir.createDirectory(parts[i])!!
        }

        val file = dir.createFile("*/*", parts.last()) ?: return
        downloadState.currentFile = file

        val conn = URL("http://$ip:8888/$serverPath").openConnection() as HttpURLConnection
        val input = conn.inputStream
        val out = contentResolver.openOutputStream(file.uri) ?: return

        val buffer = ByteArray(8192)
        var read: Int
        var done = 0L

        while (input.read(buffer).also { read = it } != -1) {
            if (downloadState.cancelRequested.get()) break
            out.write(buffer, 0, read)
            done += read

            val percent = ((done * 100) / totalSize).toInt()
            runOnUiThread { fileProgressBar.progress = percent }
        }

        input.close()
        out.close()

        if (downloadState.cancelRequested.get()) {
            file.delete()
        }

        downloadState.currentFile = null
    }

    // ---------- ROOT FOLDER COLLISION FIX ----------

    private fun createUniqueDir(parent: DocumentFile, name: String): DocumentFile {
        var candidate = name
        var index = 1

        while (parent.findFile(candidate) != null) {
            candidate = "$name($index)"
            index++
        }

        return parent.createDirectory(candidate)!!
    }

    // ---------- DOWNLOAD PANEL ----------

    private fun showDownloadPanel(name: String, size: Long, done: Int, total: Int) {
        downloadPanel.visibility = View.VISIBLE
        currentFileText.text =
            if (size > 0) "$name • ${formatSize(size)}" else name
        fileProgressBar.progress = 0
        folderProgressText.text = "$done / $total"
    }

    private fun hideDownloadPanel() {
        if (downloadState.isRunning.get()) return
        downloadPanel.visibility = View.GONE
        downloadState.reset()
    }

    // ---------- DELETE / RENAME ----------

    private fun deleteItem(item: FileItem) {
        postJson("/delete", JSONObject().put("path", resolvePath(item.name)))
    }

    private fun renameItem(item: FileItem) {
        val input = EditText(this)
        input.setText(item.name)

        AlertDialog.Builder(this)
            .setTitle("Rename")
            .setView(input)
            .setPositiveButton("OK") { _, _ ->
                postJson(
                    "/rename",
                    JSONObject()
                        .put("old", resolvePath(item.name))
                        .put("new", resolvePath(input.text.toString()))
                )
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun postJson(endpoint: String, body: JSONObject) {
        val ip = ipInput.text.toString().trim()
        thread {
            try {
                val conn =
                    URL("http://$ip:8888$endpoint").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
                conn.inputStream.close()
                runOnUiThread { loadFiles() }
            } catch (_: Exception) {}
        }
    }

    // ---------- SAF ----------

    private fun pickFolder() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        i.addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        )
        startActivityForResult(i, PICK_FOLDER)
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == PICK_FOLDER && res == RESULT_OK) {
            val uri = data?.data ?: return
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            getSharedPreferences(PREFS, MODE_PRIVATE)
                .edit().putString(KEY_URI, uri.toString()).apply()
        }
    }

    private fun restoreTree() {
        getSharedPreferences(PREFS, MODE_PRIVATE)
            .getString(KEY_URI, null)
            ?.let {
                try {
                    contentResolver.takePersistableUriPermission(
                        Uri.parse(it),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                } catch (_: Exception) {}
            }
    }

    private fun getTree(): DocumentFile? {
        val uri = getSharedPreferences(PREFS, MODE_PRIVATE)
            .getString(KEY_URI, null) ?: return null
        return DocumentFile.fromTreeUri(this, Uri.parse(uri))
    }

    private fun saveIp() {
        getSharedPreferences(PREFS, MODE_PRIVATE)
            .edit().putString("ip", ipInput.text.toString()).apply()
    }

    private fun formatSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format("%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format("%.1f MB", mb)
        return String.format("%.1f GB", mb / 1024.0)
    }
}
