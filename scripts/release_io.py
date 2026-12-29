"""文件清单与校验。仅收录构建、许可和可公开的文档文件。"""
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile
import hashlib, json, os, re, shutil, ssl, zipfile

ROOT = Path(__file__).resolve().parents[1]
os.chdir(ROOT)
OUT = Path('delivery')
SITE = OUT / 'Darrio-site'
FILES = SITE / 'files'
APKS = Path('app/build/outputs/apk/release')
META = Path('.work/verified/packages.json')
RULES = Path('app/src/main/assets/routing-v2.json')
RULE_HASH = 'be61afeabf0c952bd8b1b485fb782207c98cd09bd1d0ac6f999e128fcb9e7c57'
CERT = Path('docs/release-public.pem')
ABIS = ('arm64-v8a', 'armeabi-v7a', 'x86_64', 'x86', 'universal')
FRONT = ['index.html','darrio.svg','style.css','app.js']+['screens/'+n+'.png' for n in ('home','nodes','rules','photo')]
INFO = {
    'Darrio-guide.pdf':Path('output/pdf/Darrio-guide.pdf'),
    'Darrio-icon.svg':Path('site/darrio.svg'),
    'Darrio-icon.png':Path('docs/Darrio-icon.png'),
    'protocols.txt':Path('docs/protocols.txt'),
    'TESTING.md':Path('docs/TESTING.md'),
    'routing-v2.json':RULES,
    'Darrio-rules.png':Path('docs/Darrio-rules.png'),
    'release-public.pem':CERT,
}
def check(cond, message):
    if not cond:
        raise ValueError(str(message))
def hash_file(p):
    with p.open('rb') as f:
        return hashlib.file_digest(f, 'sha256').hexdigest()
def hash_bytes(b):
    return hashlib.sha256(b).hexdigest()
def public_file(path):
    check(path.is_file() and not path.is_symlink() and path.resolve() == ROOT / path, str(path))
    check(not any(part.startswith('.') and part not in ('.gitattributes','.gitignore') or part in
        ('private','build','node_modules','__pycache__','local.properties','signing.properties') for part in path.parts), path)
    check(not re.search(r'(?i)(\.(key|p12|keystore|jks|log|bak|env|hprof|apk|aab|jpg|jpeg|webp)$|mmexport)', path.as_posix()),path)
    if path.suffix.lower() in ('.py','.kt','.aidl','.java','.go','.ps1','.xml','.txt','.md','.json','.crt','.pem','.html','.properties','.js','.css','.kts','.cs'):
        raw=path.read_bytes()
        check(not re.search(rb'-----BEGIN (?:ENCRYPTED |OPENSSH |RSA |EC )?PRIVATE KEY-----',raw),str(path)+' contains key')
        check(not re.search(rb'(?i)([a-z]:[\\\/]users[\\\/]|[a-z]:[\\\/]mobileclaude[\\\/])',raw),str(path)+' contains local path')
    return path
def source_files():
    names = set(map(Path,(
        'README.md','.gitattributes','.gitignore','settings.gradle.kts','build.gradle.kts','gradle.properties',
        'gradlew','gradlew.bat','gradle/wrapper/gradle-wrapper.jar','gradle/wrapper/gradle-wrapper.properties',
        'app/build.gradle.kts','app/proguard-rules.pro','app/libs/libv2ray.aar','fixture/build.gradle.kts',
        'transport/LICENSE','transport/go.mod','transport/go.sum','transport/main.go',
        'site/template.html','site/style.css','site/app.js','site/darrio.svg','docs/DEPLOY.md','docs/TESTING.md',
        'docs/protocols.txt','docs/Darrio-icon.png','docs/Darrio-rules.png','docs/release-public.pem','docs/test-results.json','docs/work-profile.txt',
    )))
    for pkg in ['app','fixture']:
        for scope in ['main','debug','test','androidTest']:
            parent = Path(pkg)/'src'/scope
            for p in parent.rglob('*'):
                if not p.is_file(): continue
                sub=p.relative_to(parent).as_posix()
                if (re.fullmatch(r'java/app/darrio/(guard|fixture)/\w+\.(kt|java)',sub) or
                    re.fullmatch(r'res/[a-z0-9_-]+/[a-z0-9_]+\.xml',sub) or
                    re.fullmatch(r'assets/licenses/[a-zA-Z0-9._-]+\.(txt|json)',sub) or
                    re.fullmatch(r'jniLibs/(arm64-v8a|armeabi-v7a|x86_64|x86)/lib(relay|transport)\.so',sub) or
                    sub in ['aidl/app/darrio/guard/ICoreBridge.aidl','AndroidManifest.xml','res/raw/darrio_test.crt','resources/signed-samples.json',
                             'assets/notices.txt','assets/routing-v2.json']):
                    names.add(p)
                else:
                    raise ValueError('新增源码文件需复核后列入分发清单 '+str(p))
    for f in ('build-relay.ps1','build-transport.ps1','check-site.py','collect-notices.py','create-signing.ps1',
              'darrio_parent_android.go','local_lab.py','make-guide.py','render-site.py','SignManifest.java','RulesQr.java',
              'verify-release.py','release_io.py','release.py','check-delivery.py','test-avd.ps1','render-icon.py',
              'DarrioWork.cs','work_profile.py','assemble-xray.py','rebuild-xray.py','reproduce-release.py'):
        names.add(Path('scripts')/f)
    for f in ('about','add','check','setting','work'):
        names.add(Path('docs/screens')/(f+'.png'))
    for f in ('home','nodes','rules','photo'):
        names.add(Path('site/screens')/(f+'.png'))
    for f in ('AndroidLibXrayLite-src.zip','AndroidLibXrayLite.txt','Apache-2.0.txt','domain-list-MIT.txt',
              'geoip-CC-BY-SA-4.0.txt','GPL-3.0.txt','meta-sing-src.zip','meta-sing.txt','naiveproxy-go-src.zip','mihomo-src.zip',
              'mihomo.txt','rules-GPL-3.0.txt','sagernet-sing-src.zip','sing-box-src.zip','sing-box.txt','Xray-core-src.zip','Xray-core.txt'):
        names.add(Path('docs/third-party')/f)
    for p in sorted(names, key=lambda x:x.as_posix()):
        yield public_file(p)
def metadata():
    records=json.loads(META.read_text('utf8'))
    check(len(records)==5 and set(d['abi'] for d in records)==set(ABIS),'ABI')
    check(len(set((d['version'], d['code']) for d in records))==1,'version')
    check(hash_file(RULES)==RULE_HASH and RULES.stat().st_size==1486,'routing file')
    cert=hash_bytes(ssl.PEM_cert_to_DER_cert(CERT.read_text('ascii')))
    result=[]
    for abi in ABIS:
        d=next(r for r in records if r['abi']==abi).copy()
        check(re.fullmatch(r'[0-9]+(\.[0-9]+){1,3}',d['version']) and d['code']>0,'version')
        check(d['certificate']==cert and d['rulesSha256']==RULE_HASH and d['qrBytes']==1486,'certificate or routing')
        check(d['apkSignatures']==['v2','v3'] and d['zipAlign16k'],'signatures or alignment')
        raw=d.pop('input')
        check(raw==f'app-{abi}-release.apk',raw)
        d['file']=f'Darrio-{d["version"]}-{abi}.apk'
        result.append(d)
    return result
def descriptor(records):
    return dict(package='app.darrio.guard',code=records[0]['code'],version=records[0]['version'],
                packages=[{k:r[k] for k in ('abi','file','sha256','size')} for r in records])
def archive(path,items):
    staged=path.with_suffix('.zip.new')
    with ZipFile(staged,'w',allowZip64=True) as z:
        for src,name in items:
            check(src.is_file() and not src.is_symlink() and '..' not in Path(name).parts and not Path(name).is_absolute(),name)
            entry=zipfile.ZipInfo(name,(2026,12,28,0,0,0))
            entry.create_system=3
            entry.external_attr=(0o100755 if name=='gradlew' or name.endswith('.so') else 0o100644)<<16
            entry.compress_type=ZIP_STORED if src.suffix in ('.apk','.zip','.png','.pdf','.aar','.jar') else ZIP_DEFLATED
            with src.open('rb') as fi, z.open(entry,'w') as fo:
                shutil.copyfileobj(fi,fo,1024*1024)
    staged.replace(path)
    print(path,path.stat().st_size,flush=True)
def hashlist(paths):
    return ''.join(f'{hash_file(p)}  {p.name}\n' for p in sorted(paths,key=lambda x:x.name))
