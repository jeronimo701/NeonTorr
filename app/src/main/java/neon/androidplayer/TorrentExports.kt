package neon.androidplayer

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

class TorrentMetadataProvider:FileProvider(){
    override fun getType(uri:Uri)="application/x-bittorrent"
}

/** Original references and metadata only: never pass TorrServer stream URLs or its credentials. */
internal object TorrentExports {
    private const val LIMIT=8*1024*1024
    private fun key(hash:String):String {require(hash.matches(Regex("[a-fA-F0-9]{40}")));return hash.lowercase()}
    private fun file(c:Context,hash:String)=File(File(c.filesDir,"torrent-export").apply{mkdirs()},key(hash)+".torrent")
    fun remember(c:Context,hash:String,link:String){key(hash);c.getSharedPreferences("torrent-exports",0).edit().putString(hash.lowercase(),link).apply()}
    fun save(c:Context,hash:String,bytes:ByteArray){require(bytes.size in 2..LIMIT&&bytes.first()=='d'.code.toByte()&&bytes.last()=='e'.code.toByte()){"Получен некорректный torrent-файл"};file(c,hash).writeBytes(bytes)}
    fun reference(c:Context,row:JSONObject):String {
        val hash=key(row.getString("hash"));val saved=file(c,hash)
        if(saved.isFile)return savedUri(c,saved).toString()
        return c.getSharedPreferences("torrent-exports",0).getString(hash,null)
            ?:row.optString("magnet").takeIf{it.startsWith("magnet:?")}
            ?:"magnet:?xt=urn:btih:$hash&dn=${Uri.encode(row.optString("title"))}"
    }
    private fun savedUri(c:Context,file:File)=FileProvider.getUriForFile(c,c.packageName+".torrents",file)
    /** HTTP links become a real .torrent, so the chooser lists torrent clients rather than browsers. */
    fun prepare(c:Context,reference:String):Uri {
        var current=reference.trim()
        repeat(6){
            val uri=Uri.parse(current)
            if(uri.scheme=="magnet"){require(current.startsWith("magnet:?")&&current.substringAfter('?').split('&').any{it.startsWith("xt=")}){"Некорректная magnet-ссылка"};return uri}
            if(uri.scheme=="content"){require(uri.authority==c.packageName+".torrents");return uri}
            require(uri.scheme in listOf("https","http")&&!uri.host.isNullOrBlank()){"Нужна magnet-ссылка или torrent-файл"}
            val http=URL(current).openConnection() as HttpURLConnection
            try {
                http.instanceFollowRedirects=false;http.connectTimeout=6000;http.readTimeout=15000
                val status=http.responseCode
                if(status in listOf(301,302,303,307,308)){
                    val next=http.getHeaderField("Location")?:error("Переадресация без адреса")
                    current=if(next.startsWith("magnet:"))next else URL(URL(current),next).toString()
                }else{
                    check(status in 200..299){"Не удалось получить torrent-файл: HTTP $status"}
                    require(http.contentLengthLong<=LIMIT){"Torrent-файл больше 8 МБ"}
                    val bytes=http.inputStream.use{input->val out=java.io.ByteArrayOutputStream();val buf=ByteArray(8192);while(true){val n=input.read(buf);if(n<0)break;require(out.size()+n<=LIMIT){"Torrent-файл больше 8 МБ"};out.write(buf,0,n)};out.toByteArray()}
                    require(bytes.size>=2&&bytes.first()=='d'.code.toByte()&&bytes.last()=='e'.code.toByte()){"Ссылка вернула страницу сайта вместо torrent-файла"}
                    val target=File(File(c.filesDir,"torrent-export").apply{mkdirs()},java.util.UUID.randomUUID().toString()+".torrent")
                    target.writeBytes(bytes);return savedUri(c,target)
                }
            }finally{http.disconnect()}
        }
        error("Слишком много переадресаций torrent-ссылки")
    }
}
