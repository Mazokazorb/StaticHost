package com.homestatic.server.server

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.homestatic.server.model.RequestLogEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class LocalHttpServer(
    private val context: Context,
    private val serverId: String,
    private val serverName: String,
    private val rootUri: Uri,
    private val requestedPort: Int,
    private val allowDirectoryListing: Boolean,
    private val enableCors: Boolean,
    private val onRequestLogged: (RequestLogEntry) -> Unit,
    private val onActiveConnectionsChanged: (Int) -> Unit
) {
    companion object {
        private val logIdGen = AtomicLong(1L)
        private val BUILD_OUTPUT_CANDIDATES = listOf("dist", "build", "out", "public")
    }

    private var serverSocket: ServerSocket? = null
    private var scope: CoroutineScope? = null
    private var acceptJob: Job? = null
    private val activeConnections = AtomicInteger(0)
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    val boundPort: Int
        get() = serverSocket?.localPort ?: 0

    fun start(): Int {
        val socket = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(requestedPort))
        }
        serverSocket = socket
        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = newScope

        acceptJob = newScope.launch {
            while (isActive && !socket.isClosed) {
                try {
                    val client = socket.accept()
                    launch { handleClient(client) }
                } catch (_: Exception) {
                    if (socket.isClosed) break
                }
            }
        }
        return socket.localPort
    }

    fun stop() {
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        acceptJob?.cancel()
        scope?.cancel()
        scope = null
        activeConnections.set(0)
        onActiveConnectionsChanged(0)
    }

    private fun resolveServeRoot(): DocumentFile? {
        val root = DocumentFile.fromTreeUri(context, rootUri) ?: return null
        val hasRootIndex = root.findFile("index.html")?.isFile == true ||
            root.findFile("index.htm")?.isFile == true
        if (hasRootIndex) return root

        val isNodeProject = root.findFile("package.json")?.isFile == true
        if (isNodeProject) {
            for (dirName in BUILD_OUTPUT_CANDIDATES) {
                val candidate = root.findFile(dirName)
                if (candidate != null && candidate.isDirectory) {
                    val hasIndex = candidate.findFile("index.html")?.isFile == true ||
                        candidate.findFile("index.htm")?.isFile == true
                    if (hasIndex) return candidate
                }
            }
        }
        return root
    }

    private fun handleClient(socket: Socket) {
        val startMs = System.currentTimeMillis()
        val clientIp = socket.inetAddress?.hostAddress ?: "desconhecido"
        onActiveConnectionsChanged(activeConnections.incrementAndGet())

        var method = "GET"
        var rawPath = "/"
        var statusCode = 500
        var bytesSent = 0L

        try {
            socket.soTimeout = 15_000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val out = socket.getOutputStream()

            val requestLine = reader.readLine()
            if (requestLine.isNullOrBlank()) {
                socket.close()
                return
            }

            val parts = requestLine.split(" ")
            method = parts.getOrElse(0) { "GET" }.uppercase(Locale.US)
            rawPath = parts.getOrElse(1) { "/" }.substringBefore("?")

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    headers[line.substring(0, idx).trim().lowercase(Locale.US)] =
                        line.substring(idx + 1).trim()
                }
            }

            if (method == "OPTIONS" && enableCors) {
                statusCode = 204
                writeHeaders(out, 204, "No Content", "text/plain", 0L)
                out.flush()
            } else if (method != "GET" && method != "HEAD") {
                statusCode = 405
                val msg = "405 Method Not Allowed".toByteArray()
                bytesSent = msg.size.toLong()
                writeHeaders(out, 405, "Method Not Allowed", "text/plain; charset=utf-8", bytesSent)
                out.write(msg)
                out.flush()
            } else {
                val decodedPath = URLDecoder.decode(rawPath, "UTF-8")
                val result = resolveDocument(decodedPath)
                if (result == null) {
                    statusCode = 404
                    val body = buildErrorHtml(404, "Arquivo não encontrado", decodedPath).toByteArray()
                    bytesSent = body.size.toLong()
                    writeHeaders(out, 404, "Not Found", "text/html; charset=utf-8", bytesSent)
                    if (method == "GET") out.write(body)
                    out.flush()
                } else if (result.isDirectory) {
                    val indexFile = result.findFile("index.html") ?: result.findFile("index.htm")
                    if (indexFile != null && indexFile.isFile) {
                        val served = serveFile(out, indexFile, method == "HEAD", headers["range"])
                        statusCode = served.first
                        bytesSent = served.second
                    } else if (allowDirectoryListing) {
                        statusCode = 200
                        val html = buildDirectoryListingHtml(decodedPath, result).toByteArray()
                        bytesSent = html.size.toLong()
                        writeHeaders(out, 200, "OK", "text/html; charset=utf-8", bytesSent)
                        if (method == "GET") out.write(html)
                        out.flush()
                    } else {
                        statusCode = 403
                        val body = buildErrorHtml(403, "Listagem de diretórios desativada", decodedPath).toByteArray()
                        bytesSent = body.size.toLong()
                        writeHeaders(out, 403, "Forbidden", "text/html; charset=utf-8", bytesSent)
                        if (method == "GET") out.write(body)
                        out.flush()
                    }
                } else {
                    val served = serveFile(out, result, method == "HEAD", headers["range"])
                    statusCode = served.first
                    bytesSent = served.second
                }
            }
        } catch (_: Exception) {
            statusCode = 500
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
            }
            onActiveConnectionsChanged(activeConnections.decrementAndGet().coerceAtLeast(0))
            val duration = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
            onRequestLogged(
                RequestLogEntry(
                    id = logIdGen.getAndIncrement(),
                    serverId = serverId,
                    serverName = serverName,
                    port = boundPort,
                    timestamp = timeFormat.format(Date()),
                    method = method,
                    path = rawPath,
                    statusCode = statusCode,
                    clientIp = clientIp,
                    bytesSent = bytesSent,
                    durationMs = duration
                )
            )
        }
    }

    private fun resolveDocument(decodedPath: String): DocumentFile? {
        val root = resolveServeRoot() ?: return null
        val segments = decodedPath
            .split("/")
            .filter { it.isNotEmpty() && it != "." }

        if (segments.any { it == ".." }) return null

        var current: DocumentFile = root
        for (segment in segments) {
            current = current.findFile(segment) ?: return null
        }
        return current
    }

    private fun serveFile(
        out: OutputStream,
        file: DocumentFile,
        headOnly: Boolean,
        rangeHeader: String?
    ): Pair<Int, Long> {
        val fileName = file.name ?: "file"
        val mime = MimeTypes.fromFileName(fileName)
        val totalSize = file.length()

        if (rangeHeader != null && rangeHeader.startsWith("bytes=") && totalSize > 0) {
            val rangeSpec = rangeHeader.removePrefix("bytes=").split("-")
            val start = rangeSpec.getOrNull(0)?.toLongOrNull() ?: 0L
            val end = rangeSpec.getOrNull(1)?.toLongOrNull()?.coerceAtMost(totalSize - 1) ?: (totalSize - 1)
            if (start in 0..end && end < totalSize) {
                val contentLength = end - start + 1
                val extra = mapOf(
                    "Accept-Ranges" to "bytes",
                    "Content-Range" to "bytes $start-$end/$totalSize"
                )
                writeHeaders(out, 206, "Partial Content", mime, contentLength, extra)
                if (!headOnly) {
                    context.contentResolver.openInputStream(file.uri)?.use { rawIn ->
                        val input = BufferedInputStream(rawIn)
                        var toSkip = start
                        while (toSkip > 0) {
                            val skipped = input.skip(toSkip)
                            if (skipped <= 0) break
                            toSkip -= skipped
                        }
                        val buffer = ByteArray(16 * 1024)
                        var remaining = contentLength
                        while (remaining > 0) {
                            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                            if (read == -1) break
                            out.write(buffer, 0, read)
                            remaining -= read
                        }
                    }
                }
                out.flush()
                return 206 to if (headOnly) 0L else contentLength
            }
        }

        val extra = if (totalSize > 0) mapOf("Accept-Ranges" to "bytes") else emptyMap()
        writeHeaders(out, 200, "OK", mime, totalSize, extra)
        var sent = 0L
        if (!headOnly) {
            context.contentResolver.openInputStream(file.uri)?.use { rawIn ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = rawIn.read(buffer)
                    if (read == -1) break
                    out.write(buffer, 0, read)
                    sent += read
                }
            }
        }
        out.flush()
        return 200 to sent
    }

    private fun writeHeaders(
        out: OutputStream,
        code: Int,
        reason: String,
        contentType: String,
        contentLength: Long,
        extraHeaders: Map<String, String> = emptyMap()
    ) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
        sb.append("Content-Type: ").append(contentType).append("\r\n")
        if (contentLength >= 0) {
            sb.append("Content-Length: ").append(contentLength).append("\r\n")
        }
        sb.append("Connection: close\r\n")
        sb.append("Cache-Control: no-cache\r\n")
        if (enableCors) {
            sb.append("Access-Control-Allow-Origin: *\r\n")
            sb.append("Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n")
        }
        extraHeaders.forEach { (k, v) ->
            sb.append(k).append(": ").append(v).append("\r\n")
        }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.UTF_8))
    }

    private fun buildDirectoryListingHtml(path: String, dir: DocumentFile): String {
        val cleanPath = if (path.endsWith("/")) path else "$path/"
        val children = dir.listFiles().sortedWith(
            compareBy<DocumentFile> { !it.isDirectory }.thenBy { it.name?.lowercase() ?: "" }
        )

        val rows = StringBuilder()
        if (cleanPath != "/") {
            val parent = cleanPath.dropLast(1).substringBeforeLast('/', "")
            val parentHref = if (parent.isEmpty()) "/" else "$parent/"
            rows.append("""<li><a href="$parentHref">📁 .. (Voltar)</a></li>""")
        }
        for (child in children) {
            val name = child.name ?: continue
            val encodedName = java.net.URLEncoder.encode(name, "UTF-8").replace("+", "%20")
            if (child.isDirectory) {
                rows.append("""<li><a href="$cleanPath$encodedName/">📁 $name/</a></li>""")
            } else {
                val sizeLabel = formatBytes(child.length())
                rows.append("""<li><a href="$cleanPath$encodedName">📄 $name</a> <span class="sz">$sizeLabel</span></li>""")
            }
        }

        return """<!DOCTYPE html>
<html lang="pt-BR">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Índice de $cleanPath</title>
<style>
body{font-family:system-ui,-apple-system,sans-serif;max-width:760px;margin:32px auto;padding:0 16px;color:#1a1c1e;background:#f8f9fa}
h1{font-size:1.2rem;font-weight:600;margin-bottom:16px;word-break:break-all}
ul{list-style:none;padding:0;background:#fff;border-radius:12px;border:1px solid #e1e3e6;overflow:hidden}
li{display:flex;justify-content:space-between;align-items:center;padding:12px 16px;border-bottom:1px solid #f0f1f3}
li:last-child{border-bottom:none}
a{text-decoration:none;color:#0b57d0;font-weight:500;word-break:break-all}
a:hover{text-decoration:underline}
.sz{color:#5f6368;font-size:0.85rem;margin-left:12px;white-space:nowrap}
</style>
</head>
<body>
<h1>Índice de $cleanPath</h1>
<ul>$rows</ul>
</body>
</html>"""
    }

    private fun buildErrorHtml(code: Int, title: String, path: String): String {
        return """<!DOCTYPE html>
<html lang="pt-BR"><head><meta charset="utf-8"><title>$code $title</title></head>
<body style="font-family:system-ui,sans-serif;padding:32px;color:#202124">
<h2>$code — $title</h2>
<p>Caminho solicitado: <code>$path</code></p>
</body></html>"""
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }
}
