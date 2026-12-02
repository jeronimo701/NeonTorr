package neon.androidplayer

import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicReference

internal data class TorrentLoading(val phase:String,val loaded:Long=0,val target:Long=0,val speed:Long=0,val peers:Int=0,val seeds:Int=0){
    val percent:Int? get()=if(target>0)((loaded.coerceAtLeast(0).toDouble()/target)*100).toInt().coerceIn(0,100)else null
}

/** Metadata and preload are separate phases. Cancelling keeps the saved library entry. */
internal class TorrentPreparation(private val connection:Connection,private val hash:String){
    @Volatile private var cancelled=false
    @Volatile private var request:HttpURLConnection?=null
    private fun status()=JSONObject(jsonHttp(connection.host+"/torrents",JSONObject().put("action","get").put("hash",hash),connection.torr().headers(),2500))
    private fun info(s:JSONObject,phase:String,target:Long=0)=TorrentLoading(phase,s.optLong("preloaded_bytes"),s.optLong("preload_size",target),s.optDouble("download_speed").toLong(),s.optInt("active_peers"),s.optInt("connected_seeders"))
    suspend fun files(update:(TorrentLoading)->Unit):List<Sources.Entry>{
        val began=System.nanoTime()
        while(currentCoroutineContext().isActive&&!cancelled){
            val s=withContext(Dispatchers.IO){status()}
            update(info(s,"Получение метаданных и списка файлов"))
            val files=withContext(Dispatchers.IO){TorrentApi.files(connection,hash,s)}
            if(files.isNotEmpty())return files
            check((s.optJSONArray("file_stats")?.length()?:0)==0){"В раздаче нет поддерживаемых видео- или аудиофайлов"}
            check(s.optInt("stat")!=4){"Раздача закрыта сервером. Попробуй открыть её снова"}
            check((System.nanoTime()-began)/1_000_000_000<120){"Метаданные пока не получены. Проверь наличие пиров и доступ к трекерам; раздача остаётся в «Моих торрентах»"}
            delay(1000)
        }
        throw CancellationException()
    }
    suspend fun preload(file:Sources.Entry,update:(TorrentLoading)->Unit) {
        check(!cancelled)
        val settings=withContext(Dispatchers.IO){JSONObject(jsonHttp(connection.host+"/settings",JSONObject().put("action","get"),connection.torr().headers(),5000))}
        if(settings.optInt("PreloadCache",12)<=0){update(TorrentLoading("Предзагрузка отключена на выбранном TorrServer · открываем видео"));return}
        update(TorrentLoading("Предзагрузка выбранного файла"))
        val response=AtomicReference<Result<JSONObject>?>(null)
        Thread({response.set(runCatching{
            val url=connection.torr().stream(hash,file).replace("&play","&preload&stat")
            val http=URL(url).openConnection() as HttpURLConnection
            request=http
            try {
                if(cancelled)throw CancellationException()
                http.connectTimeout=4000;http.readTimeout=125000;connection.torr().headers().forEach(http::setRequestProperty)
                check(http.responseCode in 200..299){"Не удалось начать предзагрузку: HTTP ${http.responseCode}"}
                JSONObject(http.inputStream.use{Sources.readText(it,1024*1024)})
            }finally{http.disconnect();request=null}
        })},"NeonTorr-preload-request").apply{isDaemon=true;start()}
        val began=System.nanoTime()
        try {
            while(response.get()==null){
                currentCoroutineContext().ensureActive()
                val s=withContext(Dispatchers.IO){status()}
                val state=info(s,"Предзагрузка выбранного файла").let{if(file.size()>0&&it.target>file.size())it.copy(target=file.size())else it}
                update(if(state.percent==100)state.copy(phase="Завершение предзагрузки · проверка начала и конца файла")else state)
                check((System.nanoTime()-began)/1_000_000_000<120){"Буфер не заполнился за 2 минуты. Проверь сидов, соединение и размер предзагрузки"}
                delay(700)
            }
            val result=response.get()!!.getOrThrow()
            val received=maxOf(result.optLong("preloaded_bytes"),result.optLong("loaded_size"))
            check(received>0){"Не удалось получить данные для буфера. Проверь наличие сидов и соединение"}
            val required=if(file.size()>0)minOf(result.optLong("preload_size"),file.size())else result.optLong("preload_size")
            check(required<=0||received>=required-32768){"Предзагрузка завершилась раньше заполнения буфера. Проверь сидов и соединение или уменьши предзагрузку в настройках"}
            val final=info(result,"Буфер готов · открываем видео")
            update(final.copy(loaded=if(final.loaded>0)final.loaded else received,target=if(file.size()>0)minOf(final.target,file.size())else final.target))
        }catch(e:Exception){cancel();throw e}
    }
    fun cancel(){
        if(cancelled)return
        cancelled=true;val http=request
        Thread({
            runCatching{jsonHttp(connection.host+"/torrents",JSONObject().put("action","drop").put("hash",hash),connection.torr().headers(),2500)}
            runCatching{http?.disconnect()}
        },"NeonTorr-cancel-preload").start()
    }
}
