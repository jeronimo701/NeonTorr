package neon.androidplayer

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.view.KeyEvent
import android.widget.LinearLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import `is`.xyz.mpv.MPVLib
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PlayerRegression075Test {
    private val ins get()=InstrumentationRegistry.getInstrumentation()
    private val context get()=ins.targetContext
    private fun engine(a:MainActivity)=MainActivity::class.java.getDeclaredField("engine").apply{isAccessible=true}.get(a)as PlayerEngine
    @Test fun remoteFocusHasThickBorderAndCardClickStillWorksWithButtons():Unit=runBlocking {
        context.getSharedPreferences("neon",0).edit().putString("mode","tv").putString("controlsAnimation","none").commit()
        ActivityScenario.launch(MainActivity::class.java).use{scenario->
            for(orange in listOf(false,true)){
                lateinit var screen:DeckScreen;var clicks=0
                scenario.onActivity{a->AppAppearance.amber=orange;screen=DeckScreen(a,"QA focus");screen.rows(listOf(DeckRow("Episode 1",actions=listOf("Open in" to {})),DeckRow("Episode 2",actions=listOf("Open in" to {}))),{clicks++});screen.show()}
                withTimeout(5000){while(screen.list.childCount<2)delay(50)}
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                scenario.onActivity{
                    val first=screen.list.getChildAt(0)as DeckFocusCard
                    assertTrue(first.requestFocus())
                    val card=first.getChildAt(0)as LinearLayout
                    assertTrue(card.isActivated)
                    val bitmap=Bitmap.createBitmap(card.width,card.height,Bitmap.Config.ARGB_8888)
                    card.background.setBounds(0,0,card.width,card.height);card.background.draw(Canvas(bitmap))
                    assertEquals("focus stroke must remain visible at 2dp",ACCENT,bitmap.getPixel(context.dp(2),card.height/2));bitmap.recycle()
                }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);ins.waitForIdleSync()
                assertEquals("row body must activate default playback even with an action button",1,clicks)
                scenario.onActivity{assertTrue(screen.list.getChildAt(1).requestFocus())};ins.waitForIdleSync()
                scenario.onActivity{
                    assertFalse((screen.list.getChildAt(0)as DeckFocusCard).getChildAt(0).isActivated)
                    assertTrue((screen.list.getChildAt(1)as DeckFocusCard).getChildAt(0).isActivated)
                    screen.dismiss()
                }
            }
        }
    }
    @Test fun decoderLogsDoNotSpamButAnActualFailedSourceIsReported():Unit=runBlocking {
        context.getSharedPreferences("neon",0).edit().putString("shader","native").putBoolean("autoLock",false).putString("orientationPolicy","landscape").commit()
        val file=File(context.cacheDir,"regression075.mp4")
        ins.context.assets.open("demo.mp4").use{i->file.outputStream().use{i.copyTo(it)}}
        ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromFile(file))).use{scenario->
            var player:PlayerEngine?=null
            withTimeout(25000){while(player?.state?.value?.loaded!=true){scenario.onActivity{player=engine(it)};delay(100)}}
            scenario.onActivity{
                repeat(100){n->player!!.logMessage(if(n%2==0)"ffmpeg/demuxer"else "vd/ffmpeg",MPVLib.MpvLogLevel.MPV_LOG_LEVEL_ERROR,"synthetic recoverable packet error")}
            }
            delay(600)
            assertTrue(player!!.state.value.loaded);assertNull(player!!.state.value.error)
            assertTrue(player!!.lastPlaybackDiagnostic!!.contains("synthetic"))
            scenario.onActivity{player!!.open("file://"+File(context.cacheDir,"missing-${System.nanoTime()}.mkv").absolutePath,"Missing QA source")}
            withTimeout(10000){while(player!!.state.value.error==null)delay(100)}
            assertFalse(player!!.state.value.loaded)
        }
    }
}
