"""生成仅匹配本版 5 个正式 APK 的可选 Windows 工作资料助手。"""
import os, subprocess
from release_io import *
FOLDER=Path('.work/profile-kit')
KIT='Darrio-Work.zip'
def contents():
    return {file:FOLDER/file for file in ('Darrio-Work.exe','DarrioWork.cs','使用说明.txt')}
def rendered(records):
    hashes=[item['sha256'] for item in records]
    check(len(set(hashes))==5 and all(re.fullmatch(r'[0-9a-f]{64}',s) for s in hashes),'APK 摘要')
    source=Path('scripts/DarrioWork.cs').read_text('utf8')
    check(source.count('/*@@HASHES@@*/')==1 and source.count('@@VERSION@@')==1,'助手模板')
    return source.replace('/*@@HASHES@@*/',', '.join('"'+s+'"' for s in hashes)).replace('@@VERSION@@',records[0]['version'])
def build(records):
    FOLDER.mkdir(exist_ok=True,parents=True)
    out=contents()
    code=rendered(records)
    src=out['DarrioWork.cs']
    exe=out['Darrio-Work.exe']
    if not exe.exists() or not src.exists() or src.read_text('utf-8-sig')!=code or not (FOLDER/'build.sha256').exists() or (FOLDER/'build.sha256').read_text('ascii')!=hash_file(exe):
        src.write_text(code,encoding='utf-8-sig',newline='\r\n')
        prefix=Path(os.environ['WINDIR'])/'Microsoft.NET'
        candidates=[prefix/host/'v4.0.30319/csc.exe' for host in ('Framework64','Framework')]
        compiler=next((p for p in candidates if p.is_file()),None)
        check(compiler,'需要 .NET Framework 4.8 编译器')
        subprocess.run([str(compiler),'/nologo','/target:exe','/platform:anycpu','/optimize+','/debug-',
                        '/out:'+exe.name,src.name],cwd=FOLDER,check=True)
        (FOLDER/'build.sha256').write_text(hash_file(exe),'ascii')
    out['使用说明.txt'].write_text(Path('docs/work-profile.txt').read_text('utf8'),encoding='utf-8-sig',newline='\r\n')
    print('工作资料助手',hash_file(exe))
    return out
if __name__=='__main__':
    build(metadata())
