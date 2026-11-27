package neon.androidplayer

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject
import java.net.ServerSocket
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
class TorrentExportTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private fun fixture()="d4:infod6:lengthi1e4:name8:test.mp412:piece lengthi16384e6:pieces20:".toByteArray()+MessageDigest.getInstance("SHA-1").digest(byteArrayOf(42))+"ee".toByteArray()
    @Test fun originalMagnetKeepsTrackersAndLegacyEntryUsesItsHash(){
        val hash="f".repeat(40);val original="magnet:?xt=urn:btih:$hash&dn=Example&tr=https%3A%2F%2Ftracker.example%2Fannounce"
        TorrentExports.remember(context,hash,original)
        assertEquals(original,TorrentExports.reference(context,JSONObject().put("hash",hash)))
        assertEquals(original,TorrentExports.prepare(context,original).toString())
        val legacy=TorrentExports.reference(context,JSONObject().put("hash","e".repeat(40)).put("title","Сериал"))
        assertTrue(legacy.startsWith("magnet:?xt=urn:btih:"+"e".repeat(40)))
        assertFalse(legacy.contains("127.0.0.1"))
    }
    @Test fun savedMetadataCanBeReadThroughRestrictedTorrentProvider(){
        val bytes=fixture();val hash="d".repeat(40)
        TorrentExports.save(context,hash,bytes)
        val uri=TorrentExports.prepare(context,TorrentExports.reference(context,JSONObject().put("hash",hash)))
        assertEquals(context.packageName+".torrents",uri.authority)
        assertEquals("application/x-bittorrent",context.contentResolver.getType(uri))
        assertArrayEquals(bytes,context.contentResolver.openInputStream(uri)!!.use{it.readBytes()})
        assertTrue(runCatching{TorrentExports.prepare(context,"content://another.app/file")}.isFailure)
    }
    private fun served(headers:String,body:ByteArray=byteArrayOf(),block:(String)->Unit){
        ServerSocket(0).use{server->
            val thread=Thread({server.accept().use{socket->
                socket.soTimeout=5000
                val input=socket.getInputStream().bufferedReader();while(!input.readLine().isNullOrEmpty()){}
                socket.getOutputStream().use{out->out.write((headers+"\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray());out.write(body)}
            }}).apply{isDaemon=true;start()}
            block("http://127.0.0.1:${server.localPort}/file.torrent");thread.join(1000)
        }
    }
    @Test fun httpMetadataAndMagnetRedirectAreTransferredButHtmlIsRejected(){
        val bytes=fixture()
        served("HTTP/1.1 200 OK",bytes){url->
            val uri=TorrentExports.prepare(context,url)
            assertArrayEquals(bytes,context.contentResolver.openInputStream(uri)!!.use{it.readBytes()})
        }
        val magnet="magnet:?xt=urn:btih:"+"c".repeat(40)
        served("HTTP/1.1 302 Found\r\nLocation: $magnet"){url->assertEquals(magnet,TorrentExports.prepare(context,url).toString())}
        served("HTTP/1.1 200 OK","<html>login</html>".toByteArray()){url->assertTrue(runCatching{TorrentExports.prepare(context,url)}.isFailure)}
    }
}
