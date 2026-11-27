"""Apply only the reviewed JacRed parser/results changes to the ordinary Neon Player."""
from pathlib import Path
root=Path(__file__).resolve().parents[1];original=root.parent/'NeonPlayer'
def text(path):return path.read_text(encoding='utf-8-sig')
def write(path,value):path.write_text(value,encoding='utf-8')
name='app/src/main/java/neon/androidplayer/NetworkClients.kt'
src=text(root/name);dst=text(original/name)
for begin,end in [('data class TorrentHit(', '\ndata class HostTrust('),('internal fun parseTorrentResults(', '\nobject TorrentApi {')]:
 a=src.index(begin);b=src.index(end,a);x=dst.index(begin);y=dst.index(end,x);dst=dst[:x]+src[a:b]+dst[y:]
write(original/name,dst)
name='app/src/main/java/neon/androidplayer/MainActivity.kt';src=text(root/name);dst=text(original/name)
begin='    private fun torrentResults(';end='    private fun torrentActions('
a=src.index(begin);b=src.index(end,a);x=dst.index(begin);y=dst.index(end,x);write(original/name,dst[:x]+src[a:b]+dst[y:])
for name in ['app/src/main/java/neon/androidplayer/TorrentOrdering.kt','app/src/androidTest/java/neon/androidplayer/JacRedContractTest.kt']:
 write(original/name,text(root/name))
name='app/build.gradle';write(original/name,text(original/name).replace("versionCode 11; versionName '0.3.7'","versionCode 12; versionName '0.3.8'"))
