package neon.androidplayer

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.json.JSONObject

@RunWith(AndroidJUnit4::class)
class EmbeddedTorrSmokeTest {
    @Test fun bundledServerStartsPrivatelyAndStops(){
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        ActivityScenario.launch(MainActivity::class.java).use{scenario->
            try {
                scenario.onActivity{EmbeddedTorr.start(it)}
                val c=EmbeddedTorr.await(context)
                assertTrue(jsonHttp(c.host+"/echo",headers=c.torr().headers()).contains("MatriX.151"))
                val sets=JSONObject(jsonHttp(c.host+"/settings",JSONObject().put("action","get"),c.torr().headers()))
                assertEquals(64*1024*1024,sets.getInt("CacheSize"))
                assertFalse(sets.getBoolean("UseDisk"))
                assertFalse(sets.getBoolean("EnableDLNA"))
                assertTrue(runCatching{jsonHttp(c.host+"/torrents",JSONObject().put("action","list"))}.isFailure)
            }finally{scenario.onActivity{EmbeddedTorr.stop(it)}}
            repeat(30){if(EmbeddedTorr.status=="Остановлен")return@repeat;Thread.sleep(100)}
            assertEquals("Остановлен",EmbeddedTorr.status)
        }
    }
}
