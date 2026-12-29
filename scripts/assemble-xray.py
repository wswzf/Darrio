"""不更换 Java 绑定、分流数据和其他 ABI，只合并本地重建的 x86_64 文件。"""
from pathlib import Path
from zipfile import ZipFile,ZipInfo,ZIP_DEFLATED
import hashlib,sys,os,re
os.chdir(Path(__file__).resolve().parents[1])
def sha(data):return hashlib.sha256(data).hexdigest()
def require(ok,msg):
    if not ok:raise ValueError(msg)
lib=Path('app/libs/libv2ray.aar')
dest=Path('.work/rebuilt-xray.aar')
patch='jni/x86_64/libgojni.so'
new=Path('.work/go127-jni.so').read_bytes()
require(new.startswith(b'\x7fELF\x02') and int.from_bytes(new[18:20],'little')==62,'架构错误')
require(b'go1.27.5' in new and b'github.com/2dust/AndroidLibXrayLite' in new,'来源不符')
require(not re.search(rb'(?i)[a-z]:[\\/](users|mobileclaude)[\\/]',new),'含本地路径')
with ZipFile(lib) as source,ZipFile(dest,'w') as z:
    keys=source.namelist()
    require(len(keys)==len(set(keys)) and patch in keys,'库结构错误')
    for k in keys:
        data=new if k==patch else source.read(k)
        info=ZipInfo(k,(2026,12,29,0,0,0))
        info.create_system=3
        info.external_attr=(0o100755 if k.endswith('.so') else 0o100644)<<16
        z.writestr(info,data,compress_type=ZIP_DEFLATED,compresslevel=6)
with ZipFile(lib) as source,ZipFile(dest) as z:
    require(source.namelist()==z.namelist() and z.testzip() is None,'重建包校验错误')
    for k in source.namelist():
        require(z.read(k)==(new if k==patch else source.read(k)),k)
print('x86_64',sha(new))
print('合并后的内核',sha(dest.read_bytes()))
if '--apply' in sys.argv:
    require(not lib.is_symlink() and not dest.is_symlink(),'非法路径')
    dest.replace(lib)
