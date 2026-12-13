package com.example.littlestar.data.storage

import android.content.res.AssetManager
import com.example.littlestar.domain.lake.*
import org.json.JSONArray
import org.json.JSONObject

fun readAtlas(assets: AssetManager): Atlas {
    val data = assets.open("lake/atlas.v1.json").bufferedReader().use { JSONObject(it.readText()) }
    require(data.getString("version") == "lake-1" && data.getInt("coreDays") == 12)
    fun JSONArray.pairs() = List(length()) { i -> getJSONArray(i).let { it.getInt(0) to it.getInt(1) } }
    val ripples = data.getJSONArray("ripplePoints").pairs()
    val links = data.getJSONArray("rippleEdges").pairs()
    require(ripples.size == 19 && links.size == 17)
    val colors = data.getJSONArray("yearColors")
    val items = data.getJSONArray("templates")
    return Atlas(List(items.length()) { i ->
        val t = items.getJSONObject(i)
        require(t.getInt("month") == i + 1)
        Template(t.getString("name"), (t.getJSONArray("points").pairs() + ripples).map {
            Point(it.first.toFloat(), it.second.toFloat())
        }, t.getJSONArray("edges").pairs() + links)
    }, List(colors.length()) { android.graphics.Color.parseColor(colors.getString(it)).toLong() })
}
