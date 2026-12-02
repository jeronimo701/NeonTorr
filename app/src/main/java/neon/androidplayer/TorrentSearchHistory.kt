package neon.androidplayer

import android.content.Context
import org.json.JSONArray
import java.util.Locale

/** Local recent search queries; stores the normalized query, not tracking parameters from catalog URLs. */
internal class TorrentSearchHistory(context:Context){
    private val prefs=context.getSharedPreferences("torrent-search-history",Context.MODE_PRIVATE)
    fun queries():List<String> = runCatching{
        val array=JSONArray(prefs.getString("queries","[]"))
        (0 until array.length()).mapNotNull{array.optString(it).trim().takeIf{value->value.isNotEmpty()}}
            .distinctBy{it.lowercase(Locale.ROOT)}.take(50)
    }.getOrDefault(emptyList())
    fun remember(query:String){val value=query.trim();if(value.isEmpty())return;save((listOf(value)+queries().filterNot{it.equals(value,true)}).take(50))}
    fun remove(query:String){save(queries().filterNot{it.equals(query,true)})}
    fun clear(){prefs.edit().remove("queries").apply()}
    private fun save(values:List<String>){prefs.edit().putString("queries",JSONArray(values).toString()).apply()}
}
