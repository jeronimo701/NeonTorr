package neon.androidplayer

import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.*
import java.net.ServerSocket
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
class EmbeddedTorrentWorkflowTest {
    private val ins get()=InstrumentationRegistry.getInstrumentation()
    private val context get()=ins.targetContext
    private suspend fun stopped(){withTimeout(6000){while(EmbeddedTorr.terminating?.isAlive==true||EmbeddedTorr.status!="Остановлен")delay(50)}}
    @Test fun menuDoesNotStartServerAndClosingActivityStopsActualProcess():Unit=runBlocking {
        context.stopService(Intent(context,EmbeddedTorrService::class.java));stopped()
        val scenario=ActivityScenario.launch(MainActivity::class.java)
        try {
            scenario.onActivity{a->MainActivity::class.java.getDeclaredMethod("embeddedTorrSettingsPage").apply{isAccessible=true}.invoke(a)}
            delay(500);assertEquals("Остановлен",EmbeddedTorr.status)
            scenario.onActivity{EmbeddedTorr.start(it)};withContext(Dispatchers.IO){EmbeddedTorr.await(context)}
        }finally{scenario.close()}
        stopped()
        assertTrue(runCatching{jsonHttp(EmbeddedTorr.connection(context).host+"/echo",timeoutMs=300)}.isFailure)
    }
    @Test fun localVideoNeverStartsTorrentServer():Unit=runBlocking {
        context.stopService(Intent(context,EmbeddedTorrService::class.java));stopped()
        val file=File(context.cacheDir,"torrent-lifecycle-demo.mp4")
        ins.context.assets.open("demo.mp4").use{i->file.outputStream().use{i.copyTo(it)}}
        ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromFile(file))).use{scenario->
            var loaded=false
            withTimeout(20000){while(!loaded){scenario.onActivity{a->val engine=MainActivity::class.java.getDeclaredField("engine").apply{isAccessible=true}.get(a)as PlayerEngine;loaded=engine.state.value.loaded};delay(100)}}
            assertEquals("Остановлен",EmbeddedTorr.status)
        }
    }
    @Test fun restoredLibraryLoadsFilesAndRemovesEntry():Unit=runBlocking {
        val bytes=ins.context.assets.open("demo.mp4").use{it.readBytes()}
        run {
            ActivityScenario.launch(MainActivity::class.java).use{scenario->
                scenario.onActivity{EmbeddedTorr.start(it)}
                var c=withContext(Dispatchers.IO){EmbeddedTorr.await(context)}
                val uploaded=withContext(Dispatchers.IO){TorrentApi.upload(c,metainfo(bytes))}
                val hash=uploaded.getString("hash")
                var files=TorrentPreparation(c,hash).files{}
                assertTrue(files.isNotEmpty());assertEquals(bytes.size.toLong(),files.first().size())
                delay(500) // upstream saves metadata asynchronously after GotInfo
                scenario.onActivity{EmbeddedTorr.stop(it)};stopped()
                scenario.onActivity{EmbeddedTorr.start(it)};c=withContext(Dispatchers.IO){EmbeddedTorr.await(context)}
                files=withTimeout(20000){TorrentPreparation(c,hash).files{}}
                assertTrue(files.isNotEmpty());assertEquals(bytes.size.toLong(),files.first().size())
                withContext(Dispatchers.IO){jsonHttp(c.host+"/torrents",JSONObject().put("action","rem").put("hash",hash),c.torr().headers())}
                assertFalse(withContext(Dispatchers.IO){TorrentApi.list(c)}.any{it.optString("hash")==hash})
            }
            stopped()
        }
    }
    @Test fun noPeersPreloadCancelsPromptlyAndKeepsSavedEntry():Unit=runBlocking {
        ActivityScenario.launch(MainActivity::class.java).use{scenario->
            scenario.onActivity{EmbeddedTorr.start(it)};val c=withContext(Dispatchers.IO){EmbeddedTorr.await(context)}
            val bytes=ins.context.assets.open("demo.mp4").use{it.readBytes()}
            val uploaded=withContext(Dispatchers.IO){TorrentApi.upload(c,metainfo(bytes,"cancel-demo.mp4"))};val hash=uploaded.getString("hash")
            val session=TorrentPreparation(c,hash);val files=session.files{}
            var shown=false
            val job=launch{session.preload(files.first()){shown=true}}
            withTimeout(5000){while(!shown)delay(50)};delay(1000)
            val start=System.nanoTime()
            ins.runOnMainSync{session.cancel()}
            withTimeout(4000){job.cancelAndJoin()}
            assertTrue((System.nanoTime()-start)/1_000_000<4000)
            assertTrue(withContext(Dispatchers.IO){TorrentApi.list(c)}.any{it.optString("hash")==hash})
        }
        stopped()
    }
    private fun metainfo(bytes:ByteArray,name:String="demo.mp4"):ByteArray {
        val pieces=ByteArrayOutputStream();(bytes.indices step 16384).forEach{pieces.write(MessageDigest.getInstance("SHA-1").digest(bytes.copyOfRange(it,minOf(it+16384,bytes.size))))}
        val info=mapOf("length" to bytes.size,"name" to name,"piece length" to 16384,"pieces" to pieces.toByteArray())
        fun encode(value:Any):ByteArray=when(value){
            is Map<*,*>->ByteArrayOutputStream().apply{write('d'.code);value.entries.sortedBy{it.key.toString()}.forEach{write(encode(it.key.toString()));write(encode(it.value!!))};write('e'.code)}.toByteArray()
            is Int->"i${value}e".toByteArray()
            is String->encode(value.toByteArray())
            is ByteArray->"${value.size}:".toByteArray()+value
            else->error("Unsupported bencode")
        }
        return encode(mapOf("info" to info))
    }
}
