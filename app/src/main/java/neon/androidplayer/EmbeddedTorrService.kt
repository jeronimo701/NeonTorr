package neon.androidplayer

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.*
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Owns only the bundled child process. Never starts or terminates an external TorrServe. */
object EmbeddedTorr {
    private val externalReaders=java.util.concurrent.atomic.AtomicInteger()
    internal fun hasExternalReader()=externalReaders.get()>0
    fun retainExternal(remote:RemoteObject):RemoteObject {
        externalReaders.incrementAndGet()
        return object:RemoteObject {
            private val closed=java.util.concurrent.atomic.AtomicBoolean()
            override val size get()=remote.size
            override val name get()=remote.name
            override fun open(offset:Long)=remote.open(offset)
            override fun close(){if(closed.compareAndSet(false,true))try{remote.close()}finally{externalReaders.decrementAndGet()}}
        }
    }
    const val PORT = 8098
    @Volatile var status = "Остановлен"
        internal set
    @Volatile internal var terminating:java.lang.Process?=null
    private fun prefs(c:Context)=c.getSharedPreferences("embedded-torr",Context.MODE_PRIVATE)
    @Synchronized fun connection(c:Context):Connection {
        val p=prefs(c)
        val secret=p.getString("secret",null)?:UUID.randomUUID().toString().also{p.edit().putString("secret",it).commit()}
        return Connection("TorrServer","http://127.0.0.1:$PORT",PORT,user="neontorr",password=secret)
    }
    fun owns(c:Connection)=c.type=="TorrServer" && c.host.trimEnd('/')=="http://127.0.0.1:$PORT" && c.user=="neontorr"
    fun cacheMb(c:Context)=prefs(c).getInt("cacheMb",64).coerceIn(64,256)
    fun setCache(c:Context,mb:Int){prefs(c).edit().putInt("cacheMb",mb.coerceIn(64,256)).apply()}
    fun number(c:Context,key:String,fallback:Int)=prefs(c).getInt(key,fallback)
    fun number(c:Context,key:String,value:Int,save:Boolean){check(save);prefs(c).edit().putInt(key,value).apply()}
    fun enabled(c:Context,key:String,fallback:Boolean)=prefs(c).getBoolean(key,fallback)
    fun toggle(c:Context,key:String,fallback:Boolean){prefs(c).edit().putBoolean(key,!enabled(c,key,fallback)).apply()}
    fun configuration(c:Context,base:JSONObject)=base
        .put("CacheSize",cacheMb(c)*1024L*1024L).put("PreloadCache",number(c,"preload",12).coerceIn(5,50))
        .put("ReaderReadAHead",number(c,"readAhead",95).coerceIn(5,100))
        .put("ConnectionsLimit",number(c,"connections",40).coerceIn(10,200))
        .put("DownloadRateLimit",number(c,"downloadLimit",0).coerceAtLeast(0))
        .put("UploadRateLimit",number(c,"uploadLimit",0).coerceAtLeast(0))
        .put("TorrentDisconnectTimeout",number(c,"timeout",60).coerceIn(30,300))
        .put("DisableDHT",!enabled(c,"dht",true)).put("DisablePEX",!enabled(c,"pex",true))
        .put("EnableIPv6",enabled(c,"ipv6",false)).put("ForceEncrypt",enabled(c,"encrypt",false))
        .put("DisableUpload",!enabled(c,"upload",true))
        .put("UseDisk",false).put("EnableDLNA",false).put("EnableBonjour",false).put("DisableUPNP",true)
    fun start(c:Context){if(status!="Работает")status="Запускается";c.startForegroundService(Intent(c,EmbeddedTorrService::class.java))}
    fun stop(c:Context){c.stopService(Intent(c,EmbeddedTorrService::class.java))}
    fun await(c:Context):Connection {
        val target=connection(c)
        repeat(80){
            if(status.startsWith("Ошибка"))error(status)
            if(status=="Работает")return target
            Thread.sleep(250)
        }
        error("TorrServer не успел запуститься. $status")
    }
}

class EmbeddedTorrService:Service() {
    private val handler=Handler(Looper.getMainLooper())
    private val guard=Any()
    @Volatile private var stopping=false
    private var child:java.lang.Process?=null
    private val idle=object:Runnable{override fun run(){if(EmbeddedTorr.hasExternalReader()&&!stopping)handler.postDelayed(this,60_000)else stopSelf()}}
    override fun onBind(intent:Intent?)=null
    override fun onCreate(){
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("torrent-playback","Воспроизведение торрентов",NotificationManager.IMPORTANCE_LOW))
        startForeground(8098,notification("Запускается встроенный TorrServer"))
        EmbeddedTorr.status="Запускается"
        Thread({launchServer()},"NeonTorr-server").start()
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        handler.removeCallbacks(idle)
        when(intent?.action){"stop"->stopSelf();"idle"->handler.postDelayed(idle,60_000)}
        return START_NOT_STICKY
    }
    private fun notification(text:String):Notification {
        val open=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop=PendingIntent.getService(this,1,Intent(this,EmbeddedTorrService::class.java).setAction("stop"),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this,"torrent-playback").setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("NeonTorr").setContentText(text).setContentIntent(open).setOngoing(true)
            .addAction(0,"Остановить сервер",stop).setOnlyAlertOnce(true).build()
    }
    private fun launchServer(){
        try {
            val binary=File(applicationInfo.nativeLibraryDir,"libtorrserver.so")
            check(binary.canExecute()){"В сборке нет исполняемого TorrServer для этого устройства"}
            val dir=File(filesDir,"torrserver").apply{mkdirs()}
            val c=EmbeddedTorr.connection(this)
            File(dir,"accs.db").writeText(JSONObject().put(c.user,c.password).toString())
            EmbeddedTorr.terminating?.let{if(!it.waitFor(3,java.util.concurrent.TimeUnit.SECONDS)){it.destroyForcibly();it.waitFor(1,java.util.concurrent.TimeUnit.SECONDS)}}
            val process=synchronized(guard){
                if(stopping)return
                ProcessBuilder(binary.absolutePath,"-p",EmbeddedTorr.PORT.toString(),"-i","127.0.0.1","-d",dir.absolutePath,"-a")
                    .directory(dir).redirectErrorStream(true).start().also{child=it}
            }
            Thread({runCatching{process.inputStream.bufferedReader().use{r->while(r.readLine()!=null){ /* Drain output; no torrent names or credentials persisted. */ }}}},"NeonTorr-output").start()
            var ready=false
            repeat(80){
                if(stopping)return
                if(!process.isAlive)error("Сервер завершился с кодом ${process.exitValue()}")
                if(!ready)ready=runCatching{jsonHttp(c.host+"/echo",headers=c.torr().headers(),timeoutMs=500).contains("MatriX")}.getOrDefault(false)
                if(!ready)Thread.sleep(200)
            }
            check(ready){"Порт ${EmbeddedTorr.PORT} недоступен или занят другим приложением"}
            val settings=EmbeddedTorr.configuration(this,JSONObject(jsonHttp(c.host+"/settings",JSONObject().put("action","get"),c.torr().headers())))
            jsonHttp(c.host+"/settings",JSONObject().put("action","set").put("sets",settings),c.torr().headers())
            if(stopping)return
            EmbeddedTorr.status="Работает"
            getSystemService(NotificationManager::class.java).notify(8098,notification("TorrServer · буфер ${EmbeddedTorr.cacheMb(this)} МБ в памяти"))
            process.waitFor()
            if(!stopping){EmbeddedTorr.status="Ошибка: TorrServer завершил работу";handler.post{stopSelf()}}
        } catch(e:Exception){if(!stopping){EmbeddedTorr.status="Ошибка: ${e.message}";handler.post{stopSelf()}}}
    }
    override fun onTaskRemoved(rootIntent:Intent?){stopSelf()}
    override fun onDestroy(){
        stopping=true;handler.removeCallbacksAndMessages(null)
        val process=synchronized(guard){child.also{child=null}}
        EmbeddedTorr.terminating=process
        Thread({if(process!=null){
            Thread({runCatching{process.destroy()}},"NeonTorr-terminate").start()
            if(!process.waitFor(2,java.util.concurrent.TimeUnit.SECONDS))process.destroyForcibly()
        }},"NeonTorr-stop").start()
        if(!EmbeddedTorr.status.startsWith("Ошибка"))EmbeddedTorr.status="Остановлен"
        super.onDestroy()
    }
}
