package org.draken.usanami.player.du

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.draken.usanami.player.du.DuPlaylistCrypto.Base64Url
import tsuki.model.MediaSource
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private data class DuSegment(
	val localIndex: Int,
	val keyUri: String,
	val cipherParam: String,
	val sequenceIndex: Int,
	val videoId: String,
	val byteRangeLength: Long,
	val byteRangeOffset: Long,
)

private data class DuParsedPlaylist(
	val segments: List<DuSegment>,
	val localPlaylist: String,
)

internal class DuHlsProxyServer(
	private val client: OkHttpClient,
	private val origin: String,
	private val embedUrl: String,
	private val page: DuPageData,
	private val key64: String,
	finalPlaylist: String,
	private val source: MediaSource,
) : Closeable {

	private val segments: List<DuSegment>
	private val localPlaylist: ByteArray

	private val serverSocket = ServerSocket()
	private val executor = Executors.newFixedThreadPool(4) { runnable ->
		Thread(runnable, "du-hls-proxy").apply { isDaemon = true }
	}
	private val random = SecureRandom()
	private val closed = AtomicBoolean(false)

	private val keyLock = Any()
	private val keyCache = HashMap<String, ByteArray>()

	private val segmentLock = Any()
	private val segmentCache = object : LinkedHashMap<Int, ByteArray>(8, 0.75f, true) {
		override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ByteArray>?): Boolean =
			size > MAX_CACHED_SEGMENTS
	}

	init {
		val parsed = parsePlaylist(finalPlaylist, origin)
		segments = parsed.segments
		localPlaylist = parsed.localPlaylist.toByteArray(Charsets.UTF_8)
	}

	fun start(): String {
		serverSocket.reuseAddress = true
		serverSocket.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0))
		val port = serverSocket.localPort
		Thread({ acceptLoop() }, "du-hls-accept").apply {
			isDaemon = true
			start()
		}
		return "http://127.0.0.1:$port/playlist.m3u8"
	}

	override fun close() {
		if (!closed.compareAndSet(false, true)) return
		runCatching { serverSocket.close() }
		runCatching { executor.shutdownNow() }
	}

	private fun acceptLoop() {
		while (!closed.get()) {
			val socket = try {
				serverSocket.accept()
			} catch (e: IOException) {
				if (closed.get()) break else continue
			}
			if (closed.get()) {
				runCatching { socket.close() }
				break
			}
			try {
				executor.execute { handleConnection(socket) }
			} catch (_: Exception) {
				runCatching { socket.close() }
			}
		}
	}

	private fun handleConnection(socket: Socket) {
		try {
			socket.soTimeout = 15_000
			socket.use { s ->
				val input = BufferedInputStream(s.getInputStream())
				val output = BufferedOutputStream(s.getOutputStream())
				val requestLine = readLine(input) ?: return
				val parts = requestLine.split(' ')
				if (parts.size < 2) {
					sendError(output, 400, "Bad Request")
					return
				}
				val method = parts[0].uppercase()
				val target = parts[1]
				val headers = HashMap<String, String>()
				while (true) {
					val line = readLine(input) ?: break
					if (line.isEmpty()) break
					val colon = line.indexOf(':')
					if (colon > 0) {
						headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
					}
				}
				if (method != "GET" && method != "HEAD") {
					sendError(output, 405, "Method Not Allowed")
					return
				}
				val path = target.substringBefore('?')
				val range = headers["range"]
				when {
					path == "/playlist.m3u8" -> serveBytes(
						output,
						method,
						localPlaylist,
						"application/vnd.apple.mpegurl",
						range,
					)

					path.startsWith("/seg/") && path.endsWith(".ts") -> {
						val index = path.removePrefix("/seg/").removeSuffix(".ts").toIntOrNull()
						if (index == null || index !in segments.indices) {
							sendError(output, 404, "Not Found")
							return
						}
						val data = try {
							getSegmentDecrypted(index)
						} catch (e: Exception) {
							sendError(output, 502, "Bad Gateway")
							return
						}
						serveBytes(output, method, data, "video/mp2t", range)
					}

					else -> sendError(output, 404, "Not Found")
				}
			}
		} catch (_: Exception) {
			runCatching { socket.close() }
		}
	}

	private fun serveBytes(
		output: OutputStream,
		method: String,
		data: ByteArray,
		contentType: String,
		rangeHeader: String?,
	) {
		var start = 0
		var end = data.size - 1
		var partial = false
		if (!rangeHeader.isNullOrBlank()) {
			val match = RANGE_REGEX.find(rangeHeader)
			if (match != null) {
				val fromText = match.groupValues[1]
				val toText = match.groupValues[2]
				if (fromText.isEmpty()) {
					val suffix = toText.toIntOrNull()
					if (suffix == null || suffix <= 0) {
						sendRangeNotSatisfiable(output, data.size)
						return
					}
					start = maxOf(0, data.size - suffix)
					end = data.size - 1
					partial = true
				} else {
					val from = fromText.toIntOrNull()
					if (from == null || from < 0 || from >= data.size) {
						sendRangeNotSatisfiable(output, data.size)
						return
					}
					val to = toText.toIntOrNull()
					start = from
					end = if (to != null && to in from..end) to else end
					partial = true
				}
			}
		}
		val length = if (end >= start) end - start + 1 else 0
		val status = if (partial) "206 Partial Content" else "200 OK"
		val header = StringBuilder()
			.append("HTTP/1.1 ").append(status).append("\r\n")
			.append("Content-Type: ").append(contentType).append("\r\n")
			.append("Content-Length: ").append(length).append("\r\n")
			.append("Accept-Ranges: bytes\r\n")
			.append("Cache-Control: no-store\r\n")
		if (partial) {
			header.append("Content-Range: bytes ")
				.append(start).append('-').append(end).append('/').append(data.size).append("\r\n")
		}
		header.append("Connection: close\r\n\r\n")
		output.write(header.toString().toByteArray(Charsets.US_ASCII))
		if (method != "HEAD" && length > 0) {
			output.write(data, start, length)
		}
		output.flush()
	}

	private fun sendRangeNotSatisfiable(output: OutputStream, size: Int) {
		val header = "HTTP/1.1 416 Range Not Satisfiable\r\n" +
			"Content-Range: bytes */$size\r\n" +
			"Content-Length: 0\r\n" +
			"Connection: close\r\n\r\n"
		output.write(header.toByteArray(Charsets.US_ASCII))
		output.flush()
	}

	private fun sendError(output: OutputStream, code: Int, message: String) {
		val header = "HTTP/1.1 $code $message\r\n" +
			"Content-Length: 0\r\n" +
			"Connection: close\r\n\r\n"
		output.write(header.toByteArray(Charsets.US_ASCII))
		output.flush()
	}

	private fun readLine(input: InputStream): String? {
		val buffer = ByteArrayOutputStream(128)
		while (true) {
			val byte = input.read()
			if (byte == -1) {
				if (buffer.size() == 0) return null
				return buffer.toString("UTF-8").trimEnd('\r')
			}
			if (byte == '\n'.code) {
				return buffer.toString("UTF-8").trimEnd('\r')
			}
			buffer.write(byte)
			if (buffer.size() > 16 * 1024) return null
		}
	}

	private fun getKey(keyUri: String): ByteArray {
		synchronized(keyLock) {
			keyCache[keyUri]?.let { return it }
			val segId = DuHttp.keyIdFromUri(keyUri)
			val nonce = ByteArray(16).also { random.nextBytes(it) }
			val timeSeconds = System.currentTimeMillis() / 1000L
			val proof = DuPlaylistCrypto.buildSegmentKeyProof(page.kw, segId, timeSeconds, nonce)
			val request = DuHttp.apiRequest(keyUri, embedUrl, page.userAgent)
				.header("X-Seg-Proof", proof)
				.tag(MediaSource::class.java, source)
				.build()
			client.newCall(request).execute().use { response ->
				if (!response.isSuccessful) {
					throw IOException("DU segment key HTTP ${response.code}")
				}
				val body = response.body.bytes()
				val key = DuPlaylistCrypto.unmaskSegmentKey(page.kw, segId, timeSeconds, nonce, body)
				keyCache[keyUri] = key
				return key
			}
		}
	}

	private fun getSegmentDecrypted(localIndex: Int): ByteArray {
		synchronized(segmentLock) {
			segmentCache[localIndex]?.let { return it }
		}
		val segment = segments.getOrNull(localIndex)
			?: throw IOException("Invalid DU segment index $localIndex")
		val key = getKey(segment.keyUri)
		val lh3Url = DuPlaylistCrypto.decryptSegmentUrl(
			segment.cipherParam,
			segment.sequenceIndex,
			segment.videoId,
			key64,
		)
		val range = if (segment.byteRangeLength > 0) {
			"bytes=${segment.byteRangeOffset}-${segment.byteRangeOffset + segment.byteRangeLength - 1}"
		} else {
			null
		}
		val encrypted = client.newCall(
			DuHttp.crossOriginRequest(lh3Url, origin, page.userAgent, range).build(),
		).execute().use { response ->
			if (!response.isSuccessful) {
				throw IOException("DU segment HTTP ${response.code}")
			}
			val bytes = response.body.bytes()
			if (segment.byteRangeLength > 0 && bytes.size.toLong() != segment.byteRangeLength) {
				val start = segment.byteRangeOffset
				val endExclusive = start + segment.byteRangeLength
				if (start >= 0 && endExclusive <= bytes.size.toLong()) {
					bytes.copyOfRange(start.toInt(), endExclusive.toInt())
				} else {
					throw IOException("DU segment range size ${bytes.size} != ${segment.byteRangeLength}")
				}
			} else {
				bytes
			}
		}
		val decrypted = DuPlaylistCrypto.decryptSegment(key, segment.sequenceIndex, encrypted)
		synchronized(segmentLock) {
			segmentCache[localIndex] = decrypted
		}
		return decrypted
	}

	private fun parsePlaylist(playlist: String, origin: String): DuParsedPlaylist {
		val lines = playlist.split('\n').map { it.trimEnd('\r') }
		val segments = ArrayList<DuSegment>()
		val localLines = ArrayList<String>()
		var currentKeyUri: String? = null
		var pendingRange: Pair<Long, Long>? = null
		var lastRangeEnd = 0L
		for (line in lines) {
			if (line.isEmpty()) continue
			if (line.startsWith("#")) {
				when {
					line.startsWith("#EXT-X-KEY") -> {
						val uri = KEY_URI_REGEX.find(line)?.groupValues?.getOrNull(1)
						if (!uri.isNullOrBlank()) {
							currentKeyUri = if (uri.startsWith("/")) origin + uri else uri
						}
					}

					line.startsWith("#EXT-X-BYTERANGE") -> {
						val rangeText = line.substringAfter("#EXT-X-BYTERANGE:").trim()
						val parts = rangeText.split('@')
						val length = parts.getOrNull(0)?.toLongOrNull()
						if (length != null && length > 0) {
							val offset = parts.getOrNull(1)?.toLongOrNull() ?: lastRangeEnd
							pendingRange = length to offset
							lastRangeEnd = offset + length
						}
					}

					else -> localLines.add(line)
				}
				continue
			}
			val keyUri = currentKeyUri
				?: throw IOException("DU playlist segment without key")
			val url = line.toHttpUrlOrNull()
				?: throw IOException("Invalid DU segment URL")
			val videoId = SEGMENT_PATH_REGEX.find(url.encodedPath)?.groupValues?.getOrNull(1)
				?: throw IOException("Invalid DU segment path")
			val cipherParam = url.queryParameter("e")
				?: throw IOException("DU segment missing e parameter")
			val localIndex = segments.size
			val sequenceIndex = url.queryParameter("i")?.toIntOrNull() ?: localIndex
			val range = pendingRange
			pendingRange = null
			val length = range?.first ?: 0L
			val offset = range?.second ?: 0L
			segments.add(
				DuSegment(
					localIndex = localIndex,
					keyUri = keyUri,
					cipherParam = cipherParam,
					sequenceIndex = sequenceIndex,
					videoId = videoId,
					byteRangeLength = length,
					byteRangeOffset = offset,
				),
			)
			localLines.add("/seg/$localIndex.ts")
		}
		if (segments.isEmpty()) throw IOException("DU playlist has no segments")
		return DuParsedPlaylist(segments, localLines.joinToString("\n") + "\n")
	}

	private companion object {
		const val MAX_CACHED_SEGMENTS = 4
		val RANGE_REGEX = Regex("bytes=(\\d*)-(\\d*)")
		val KEY_URI_REGEX = Regex("URI=\"([^\"]+)\"")
		val SEGMENT_PATH_REGEX = Regex("^/hls/([0-9a-fA-F]+)\\.ts$")
	}
}
