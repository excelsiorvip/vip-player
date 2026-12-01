package com.vipplayer.app.data

import java.io.BufferedReader

/** Single pass, streaming M3U / M3U8 (#EXTINF) parser. */
object M3uParser {
    private val attr = Regex("([a-zA-Z0-9\\-_]+)=\"([^\"]*)\"")

    fun parse(reader: BufferedReader): List<Channel> {
        val out = ArrayList<Channel>(4096)
        var name: String? = null
        var logo = ""
        var group = ""
        var extGrp = ""
        while (true) {
            val line = (reader.readLine() ?: break).trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTINF")) {
                logo = ""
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
                    out.add(Channel(current, line, logo, g.ifEmpty { "Uncategorized" }))
                    name = null
                } else {
                    out.add(Channel(line.substringAfterLast('/'), line, "", "Uncategorized"))
                }
            }
        }
        return out
    }
}
