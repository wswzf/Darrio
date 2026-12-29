"""Create the offline-first Darrio web page from verified APK metadata."""
from pathlib import Path
from html import escape
import base64,hashlib,json,shutil,re,os,sys
root=Path(__file__).resolve().parents[1]
os.chdir(root)
abis={
    'arm64-v8a':('ARM64','近年的主流安卓手机'),
    'universal':('通用版','不清楚设备架构时选此版本'),
    'armeabi-v7a':('ARMv7','运行 32 位安卓系统的 ARM 设备'),
    'x86_64':('x86_64','64 位 x86 平板或模拟器'),
    'x86':('x86','32 位 x86 平板或模拟器')
}
ruleTitles=['UDP 目的端口 443','Claude、Google 等 31 项','Anthropic 的 IPv4 网段','两个指定的 IPv6 网段','局域网及共享地址段','内网域名与国内域名','国内 IP 地址','其余端口 0 至 65535']
def siz(n):return f'{n/1e6:.1f} MB'
def render(dest):
    dest.mkdir(exist_ok=True,parents=True)
    source=Path('site')
    for name in ['style.css','app.js','darrio.svg']:shutil.copyfile(source/name,dest/name)
    (dest/'screens').mkdir(exist_ok=True)
    for screen in ('home','nodes','rules','photo'):
        shutil.copyfile(source/'screens'/f'{screen}.png',dest/'screens'/f'{screen}.png')
    metadata=json.loads(Path('.work/verified/packages.json').read_text(encoding='utf-8'))
    entries={row['abi']:row for row in metadata}
    arm=entries["arm64-v8a"]
    version=arm['version']
    if not re.fullmatch('[0-9.]+',version) or entries.keys()!=abis.keys():raise ValueError("package set")
    packs=[]
    for abi,(label,info) in abis.items():
        file=f'Darrio-{version}-{abi}.apk'
        small='<small>推荐</small>' if abi=='arm64-v8a' else ''
        packs.append(f'<div class="pack"><strong>{label}{small}</strong><span>{info}</span><em>{siz(entries[abi]["size"])}</em>'
                     f'<a download aria-label="下载 {label} 安装包" href="files/{file}"><svg><use href="#down"/></svg>下载</a></div>')
    raw=Path('app/src/main/assets/routing-v2.json').read_bytes()
    if hashlib.sha256(raw).hexdigest()!=arm['rulesSha256']:raise ValueError("rules differ")
    table=json.loads(raw)
    rows=[]
    for i,(r,title) in enumerate(zip(table,ruleTitles,strict=True),1):
        tag=r["outboundTag"]
        zh={'proxy':'代理','block':'阻断','direct':'直连'}[tag]
        rows.append(f'<div><i>{i:02d}</i>{escape(title)}<b class="{tag}">{zh}</b></div>')
    html=(source/'template.html').read_text(encoding='utf-8')
    values=dict(VERSION=version,ARM=f'Darrio-{version}-arm64-v8a.apk',ARM_SIZE=siz(arm['size']),
                RULES='\n'.join(rows),PACKAGES='\n'.join(packs),CERT=arm['certificate'],SOURCE=f'Darrio-{version}-source.zip')
    for k,v in values.items():html=html.replace('[['+k+']]',v)
    if '[[' in html:raise RuntimeError('unexpanded placeholder')
    # 浏览器直接打开本机页面时会把相邻 PNG 和文本文件视为其他来源。
    # 小文件同时嵌入发布页，离线点击下载时保留文件名和原始字节。
    if '--preview' not in sys.argv:
        for name in ('Darrio-rules.png','routing-v2.json','release-public.pem','SHA256SUMS.txt','TESTING.md','verification.json'):
            needle=f'href="files/{name}"'
            if html.count(needle)!=1:raise ValueError('下载链接 '+name)
            data=(dest/'files'/name).read_bytes()
            if not 0<len(data)<512*1024:raise ValueError('离线文件大小 '+name)
            encoded=base64.b64encode(data).decode('ascii')
            html=html.replace(needle,needle+f' data-offline="{encoded}"')
    (dest/'index.html').write_text(html,encoding='utf8',newline='\n')
    print(dest/'index.html')
if __name__=='__main__':
    render(Path('.work/site-preview' if '--preview' in sys.argv else 'delivery/Darrio-site'))

