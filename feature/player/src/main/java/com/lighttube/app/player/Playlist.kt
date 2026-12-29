package com.lighttube.app.player

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

class Playlist(context: Context) {
    data class Track(val uri: Uri, val title: String, val downloadId: Long = -1)

    private val storage = context.getSharedPreferences("playlist", Context.MODE_PRIVATE)

    fun tracks(): List<Track> {
        val array = JSONArray(storage.getString("tracks", "[]") ?: "[]")
        return List(array.length()) {
            val entry = array.getJSONObject(it)
            Track(Uri.parse(entry.getString("uri")), entry.getString("title"), entry.getLong("download"))
        }
    }

    fun add(track: Track): Boolean {
        val current = tracks()
        if (current.any { it.uri == track.uri }) return false
        save(current + track)
        return true
    }

    fun save(tracks: List<Track>) {
        val entries = JSONArray()
        tracks.forEach {
            entries.put(JSONObject().put("uri", it.uri.toString()).put("title", it.title).put("download", it.downloadId))
        }
        storage.edit().putString("tracks", entries.toString()).apply()
    }
}
