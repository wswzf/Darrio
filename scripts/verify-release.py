"""Verify all signed variants. Run from the Darrio source tree after assembleRelease."""
from pathlib import Path
import hashlib,json,re,ssl,os,subprocess,sys,struct,zipfile
root=Path(__file__).resolve().parents[1]
os.chdir(root)
src=Path("app/build/outputs/apk/release")
tool=Path(os.environ["ANDROID_HOME"])/"build-tools"/"36.0.0"
build=json.loads((src/"output-metadata.json").read_text('utf8'))
target=Path(".work/verified")
target.mkdir(parents=True,exist_ok=True)
def expect(condition,label):
    if not condition: raise RuntimeError(label)
def digest(data):return hashlib.sha256(data).hexdigest()
def hash_file(path):
    with path.open('rb') as stream: return hashlib.file_digest(stream,'sha256').hexdigest()
def invoke(args):
    p=subprocess.run(args,stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
    text=p.stdout.decode('utf8',errors='replace')
    expect(p.returncode==0,text[-1200:])
    return text
def loads(data):
    expect(data[:4]==b'\x7fELF' and data[5]==1,"ELF")
    large=data[4]==2
    offset=struct.unpack_from('<Q' if large else '<I',data,32 if large else 28)[0]
    size,n=struct.unpack_from('<HH',data,54 if large else 42)
    result=[]
    for i in range(n):
        p=offset+size*i
        if struct.unpack_from('<I',data,p)[0]!=1:continue
        if large:
            off,vaddr=struct.unpack_from('<QQ',data,p+8)
            align=struct.unpack_from('<Q',data,p+48)[0]
        else:
            off,vaddr=struct.unpack_from('<II',data,p+4)
            align=struct.unpack_from('<I',data,p+28)[0]
        expect(align>=4096 and off%align==vaddr%align,'ELF segments')
        result.append(align)
    expect(result,'missing load segments')
    return min(result)
abis={'arm64-v8a','x86_64','armeabi-v7a','x86'}
raw=Path('app/src/main/assets/routing-v2.json').read_bytes()
origin=Path('.work/qr.original')
if origin.exists():expect(raw==origin.read_bytes(),'original QR differs')
rule_hash='be61afeabf0c952bd8b1b485fb782207c98cd09bd1d0ac6f999e128fcb9e7c57'
expect(len(raw)==1486 and digest(raw)==rule_hash and len(json.loads(raw))==8,'routing')
expectedCert=digest(ssl.PEM_cert_to_DER_cert(Path('docs/release-public.pem').read_text('ascii')))
expect(hash_file(Path('app/libs/libv2ray.aar'))=='a5cc78b4908f2a8685cbc9d23d0ecc1433e64028d64a281fab83c852e64531e5','Xray library')
lib=zipfile.ZipFile('app/libs/libv2ray.aar')
expect(digest(lib.read('jni/x86_64/libgojni.so'))=='3bbb97421cf7c8f9dae6bd2572df7b60a7517aebf31ee939dc16a0f15341789b','x86_64 page-size fix')
verified=[]
for meta in build["elements"]:
    file=src/meta["outputFile"]
    name=meta["filters"][0]["value"] if meta["filters"] else "universal"
    output=invoke([str(tool/"apksigner.bat"),'verify','--verbose','--print-certs',str(file)])
    for sig in ['v2','v3']:
        expect(re.search("Verified using "+sig+r".*: true",output),sig)
    expect('Number of signers: 1' in output and 'certificate SHA-256 digest: '+expectedCert in output,'release key')
    invoke([str(tool/'zipalign.exe'),'-c','-P','16','4',str(file)])
    badging=invoke([str(tool/'aapt.exe'),'dump','badging',str(file)])
    for flag in ["name='app.darrio.guard'", "sdkVersion:'26'","targetSdkVersion:'36'","application-label:'Darrio'",
        "versionName='"+meta['versionName']+"'","versionCode='"+str(meta['versionCode'])+"'"]:
        expect(flag in badging,flag)
    for flag in ['application-debuggable','QUERY_ALL_PACKAGES','READ_PHONE_STATE','ACCESS_FINE_LOCATION','REQUEST_INSTALL_PACKAGES','WRITE_EXTERNAL_STORAGE']:
        expect(flag not in badging,'unexpected '+flag)
    manifest=invoke([str(tool/'aapt.exe'),'dump','xmltree',str(file),'AndroidManifest.xml'])
    for nameRequired in ['com.anthropic.claude','android.permission.BIND_VPN_SERVICE','android.permission.BIND_ACCESSIBILITY_SERVICE',
                         'android.intent.action.SEND_MULTIPLE','android.permission.BIND_DEVICE_ADMIN',':engine','app.darrio.guard.CoreBridgeService']:
        expect(nameRequired in manifest,nameRequired)
    expect('app.darrio.fixture' not in manifest and 'LabProvider' not in manifest,'debug manifest')
    alignment={}
    with zipfile.ZipFile(file) as apk:
        names=apk.namelist()
        expect(len(names)==len(set(names)),'duplicate entries')
        expect(apk.read('assets/routing-v2.json')==raw,'QR')
        expect(digest(apk.read('assets/geoip.dat'))=='ccffaf79d3d76e0474ebdf5c9abc33cd6912f68a22898abddf32c8c063f0eeef','geoip')
        expect(digest(apk.read('assets/geosite.dat'))=='6de2e208199d93ecec3dd6d28a81ae78be4649c3b31605ae70e40ed3d6b47184','geosite')
        expect('assets/licenses/component-versions.json' in names and 'assets/notices.txt' in names,'notices')
        actual={p.split('/')[1] for p in names if p.startswith('lib/') and p.endswith('.so')}
        expect(actual==(abis if name=="universal" else {name}),'ABI list')
        for art in names:
            expect(not re.search(r"(?i)(\.key$|\.p12$|\.jks$|\.crt$|\.keystore$|\.pem$|darrio_test|probe_security|fixture_paths|signing.properties|mmexport)",art),art)
            if art.endswith('.dex'):
                binary=apk.read(art)
                for forbidden in (b'app.darrio.fixture',b'test_target',b'DarrioTest',b'health.darrio.test',b'LabProvider',b'darrio_test'):
                    expect(forbidden not in binary,'debug code '+str(forbidden))
            if art.endswith('.so'):
                abi,library=art.split('/')[1:]
                so=apk.read(art)
                alignment[art]=loads(so)
                if abi in ('arm64-v8a','x86_64'):expect(alignment[art]>=16384,art+' not 16K')
                if library=='libgojni.so':expect(so==lib.read('jni/'+abi+'/libgojni.so'),art)
                if library in ('librelay.so','libtransport.so'):
                    expect(digest(so)==hash_file(Path('app/src/main/jniLibs')/abi/library),art)
                    expect(b'DARRIO_PARENT_PID' in so,'missing companion lifetime check')
                    expect(b'libandroid.so\0' not in so and b'github.com/sagernet/cronet-go/' not in so,'unexpected native Android/Cronet dependency')
                    if library=='libtransport.so':
                        expect(b'github.com/metacubex/naiveproxy-go' in so,'missing Naive client')
                    if library=='librelay.so':
                        expect(b'./darrio-deps/sing' in so and b'sagernet/sing/common/bufio.mmsgSyscall' not in so,
                               'portable UDP implementation missing')
                    expect(not re.search(rb'(?i)[a-z]:[\\/]users[\\/]',so),'local user path')
        for abi in actual:
            for library in ['libgojni.so','librelay.so','libtransport.so']:expect('lib/'+abi+'/'+library in alignment,'missing '+library)
    info=dict(abi=name,version=meta["versionName"],code=meta['versionCode'],input=file.name,size=file.stat().st_size,
        sha256=hash_file(file),certificate=expectedCert,apkSignatures=['v2','v3'],zipAlign16k=True,
        rulesSha256=rule_hash,qrBytes=len(raw),comparedWithSourcePhoto=origin.exists(),elf=alignment)
    verified.append(info)
    print(name,info['size'],info['sha256'],flush=True)
expect({r['abi'] for r in verified}==abis|{'universal'},'incomplete package set')
(target/'packages.json').write_text(json.dumps(verified,indent=2,ensure_ascii=False)+'\n','utf8')
print('All five release variants verified.')

