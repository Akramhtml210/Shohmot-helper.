package com.chesshelper.overlay

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object ChessAnalyzer {

    private val GLYPHS = mapOf(
        'K' to "♔", 'Q' to "♕", 'R' to "♖", 'B' to "♗", 'N' to "♘", 'P' to "♙",
        'k' to "♚", 'q' to "♛", 'r' to "♜", 'b' to "♝", 'n' to "♞", 'p' to "♟"
    )

    fun analyze(jpegBytes: ByteArray, apiKey: String): String {
        val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val prompt = """
            Read this cropped 2D chess board screenshot. Return ONLY JSON:
            {"rows":["........","........","........","........","........","........","........","........"],"bottom":"white"}
            rows[0]=top, rows[7]=bottom. White=PNBRQK, Black=pnbrqk, empty=.
        """.trimIndent()

        val payload = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().apply {
                put("parts", JSONArray()
                    .put(JSONObject().put("text", prompt))
                    .put(JSONObject().put("inline_data", JSONObject()
                        .put("mime_type", "image/jpeg")
                        .put("data", b64)))
                )
            }))
            put("generationConfig", JSONObject()
                .put("temperature", 0)
                .put("responseMimeType", "application/json")
            )
        }

        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("x-goog-api-key", apiKey)
            doOutput = true
            connectTimeout = 20000
            readTimeout = 30000
        }
        conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        val respText = conn.inputStream.bufferedReader().readText()
        val rawJson = JSONObject(respText)
            .getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts").getJSONObject(0)
            .getString("text")

        val boardObj = JSONObject(rawJson.substring(rawJson.indexOf('{'), rawJson.lastIndexOf('}') + 1))
        val rowsArr = boardObj.getJSONArray("rows")
        val rows = List(8) { i -> rowsArr.getString(i).trim() }
        val bottom = boardObj.optString("bottom", "white").lowercase()

        val fen = rowsToFen(rows, bottom)
        val uci = queryStockfish(fen)
        if (uci.length < 4) return "Ёфт нашуд"

        val fromSq = uci.substring(0, 2).uppercase()
        val toSq = uci.substring(2, 4).uppercase()
        val glyph = findPieceGlyph(rows, bottom, uci.substring(0, 2))
        return "$glyph $fromSq→$toSq"
    }

    private fun rowsToFen(rows: List<String>, bottom: String): String {
        val board = if (bottom == "white") rows else rows.reversed().map { it.reversed() }
        val fenRows = board.map { row ->
            val sb = StringBuilder()
            var empty = 0
            for (ch in row) {
                if (ch == '.') empty++ else {
                    if (empty > 0) { sb.append(empty); empty = 0 }
                    sb.append(ch)
                }
            }
            if (empty > 0) sb.append(empty)
            sb.toString()
        }
        val side = if (bottom == "white") "w" else "b"
        return "${fenRows.joinToString("/")} $side - - 0 1"
    }

    private fun findPieceGlyph(rows: List<String>, bottom: String, sq: String): String {
        val board = if (bottom == "white") rows else rows.reversed().map { it.reversed() }
        val col = sq[0] - 'a'
        val row = 8 - (sq[1] - '0')
        if (row in 0..7 && col in 0..7) {
            val ch = board[row][col]
            return GLYPHS[ch] ?: "♟"
        }
        return "♟"
    }

    private fun queryStockfish(fen: String): String {
        val q = URLEncoder.encode(fen, "UTF-8")
        val url = URL("https://stockfish.online/api/s/v2.php?fen=$q&depth=14")
        val txt = url.openStream().bufferedReader().readText()
        val bm = JSONObject(txt).optString("bestmove", "")
        val match = Regex("bestmove\\s+([a-h][1-8][a-h][1-8][qrbn]?)").find(bm)
        return match?.groupValues?.get(1) ?: ""
    }
}
