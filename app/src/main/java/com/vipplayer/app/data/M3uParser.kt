package com.vipplayer.app.data

import java.io.BufferedReader

/** Single pass, streaming M3U / M3U8 (#EXTINF) parser. */
object M3uParser {
    private val attr = Regex("([a-zA-Z0-9\\-_]+)=\"([^\"]*)\"")

    /** [onGuideUrl] gets the TV guide link from the "#EXTM3U url-tvg=..." header, when there is one. */
    fun parse(reader: BufferedReader, onGuideUrl: (String) -> Unit = {}): List<Channel> {
        val out = ArrayList<Channel>(4096)
        var name: String? = null
        var logo = ""
        var group = ""
        var extGrp = ""
        var epgId = ""
        var radio = false
        while (true) {
            val line = (reader.readLine() ?: break).trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTM3U")) {
                for (m in attr.findAll(line)) {
                    val k = m.groupValues[1].lowercase()
                    if (k == "url-tvg" || k == "x-tvg-url") {
                        // Several links may be given, separated by commas: the first one is used.
                        val u = m.groupValues[2].split(',').map { it.trim() }.firstOrNull { it.startsWith("http") }
                        if (u != null) {
                            onGuideUrl(u)
                            break
                        }
                    }
                }
                continue
            }
            if (line.startsWith("#EXTINF")) {
                logo = ""
                epgId = ""
                radio = false
                group = ""
                extGrp = ""
                var inQuote = false
                var comma = -1
                for (i in line.indices) {
                    val c = line[i]
                    if (c == '"') inQuote = !inQuote
                    if (c == ',' && !inQuote) {
                        comma = i
                        break
                    }
                }
                val head = if (comma == -1) line else line.substring(0, comma)
                var n = if (comma == -1) "" else line.substring(comma + 1).trim()
                var tvgName = ""
                for (m in attr.findAll(head)) {
                    when (m.groupValues[1].lowercase()) {
                        "tvg-logo" -> logo = m.groupValues[2]
                        "group-title" -> group = m.groupValues[2]
                        "tvg-name" -> tvgName = m.groupValues[2]
                        "tvg-id" -> epgId = m.groupValues[2].trim()
                        "radio" -> radio = m.groupValues[2].equals("true", ignoreCase = true) || m.groupValues[2] == "1"
                    }
                }
                if (n.isEmpty()) n = tvgName.ifEmpty { "Channel" }
                name = n
            } else if (line.startsWith("#EXTGRP:")) {
                extGrp = line.substring(8).trim()
            } else if (line.startsWith("#")) {
                continue
            } else {
                val current = name
                if (current != null) {
                    val g = if (group.isNotEmpty()) group else extGrp
                    out.add(Channel(current, line, logo, g.ifEmpty { "Uncategorized" }, epgId, radio = radio))
                    name = null
                } else {
                    out.add(Channel(line.substringAfterLast('/'), line, "", "Uncategorized"))
                }
            }
        }
        return out
    }
}
