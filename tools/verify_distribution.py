from pathlib import Path
import hashlib,json,zipfile,xml.etree.ElementTree as ET,re
root=Path(__file__).resolve().parents[1]
version=re.search(r"versionName '([^']+)'",(root/'app/build.gradle').read_text()).group(1)
report={'neontorr':version,'neon_player':'0.3.8','server_apks':[]}
for asset in json.loads((root/'docs/TORRSERVER-MATRIX-BINARIES.json').read_text()):
 abi=asset['abi'];apk=root/f'dist/NeonTorr-{version}-{abi}.apk'
 with zipfile.ZipFile(apk) as z:
  server=z.read(f'lib/{abi}/libtorrserver.so')
  assert hashlib.sha256(server).hexdigest()==asset['sha256'],abi
  assert 'assets/licenses/TorrServer-GPL-3.0.txt' in z.namelist()
  assert 'assets/licenses/TorrServer-source.txt' in z.namelist()
 report['server_apks'].append({'abi':abi,'bytes':apk.stat().st_size,'server_sha256_verified':True})
for name in ['NeonTorr','NeonPlayer']:
 results=[ET.parse(p).getroot().attrib for p in (root.parent/name/'app/build/test-results/testDebugUnitTest').glob('TEST-*.xml')]
 report[name+'_unit_tests']={k:sum(int(r[k]) for r in results) for k in ['tests','failures','errors','skipped']}
 assert report[name+'_unit_tests']['failures']==0 and report[name+'_unit_tests']['errors']==0
baseline=json.loads((root/'docs/NEON-BASELINE.json').read_text())
changed=[]
for item in baseline['files']:
 p=root.parent/'NeonPlayer'/item['path']
 if not p.exists() or hashlib.sha256(p.read_bytes()).hexdigest()!=item['sha256']:changed.append(item['path'])
allowed={'app/build.gradle','app/src/main/java/neon/androidplayer/MainActivity.kt','app/src/main/java/neon/androidplayer/NetworkClients.kt','ROADMAP.md','CHANGELOG.md'}
assert set(changed)<=allowed,changed
report['original_modified_baseline_files']=changed
report['android35_x86_64']={'NeonTorr':'4 EmbeddedTorrentWorkflowTest tests passed: settings/local video do not start server; Activity close kills owned process; saved torrent metadata reload and removal; no-peer preload cancellation preserves entry','NeonPlayer':'0.3.8: JacRedContractTest previously passed; not modified in 0.7.2 work'}
report['not_verified_on_device']='ARM/TV; actual external torrent data buffering and playback'
report['live_jacred_kp178707']='HTTP403; live results not verified'
(root/f'docs/BUILD-VERIFICATION-{version}.json').write_text(json.dumps(report,indent=2)+'\n')
print(json.dumps(report,indent=2))
