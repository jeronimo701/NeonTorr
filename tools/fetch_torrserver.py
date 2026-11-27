"""Fetch pinned official executables, resume interrupted transfers and verify release digests."""
from pathlib import Path
import concurrent.futures, urllib.request, time, hashlib, json, sys
ROOT=Path(__file__).resolve().parents[1]
ASSETS={
 'arm64-v8a':('arm64',64541480,'f32b80f0c428c25d7d91c8bd22ac0d13f6c6ff35b38da42a38aa2fadfa4bc31a'),
 'armeabi-v7a':('arm7',64027036,'29f803f2a94b216a4ec5ab7dd3f75ffaa24ab9f5f5dcf335cb437a0540d02d28'),
 'x86_64':('amd64',66875656,'a3ea581305aa724bcdc277f12154d3289b12ee61b02ae04f38582b91b0986eb3')}
def fetch(item):
 abi,(arch,size,sha)=item
 fresh='--fresh' in sys.argv
 path=ROOT/'vendor/torrserver-binaries-MatriX.151'/f'{abi}.{"full" if fresh else "bin"}';path.parent.mkdir(exist_ok=True)
 url=f'https://github.com/YouROK/TorrServer/releases/download/MatriX.151/TorrServer-android-{arch}'
 for attempt in range(30):
  offset=path.stat().st_size if path.exists() else 0
  if offset==size:break
  try:
   req=urllib.request.Request(url,headers={'Range':f'bytes={offset}-'} if offset and not fresh else {})
   with urllib.request.urlopen(req,timeout=20) as r:
    if offset and not fresh and r.status!=206:raise RuntimeError('Resume requires HTTP206')
    with path.open('ab' if offset and not fresh else 'wb') as w:
     while chunk:=r.read(256*1024):w.write(chunk)
  except Exception as e:
   print(abi,'retry',attempt,type(e).__name__,str(e)[:130],flush=True);time.sleep(1)
 assert path.stat().st_size==size,(abi,path.stat().st_size,size)
 assert hashlib.sha256(path.read_bytes()).hexdigest()==sha,abi
 target=ROOT/f'app/src/main/jniLibs/{abi}/libtorrserver.so';target.parent.mkdir(parents=True,exist_ok=True);target.write_bytes(path.read_bytes())
 print(abi,'verified',flush=True)
 return {'abi':abi,'url':url,'size':size,'sha256':sha}
if __name__=='__main__':
 with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool:results=list(pool.map(fetch,ASSETS.items()))
 (ROOT/'docs/TORRSERVER-MATRIX-BINARIES.json').write_text(json.dumps(results,indent=2)+'\n')
