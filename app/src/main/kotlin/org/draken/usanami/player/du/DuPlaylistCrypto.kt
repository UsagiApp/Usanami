package org.draken.usanami.player.du

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-Kotlin implementation of the stream.googleapiscdn.com (DU) playlist,
 * segment URL and key unmasking crypto. Kept free of Android APIs so it can be
 * exercised by plain JVM unit tests.
 */
internal object DuPlaylistCrypto {

	data class Envelope(
		val cn: String,
		val sk: String,
		val ts: String,
		val uid: String,
	)

	fun parseEnvelope(headerValue: String): Envelope {
		val decoded = String(Base64Url.decode(headerValue), Charsets.UTF_8)
		val start = decoded.indexOf('{')
		val end = decoded.lastIndexOf('}')
		require(start >= 0 && end > start) { "Invalid DU playlist envelope" }
		val json = JSONObject(decoded.substring(start, end + 1))
		return Envelope(
			cn = json.get("cn").toString(),
			sk = json.get("sk").toString(),
			ts = json.get("ts").toString(),
			uid = json.get("uid").toString(),
		)
	}

	fun decryptPlaylist(rawPlaylist: String, envelope: Envelope, origin: String): String {
		val lines = rawPlaylist.split('\n')
		val tokens = ArrayList<String>()
		val headerLines = ArrayList<String>()
		for (line in lines) {
			if (line.startsWith("#") || line.trim().isEmpty()) {
				if (!line.startsWith("#EXTINF:") &&
					!line.startsWith("#EXT-X-ENDLIST") &&
					!line.startsWith("#EXT-X-KEY")
				) {
					headerLines.add(line)
				}
			} else {
				TOKEN_REGEX.find(line)?.groupValues?.getOrNull(1)?.let { tokens.add(it) }
			}
		}
		val shuffled = a9(tokens.joinToString(""), envelope.sk)
		val cipherText = Base64Url.decode(shuffled)
		val cnBytes = Base64Url.decode(envelope.cn)
		require(cnBytes.size >= 12) { "Invalid DU envelope key" }
		val key = hmacSha256(
			cnBytes,
			"${envelope.uid}:${envelope.ts}:${envelope.sk}:0".toByteArray(Charsets.UTF_8),
		)
		val decrypted = aesGcmDecrypt(key, cnBytes.copyOfRange(0, 12), cipherText)
		val unmasked = unmask(decrypted, envelope.sk, envelope.ts)
		val plaintext = String(unmasked, Charsets.UTF_8)
		val header = headerLines.joinToString("\n")
		val body = plaintext.split('\n').joinToString("\n") { line ->
			when {
				line.startsWith("#") || line.trim().isEmpty() -> line
				line.startsWith("/") -> origin + line
				else -> line
			}
		}
		return header + "\n" + body
	}

	fun a9(input: String, sk: String): String {
		val chars = input.toCharArray()
		val n = chars.size
		if (n <= 1) return input
		val targets = IntArray(n)
		var v = parseHexPrefix(sk)
		for (l in n - 1 downTo 1) {
			v = nextA8(v)
			targets[l] = (v % (l + 1)).toInt()
		}
		for (l in 1 until n) {
			val j = targets[l]
			val tmp = chars[l]
			chars[l] = chars[j]
			chars[j] = tmp
		}
		return String(chars)
	}

	fun unmask(plain: ByteArray, sk: String, ts: String): ByteArray {
		val n = plain.size
		if (n == 0) return plain.copyOf()
		var x = fnv1a32("$sk|$ts").let { if (it == 0L) 1L else it }
		fun next(): Long {
			x = (x xor ((x shl 13) and 0xffffffffL)) and 0xffffffffL
			x = (x xor (x ushr 17)) and 0xffffffffL
			x = (x xor ((x shl 5) and 0xffffffffL)) and 0xffffffffL
			return x
		}
		val perm = IntArray(n) { it }
		for (r in n - 1 downTo 1) {
			val sw = (next() % (r + 1).toLong()).toInt()
			val tmp = perm[r]
			perm[r] = perm[sw]
			perm[sw] = tmp
		}
		val out = ByteArray(n)
		var ks = 0L
		for (m in 0 until n) {
			if ((m and 3) == 0) ks = next()
			val keyByte = ((ks ushr (8 * (m and 3))) and 0xffL).toInt()
			out[perm[m]] = (plain[m].toInt() xor keyByte).toByte()
		}
		return out
	}

	fun key64FromToken(token: String): String {
		val parts = token.split('.')
		require(parts.size >= 2) { "Invalid DU token" }
		val payload = String(Base64Url.decode(parts[1]), Charsets.UTF_8)
		val jti = JSONObject(payload).getString("jti")
		val builder = StringBuilder(jti.length / 2 + 1)
		var i = 1
		while (i < jti.length) {
			builder.append(jti[i])
			i += 2
		}
		require(builder.isNotEmpty()) { "Invalid DU token jti" }
		return builder.toString()
	}

	fun decryptSegmentUrl(cipherParam: String, segmentIndex: Int, videoId: String, key64: String): String {
		val key = hmacSha256(
			key64.toByteArray(Charsets.UTF_8),
			"url-cipher|$videoId".toByteArray(Charsets.UTF_8),
		)
		val counter = ByteArray(16)
		counter[12] = ((segmentIndex ushr 24) and 0xff).toByte()
		counter[13] = ((segmentIndex ushr 16) and 0xff).toByte()
		counter[14] = ((segmentIndex ushr 8) and 0xff).toByte()
		counter[15] = (segmentIndex and 0xff).toByte()
		val plain = aesCtrDecrypt(key, counter, Base64Url.decode(cipherParam))
		val url = String(plain, Charsets.UTF_8)
		require(url.startsWith("http://") || url.startsWith("https://")) {
			"Invalid DU segment URL"
		}
		return url
	}

	fun buildSegmentKeyProof(kw: String, segId: String, timeSeconds: Long, nonce: ByteArray): String {
		val time36 = java.lang.Long.toString(timeSeconds, 36)
		val nonceB64 = Base64Url.encode(nonce)
		val key = kw.toByteArray(Charsets.UTF_8)
		val tagInput = "kwh2|$segId|$time36|$nonceB64".toByteArray(Charsets.UTF_8)
		val tag = hmacSha256(key, tagInput).copyOfRange(0, 12)
		return "2.$time36.$nonceB64.${Base64Url.encode(tag)}"
	}

	fun unmaskSegmentKey(kw: String, segId: String, timeSeconds: Long, nonce: ByteArray, response: ByteArray): ByteArray {
		require(response.size >= 17) { "Invalid DU segment key response" }
		require(response[0].toInt() == 0x02) { "Invalid DU segment key marker" }
		val time36 = java.lang.Long.toString(timeSeconds, 36)
		val nonceB64 = Base64Url.encode(nonce)
		val maskInput = "kwm2|$segId|$time36|$nonceB64".toByteArray(Charsets.UTF_8)
		val mask = hmacSha256(kw.toByteArray(Charsets.UTF_8), maskInput)
		val key = ByteArray(16)
		for (i in 0 until 16) {
			key[i] = (response[1 + i].toInt() xor mask[i].toInt()).toByte()
		}
		return key
	}

	fun decryptSegment(key: ByteArray, segmentIndex: Int, data: ByteArray): ByteArray {
		require(key.size == 16) { "Invalid DU segment key length ${key.size}" }
		val iv = ByteArray(16)
		iv[12] = ((segmentIndex ushr 24) and 0xff).toByte()
		iv[13] = ((segmentIndex ushr 16) and 0xff).toByte()
		iv[14] = ((segmentIndex ushr 8) and 0xff).toByte()
		iv[15] = (segmentIndex and 0xff).toByte()
		val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
		cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
		return cipher.doFinal(data)
	}

	fun hmacSha256(key: ByteArray, message: ByteArray): ByteArray {
		val mac = Mac.getInstance("HmacSHA256")
		mac.init(SecretKeySpec(key, "HmacSHA256"))
		return mac.doFinal(message)
	}

	fun aesGcmDecrypt(key: ByteArray, iv: ByteArray, cipherText: ByteArray): ByteArray {
		val cipher = Cipher.getInstance("AES/GCM/NoPadding")
		cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
		return cipher.doFinal(cipherText)
	}

	fun aesCtrDecrypt(key: ByteArray, counter: ByteArray, cipherText: ByteArray): ByteArray {
		val cipher = Cipher.getInstance("AES/CTR/NoPadding")
		cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(counter))
		return cipher.doFinal(cipherText)
	}

	private fun nextA8(value: Long): Long = (value * 1664525L + 1013904223L) and 0xffffffffL

	private fun parseHexPrefix(sk: String): Long {
		var value = 0L
		var digits = 0
		for (ch in sk.take(8)) {
			val digit = Character.digit(ch, 16)
			if (digit < 0) break
			value = value * 16L + digit
			digits++
		}
		return if (digits == 0) 0L else value and 0xffffffffL
	}

	private fun fnv1a32(text: String): Long {
		var hash = 0x811c9dc5L
		for (byte in text.toByteArray(Charsets.UTF_8)) {
			hash = hash xor (byte.toLong() and 0xffL)
			hash = (hash * 16777619L) and 0xffffffffL
		}
		return hash
	}

	object Base64Url {
		private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
		private val DECODE = IntArray(128) { -1 }.also { table ->
			for (i in ALPHABET.indices) table[ALPHABET[i].code] = i
			table['+'.code] = 62
			table['/'.code] = 63
		}

		fun decode(input: String): ByteArray {
			val out = ByteArrayOutputStream(input.length * 3 / 4 + 3)
			var buffer = 0
			var bits = 0
			for (ch in input) {
				if (ch == '=' || ch.isWhitespace()) continue
				val value = if (ch.code < 128) DECODE[ch.code] else -1
				require(value >= 0) { "Invalid base64url character" }
				buffer = (buffer shl 6) or value
				bits += 6
				if (bits >= 8) {
					bits -= 8
					out.write((buffer ushr bits) and 0xff)
				}
			}
			return out.toByteArray()
		}

		fun encode(bytes: ByteArray, padding: Boolean = false): String {
			val out = StringBuilder((bytes.size * 4 + 2) / 3)
			var i = 0
			while (i < bytes.size) {
				val b0 = bytes[i++].toInt() and 0xff
				val has1 = i < bytes.size
				val b1 = if (has1) bytes[i++].toInt() and 0xff else 0
				val has2 = i < bytes.size
				val b2 = if (has2) bytes[i++].toInt() and 0xff else 0
				out.append(ALPHABET[b0 ushr 2])
				out.append(ALPHABET[((b0 and 3) shl 4) or (b1 ushr 4)])
				if (has1) {
					out.append(ALPHABET[((b1 and 15) shl 2) or (b2 ushr 6)])
				} else if (padding) {
					out.append('=')
				}
				if (has2) {
					out.append(ALPHABET[b2 and 63])
				} else if (padding) {
					out.append('=')
				}
			}
			return out.toString()
		}
	}

	private val TOKEN_REGEX = Regex("[?&]_t=([^&\\s]+)")
}
