"""Archive application sources, bundled native dependencies and matching TorrServer source."""
from pathlib import Path
import json,hashlib,zipfile,re
root=Path(__file__).resolve().parents[1]
excluded={'.git','.gradle','.kotlin','build','dist','__pycache__','torrserver-binaries-MatriX.151'}
def package():
 version=re.search(r"versionName '([^']+)'",(root/'app/build.gradle').read_text()).group(1)
 dest=root/f'dist/NeonTorr-{version}-sources.zip'
 with zipfile.ZipFile(dest,'w',zipfile.ZIP_DEFLATED,compresslevel=6) as z:
  for p in sorted(root.rglob('*')):
   rel=p.relative_to(root)
   if not p.is_file() or any(s in excluded for s in rel.parts):continue
   if p.name=='local.properties' or p.suffix in {'.log','.download','.pyc'}:continue
   z.write(p,Path('NeonTorr')/rel)
 print(dest.name,dest.stat().st_size,flush=True)
 (dest.with_suffix('.zip.sha256')).write_text(hashlib.sha256(dest.read_bytes()).hexdigest()+'  '+dest.name+'\n')
if __name__=='__main__':package()
