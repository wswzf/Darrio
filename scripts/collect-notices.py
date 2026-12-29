"""Collect notices from the resolved local dependency cache after a test build."""
from pathlib import Path
import zipfile, json, subprocess, hashlib, re, shutil, os

root=Path(__file__).resolve().parents[1]
os.chdir(root)
base=Path('.work')
base.mkdir(exist_ok=True)
third=Path('docs/third-party')
licenses=Path('app/src/main/assets/licenses')
licenses.mkdir(parents=True,exist_ok=True)
for src,target in [('geo-lic','geoip-CC-BY-SA-4.0'),('rules-lic','rules-GPL-3.0'),('v2dlc-lic','domain-list-MIT')]:
    if (base/'reference'/(src+'.txt')).exists():
        shutil.copyfile(base/'reference'/(src+'.txt'),third/(target+'.txt'))
for file in third.glob('*.txt'):
    if file.name!='MIT.txt':shutil.copyfile(file,licenses/file.name)
go=base/'go/bin/go.exe'
if not go.exists():go='go'
with zipfile.ZipFile('app/libs/libv2ray.aar') as lib:
    (base/'libgojni.so').write_bytes(lib.read('jni/arm64-v8a/libgojni.so'))
versions={}
missing=[]
texts={}
entries={}
def add(name,raw):
    data=raw.decode('utf-8',errors='replace').strip().replace('\r\n','\n')
    if not data:return
    sha=hashlib.sha256(data.encode('utf8')).hexdigest()
    texts[sha]=data
    entries.setdefault(sha,set()).add(name)
def escape(s):return ''.join('!'+c.lower() if c.isupper() else c for c in s)
for name,file in [('libgojni',base/'libgojni.so')]+[(p.stem.removeprefix('lib')+'-'+p.parent.name,p) for p in sorted(Path('app/src/main/jniLibs').glob('*/*.so'))]:
    output=subprocess.check_output([go,'version','-m',file],encoding='utf-8')
    rows=output.splitlines()
    deps=versions[name]=[rows[0].split(': ')[-1]]
    for index,row in enumerate(rows):
        v=row.strip().split('\t')
        if len(v)<3 or v[0]!='dep':continue
        if v[1]=='github.com/2dust/AndroidLibXrayLite':
            deps.append(v[1]+' v26.12.22')
            continue
        if index+1<len(rows) and rows[index+1].strip().startswith('=>\t'):
            redirect=rows[index+1].strip().split('\t')
            if v[1]!='github.com/sagernet/sing' or redirect[1].replace('\\','/')!='./darrio-deps/sing':
                v=redirect
        deps.append(' '.join(v[1:]))
        directory=base/'go-home/pkg/mod'/(escape(v[1])+'@'+escape(v[2]))
        picks=[p for p in directory.glob('*') if p.is_file() and
            (p.name.lower().startswith(('license','licence','copying','notice','copyright')) or p.name.lower()=='authors') and
            p.suffix not in ('.go','.sh','.py','.json')]
        if v[1]=='github.com/metacubex/chacha':picks=list(directory.rglob('LICENSE'))
        if v[1]=='github.com/metacubex/naiveproxy-go':
            picks.extend((directory/'licenses').glob('*.txt'))
        if not picks:
            missing.append(v[1]+'@'+v[2])
        for path in picks:
            add(v[1]+' '+v[2]+' / '+path.relative_to(directory).as_posix(),path.read_bytes())
if (base/'go/LICENSE').exists():add('Go standard library',(base/'go/LICENSE').read_bytes())
if (base/'deps.log').exists():
    android=set()
    for row in (base/'deps.log').read_text('utf-8-sig').splitlines():
        match=re.search(r'--- ([\w.\-]+):([\w.\-]+)(?::([\w.\-]+))?(?: -> ([\w.\-]+))?',row)
        if not match:continue
        g,a,v,replaced=match.groups()
        version=replaced or v
        if not version:continue
        android.add(f'{g}:{a}:{version}')
        path=base/'gradlehome/caches/modules-2/files-2.1'/g/a/version
        for f in path.glob('*/*'):
            if f.suffix not in ('.aar','.jar'):continue
            with zipfile.ZipFile(f) as z:
                for item in z.namelist():
                    if re.search(r'(?i)(^|/)(NOTICE|LICENSE|Copyright|COPYING)(\.txt|\.md)?$',item):
                        add(g+':'+a+' '+version+' / '+item.split('/')[-1],z.read(item))
    versions["Android"]=sorted(android)
out=licenses/'component-versions.json'
out.write_text(json.dumps(versions,indent=2,ensure_ascii=False)+'\n','utf8')
header='Third-party license texts and notices. Repeated license texts are combined under the relevant component names.'
body=[header]
for key in sorted(texts,key=lambda s:min(entries[s]).lower()):
    body.append('\n'.join(sorted(entries[key]))+'\n\n'+texts[key])
(licenses/'dependency-licenses.txt').write_text('\n\n-----------------------------------------------\n\n'.join(body)+'\n',encoding='utf-8')
print(len(entries),'notices',len(set(missing)),'without top-level notice')
print('\n'.join(sorted(set(missing))[:20]))

