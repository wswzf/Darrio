"""用 Windows、Android NDK r30、Go 1.27.5 的独立副本重建 x86_64。
默认只生成 .work/rebuilt-xray.aar，--apply 才更新项目内的 libv2ray.aar。
"""
from pathlib import Path
from zipfile import ZipFile
import os,subprocess,hashlib,shutil,sys,stat,tempfile
root=Path(__file__).resolve().parents[1]
os.chdir(root)
work=root/'.work'
work.mkdir(exist_ok=True)
def check(ok,message):
    if not ok:raise RuntimeError(message)
def digest(path):return hashlib.sha256(path.read_bytes()).hexdigest()
check(os.name=='nt','本脚本用于 Windows x64')
source=root/'docs/third-party/AndroidLibXrayLite-src.zip'
check(digest(source)=='c1331090939a4fb3436211517eb023da66fe0f534800c3e0daa30714beb382fb','源码压缩包摘要变化')
ndk=Path(os.environ.get('ANDROID_NDK_HOME',work/'android-ndk-r30'))
tools=ndk/'toolchains/llvm/prebuilt/windows-x86_64/bin'
check((tools/'clang.exe').is_file() and '30.' in (ndk/'source.properties').read_text(),'请指定 NDK r30')
env=os.environ.copy()
env.update(GOENV='off',GOTOOLCHAIN='go1.27.5',GOPATH=str(work/'go-home'),GOCACHE=str(work/'go-build127'),
           GOTELEMETRY='off',GOMAXPROCS='6')
for k in ['GOROOT','GOMODCACHE','GOFLAGS','GOEXPERIMENT','GOARCH','GOOS','GOAMD64','GOWORK','GOBIN','CGO_ENABLED','CGO_LDFLAGS']:
    env.pop(k,None)
go=shutil.which('go.exe')
check(go,'没有找到 Go 工具链')
base=Path(subprocess.check_output([go,'env','GOROOT'],env=env,text=True).strip())
original='f211c96802c315ffa23343fc3a672f38713418f46658681da1f4d8187d9462a1'
check(digest(base/'src/runtime/os_linux.go')==original,'请使用 Go 1.27.5 官方源码')
version='v0.0.0-20261117202452-47699113848a'
with tempfile.TemporaryDirectory(prefix='rebuild-',dir=work) as tmp:
    tmp=Path(tmp)
    private=tmp/'go'
    check(not private.is_relative_to(base),'请把系统工具链安装在临时目录以外')
    shutil.copytree(base,private)
    p=private/'src/runtime/os_linux.go'
    p.chmod(stat.S_IWRITE|stat.S_IREAD)
    before='''			if err == 0 {
				physPageSize = n'''
    after='''			if err == 0 {
				// Darrio: x86_64 Android 16 KiB emulation can report a
				// 4 KiB mincore alignment while madvise rounds up to 16 KiB.
				// Probe only this fresh, unused mapping before trusting n.
				if GOOS == "android" && GOARCH == "amd64" && n < 16<<10 &&
					madvise(unsafe.Pointer(uintptr(p)+n), n, _MADV_DONTNEED) == -_EINVAL {
					continue
				}
				physPageSize = n'''
    code=p.read_text(encoding='utf8')
    check(code.count(before)==1,'内存页检测位置不符合预期')
    p.write_text(code.replace(before,after),encoding='utf8',newline='\n')
    check(digest(p)=='90f2a30bf3fd2145d2058a047993ac1e97ade5c99d3a221dcf15b888ba0984b8','修改后的文件不符合预期')
    env.update(GOROOT=str(private),GOTOOLCHAIN='local',GOBIN=str(tmp/'bin'),
               PATH=str(private/'bin')+';'+env['PATH'])
    go=private/'bin/go.exe'
    with ZipFile(source) as z:z.extractall(tmp)
    lib=tmp/'AndroidLibXrayLite-26.12.22'
    def run(*cmd,cwd=lib):subprocess.run(cmd,env=env,cwd=cwd,check=True)
    run(go,'install','golang.org/x/mobile/cmd/gobind@'+version)
    run(go,'mod','download')
    opts='" --target=x86_64-linux-android24'
    env.update(GOOS='android',GOARCH='amd64',CGO_ENABLED='1',CC='"'+str(tools/'clang.exe')+opts,
               CXX='"'+str(tools/'clang++.exe')+opts,
               CGO_LDFLAGS='-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384')
    pkg='github.com/2dust/AndroidLibXrayLite'
    gen=tmp/'generated'
    run(tmp/'bin/gobind.exe','-lang=go,java','-outdir='+str(gen),pkg)
    src=gen/'src'
    mod=(lib/'go.mod').read_text('utf8').replace('module '+pkg,'module gobind')
    mod+='\nrequire '+pkg+' v0.0.0-00010101000000-000000000000\nreplace '+pkg+' => ../../AndroidLibXrayLite-26.12.22\n'
    (src/'go.mod').write_text(mod,'utf8',newline='\n')
    shutil.copyfile(lib/'go.sum',src/'go.sum')
    out=work/'go127-jni.so'
    run(go,'build','-trimpath','-mod=readonly','-buildvcs=false','-ldflags=-s -w -buildid= -checklinkname=0',
        '-buildmode=c-shared','-o',out,'./gobind',cwd=src)
    check(digest(out)=='3bbb97421cf7c8f9dae6bd2572df7b60a7517aebf31ee939dc16a0f15341789b','输出摘要不同，请核对工具和依赖版本')
subprocess.run([sys.executable,'-B','-X','utf8','scripts/assemble-xray.py',*sys.argv[1:]],check=True)
