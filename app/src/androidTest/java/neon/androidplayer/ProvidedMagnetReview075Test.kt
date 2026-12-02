package neon.androidplayer

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The user-supplied reference is injected into private QA cache, never committed or printed. */
@RunWith(AndroidJUnit4::class)
class ProvidedMagnetReview075Test {
    @Test fun boundedMetadataPreloadAndPlaybackObservation():Unit=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val input=File(context.cacheDir,"review-magnet.txt");assumeTrue(input.isFile)
        val reference=input.readText().trim().replace("\\_","_")
        val report=JSONObject().put("appVersion",BuildConfig.VERSION_NAME).put("stage","startup")
        var c:Connection?=null;var hash:String?=null;var media:MediaRef?=null
        context.getSharedPreferences("neon",0).edit().putString("mode","tv").putString("shader","native").putBoolean("autoLock",false).commit()
        EmbeddedTorr.setCache(context,64);EmbeddedTorr.number(context,"preload",12,true)
        try {
            ActivityScenario.launch(MainActivity::class.java).use{scenario->
                var ready=false
                withTimeout(20000){while(!ready){scenario.onActivity{ready=MainActivity::class.java.getDeclaredField("initialized").apply{isAccessible=true}.getBoolean(it)};delay(100)}}
                scenario.onActivity{EmbeddedTorr.start(it)};c=withContext(Dispatchers.IO){EmbeddedTorr.await(context)}
                report.put("stage","metadata")
                val added=withContext(Dispatchers.IO){TorrentApi.add(c!!,TorrentHit("QA supplied series",reference,-1,-1,""),true)}
                hash=added.getString("hash")
                val preparation=TorrentPreparation(c!!,hash!!)
                val files=withTimeout(80000){preparation.files{}}
                report.put("fileCount",files.size).put("metadataReady",true).put("stage","preload")
                val chosen=files.firstOrNull{Regex("(?i)s0?1[ ._-]*e0?1").containsMatchIn(it.path())}?:files.first()
                report.put("selectedIndex",chosen.index())
                withTimeout(60000){preparation.preload(chosen){state->report.put("bufferBytes",state.loaded).put("targetBytes",state.target).put("activePeers",state.peers)}}
                report.put("bufferReady",true).put("stage","playback")
                media=NetworkSource(c!!,chosen.path(),hash!!,chosen.index()).media("QA supplied episode",bytes=chosen.size())
                var engine:PlayerEngine?=null
                scenario.onActivity{a->
                    engine=MainActivity::class.java.getDeclaredField("engine").apply{isAccessible=true}.get(a)as PlayerEngine
                    MainActivity::class.java.getDeclaredMethod("play",String::class.java,String::class.java,Map::class.java,StreamBridge::class.java,MediaRef::class.java,Double::class.javaPrimitiveType,String::class.java).apply{isAccessible=true}.invoke(a,c!!.torr().stream(hash!!,chosen),"QA supplied episode",c!!.torr().headers(),null,media,0.0,null)
                }
                var alerts=0
                val observer=launch{engine!!.state.map{it.error}.distinctUntilChanged().filterNotNull().collect{alerts++}}
                try {
                    withTimeout(25000){while(engine!!.state.value.loaded!=true||engine!!.state.value.position<1)delay(100)}
                    delay(5000)
                    report.put("videoLoaded",engine!!.state.value.loaded).put("hasVideo",engine!!.state.value.hasVideo).put("positionSeconds",engine!!.state.value.position)
                        .put("uiErrorCount",alerts).put("hasInternalDiagnostic",engine!!.lastPlaybackDiagnostic!=null).put("stage","completed")
                }finally{observer.cancel();scenario.onActivity{engine?.command("stop")}}
            }
        }catch(e:Exception){report.put("observationError",e.javaClass.simpleName)}
        finally{
            if(c!=null&&hash!=null)withContext(Dispatchers.IO){runCatching{jsonHttp(c!!.host+"/torrents",JSONObject().put("action","rem").put("hash",hash),c!!.torr().headers(),2500)}}
            EmbeddedTorr.stop(context);media?.let{MediaLibrary(context).forget(it.uri)};input.delete()
            File(context.cacheDir,"provided-magnet-review.json").writeText(report.toString(2))
        }
    }
}
