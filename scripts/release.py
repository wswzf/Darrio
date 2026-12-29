"""在本地生成已签名的发布清单、源码及静态网站包。"""
import subprocess, sys
from release_io import *
import work_profile

def copy_checked(src, dst, expected=None):
    check(src.is_file() and not src.is_symlink() and not dst.is_symlink(),str(src))
    expected=expected or hash_file(src)
    if dst.is_file() and hash_file(dst)==expected:
        return
    part=dst.with_name(dst.name+'.new')
    check(not part.is_symlink(),str(part))
    shutil.copyfile(src,part)
    check(hash_file(part)==expected,'复制不一致 '+str(dst))
    part.replace(dst)
def main():
    records=metadata()
    version=records[0]['version']
    base='Darrio-'+version
    for d in (OUT,SITE,FILES):
        check(not d.is_symlink() and d.resolve()==ROOT/d,str(d))
        d.mkdir(exist_ok=True,parents=True)
    for r in records:
        p=APKS/f'app-{r["abi"]}-release.apk'
        check(p.stat().st_size==r['size'] and hash_file(p)==r['sha256'],'请先校验当前正式包')
    public=list(source_files())
    check(len(public)==len(set(public)),'duplicate file')
    qa=json.loads(Path('docs/test-results.json').read_text('utf8'))
    check(qa['version']==version and qa['code']==records[0]['code'],'测试记录与版本号不一致')
    check(qa['sha256']=={x['abi']:x['sha256'] for x in records},'测试记录与当前安装包不一致')
    check('Darrio '+version in Path('app/src/main/assets/notices.txt').read_text('utf8'),'许可页版本号过期')
    source_name=base+'-source.zip'
    archive(OUT/source_name,[(p,p.as_posix()) for p in public])
    for r in records:
        copy_checked(APKS/f'app-{r["abi"]}-release.apk',OUT/r['file'],r['sha256'])
    for to,p in INFO.items():
        copy_checked(p,OUT/to)
    helper=work_profile.build(records)
    archive(OUT/work_profile.KIT,[(file,name) for name,file in helper.items()])
    validation=dict(package='app.darrio.guard',version=version,versionCode=records[0]['code'],
        source={'file':source_name,'size':(OUT/source_name).stat().st_size,'sha256':hash_file(OUT/source_name)},
        workProfile={'file':work_profile.KIT,'sha256':hash_file(OUT/work_profile.KIT),'exeSha256':hash_file(helper['Darrio-Work.exe'])},
        packages=records,tests=qa)
    (OUT/'verification.json').write_text(json.dumps(validation,ensure_ascii=False,indent=2)+'\n','utf8',newline='\n')
    payload=Path('.work/manifest-payload.json')
    payload.write_bytes(json.dumps(descriptor(records),separators=(',',':')).encode('utf8'))
    subprocess.run(['java','scripts/SignManifest.java',str(payload),str(OUT/'release.json')],check=True)
    names=sorted([r['file'] for r in records]+list(INFO)+[source_name,'verification.json','release.json',work_profile.KIT])
    for f in names:
        copy_checked(OUT/f,FILES/f)
    sums=hashlist([FILES/f for f in names])
    (FILES/'SHA256SUMS.txt').write_text(sums,encoding='utf8',newline='\n')
    subprocess.run([sys.executable,'-B','-X','utf8','scripts/render-site.py'],check=True)
    expected=sorted(FRONT+['files/'+f for f in names+['SHA256SUMS.txt']])
    found={p.relative_to(SITE).as_posix() for p in SITE.rglob('*') if p.is_file()}
    check(set(expected)==found,'静态站有未审核的文件或缺失文件 '+str(set(expected)^found))
    package=OUT/(base+'-site.zip')
    archive(package,[(SITE/f,f) for f in expected])
    copy_checked(Path('docs/DEPLOY.md'),OUT/'DEPLOY.md')
    (OUT/'SHA256SUMS.txt').write_text(hashlist([OUT/f for f in names]+[package,OUT/'DEPLOY.md']),encoding='utf8',newline='\n')
    print('源码文件',len(public),'网站文件',len(expected),'分发目录',OUT)
if __name__=='__main__':
    main()
