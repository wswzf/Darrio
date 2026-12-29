"""离线验证分发目录、每个 APK、签名清单和三份 ZIP 的实际内容。"""
import base64, hashlib, json, os, re, struct, ssl, zipfile
from pathlib import PurePosixPath
from cryptography import x509
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import padding
from cryptography.exceptions import InvalidSignature
from pypdf import PdfReader
from release_io import *
import work_profile

def validate_archive(path, expected):
    with ZipFile(path) as z:
        names=z.namelist()
        check(len(names)==len(set(names)) and set(names)==set(expected),'ZIP 清单不匹配 '+str(path))
        check(z.testzip() is None,'ZIP 校验失败 '+str(path))
        for name in names:
            part=PurePosixPath(name)
            check(not part.is_absolute() and not '..' in part.parts and '\\' not in name and ':' not in name and
                not any(p.lower() in {'private','.work','.gradle','signing.properties','local.properties'} for p in part.parts),name)
            check((z.getinfo(name).external_attr >> 16) & 0o170000 != 0o120000,'软链接 '+name)
            with z.open(name) as stream:
                check(hashlib.file_digest(stream,'sha256').hexdigest()==hash_file(expected[name]),'内容改变 '+name)
        print('归档通过',path,len(names),'项')
def verify():
    rows=metadata()
    version=rows[0]['version']
    name='Darrio-'+version
    source=name+'-source.zip'
    site_archive=name+'-site.zip'
    files=sorted([r['file'] for r in rows]+list(INFO)+[source,'verification.json','release.json',work_profile.KIT])
    extras=['DEPLOY.md',site_archive]
    allowed=set(files+extras+['SHA256SUMS.txt','Darrio-site'])
    check(set(p.name for p in OUT.iterdir())==allowed,'交付目录含旧版或未登记文件 '+str(set(p.name for p in OUT.iterdir())^allowed))
    check((FILES/'SHA256SUMS.txt').read_bytes()==hashlist(FILES/f for f in files).encode('utf8'),'站点完整性清单')
    check((OUT/'SHA256SUMS.txt').read_bytes()==hashlist(OUT/f for f in files+extras).encode('utf8'),'分发完整性清单')
    for f in files:
        check(hash_file(FILES/f)==hash_file(OUT/f),f)
    for f,p in INFO.items():
        check(hash_file(OUT/f)==hash_file(p),f)
    pub=x509.load_pem_x509_certificate((FILES/'release-public.pem').read_bytes())
    check(pub.fingerprint(hashes.SHA256()).hex()==rows[0]['certificate'],'公证书')
    def verify_signature(data,sig):
        pub.public_key().verify(sig,data,padding.PKCS1v15(),hashes.SHA256())
    outer=json.loads((FILES/'release.json').read_bytes())
    check(set(outer)=={'payload','signature'},'清单字段')
    raw=base64.b64decode(outer['payload'],validate=True)
    sig=base64.b64decode(outer['signature'],validate=True)
    verify_signature(raw,sig)
    check(json.loads(raw)==descriptor(rows),'签名清单内容')
    try:
        verify_signature(raw+b' ',sig)
    except InvalidSignature:
        pass
    else:
        raise ValueError('篡改测试未被拒绝')
    rule=(FILES/'routing-v2.json').read_bytes()
    check(hash_file(FILES/'Darrio-rules.png')=='1e964a9f200052e4dd31339055c52753f24a157cd8e68ee45d28449b1a320832','规则二维码图片与验收版本不符')
    check(len(rule)==1486 and hash_bytes(rule)==RULE_HASH and len(json.loads(rule))==8,'二维码')
    photo=Path('.work/qr.original')
    if photo.exists():check(photo.read_bytes()==rule,'原图解码结果')
    details=json.loads((OUT/'verification.json').read_text('utf8'))
    check(details['packages']==rows and details['source']['sha256']==hash_file(OUT/source),'验证清单')
    check(details['tests']==json.loads(Path('docs/test-results.json').read_text('utf-8')),'测试数据')
    check(details['tests']['sha256']=={r['abi']:r['sha256'] for r in rows},'测试数据版本')
    qa=details['tests']
    check(qa['version']==version and qa['code']==rows[0]['code'],'测试报告版本号')
    check(qa['unitTests']['total']>0 and qa['unitTests']['total']==sum(s['passed'] for s in qa['unitTests']['suites']),'单元测试数量')
    check(qa['lint']['errors']==0,'静态检查错误')
    backup=qa['releaseBackup']
    check(backup['apkSha256']==qa['sha256']['x86_64'] and backup['nodes']==3 and
          all(backup[k] is True for k in ('created','dynamicSaved','wrongPasswordPreservedPrevious','restoreCorrect','temporaryBackupRemoved')),'正式版节点备份和恢复核验')
    scan=qa['releaseScanAndExport']
    check(scan['sha256']==RULE_HASH and scan['bytes']==len(rule) and scan['enabled']==8 and scan['matchesPhotoPayload'] is True,'扫码与导出结果')
    decisions=qa['routingCases']
    check(len(decisions)==46 and {r['actual'] for r in decisions}=={'direct','block','proxy'},'分流用例不足')
    check(all(t['expected']==t['actual'] and t['network'] in ('udp','tcp') and 1<=t['port']<=65535 for t in decisions),'分流用例结果异常')
    def identity(row,abi):
        return row['api'],row[abi],row.get('image')
    installed={identity(row,'runningAbi') for row in qa['releaseUi']}
    tested={identity(row,'abi') for row in qa['emulators']}
    transports={identity(row,'abi') for row in qa['additionalTransports']}
    check(installed==tested==transports and len(tested)>=15,'设备、收发与正式版记录不完整')
    check(set(range(26,38))<={x[0] for x in tested},'系统版本缺失')
    check(qa['releaseColdStart']['blockedWithVpn']==qa['releaseColdStart']['attempts']>=12,'双空间冷启动结果')
    check(qa['shareStress']['passes']==len(qa['shareStress']['seconds'])>=6,'重复分享结果')
    check(all(len(row['localExchanges'])==14 for row in qa['additionalTransports']),'附加收发不完整')
    check(qa['releaseScanAndExport']['sha256']==hash_bytes(rule) and qa['releaseScanAndExport']['bytes']==len(rule),'导出原文不符')
    for run in qa['releaseUi']:
        check(run['apkSha256']==qa['sha256'][run['abi']] and run['passed']==len(run['tests'])>0,'已装正式版与交付 APK 不匹配')
    for run in qa['emulators']:
        check(run['passed']==len(run['tests'])>=17 and run['ruleDecisions']==len(decisions),'设备用例与分流记录不匹配')
        check(run['engineLoss']['blockedDns'] and run['engineLoss']['resumedAfterVerification'] and
              'workerLossIsBlockedAndRequiresReverification' in run['tests'],'独立内核恢复测试')
        check(len(run['localExchanges'])==15 and run['largeResponses']==20,'协议收发或长响应测试')
        check(run['loadedConfigurations']==len(qa['configurationLabels']) and all(run[k] for k in ('dnsBlock','datagramDns','systemDns')),'配置或 DNS 记录不完整')
    check('<!--' not in (OUT/'TESTING.md').read_text('utf8'),'正式报告含未填写标记')
    for r in rows:
        p=OUT/r['file']
        check(p.stat().st_size==r['size'] and hash_file(p)==r['sha256'],r['file'])
        check(hash_file(APKS/f'app-{r["abi"]}-release.apk')==r['sha256'],'构建与发布件不同')
        with ZipFile(p) as apk:
            check(apk.testzip() is None and apk.read('assets/routing-v2.json')==rule,'APK 归档或路由')
            check(apk.read('assets/notices.txt')==Path('app/src/main/assets/notices.txt').read_bytes(),'APK 许可')
            check(not any(re.search(r'(?i)(\.p12$|\.jks$|\.key$|\.crt$|test.key|signing.properties|mmexport|\.jpg$)',s) for s in apk.namelist()),'多余资源')
        print('安装包通过',r['abi'],r['size'],r['sha256'])
    print('签名、篡改拒绝、二维码和 5 份安装包一致性通过')
    image=(FILES/'Darrio-icon.png').read_bytes()
    check(image[:8]==b'\x89PNG\r\n\x1a\n' and struct.unpack('>II',image[16:24])==(512,512),'图标')
    pdf=PdfReader(FILES/'Darrio-guide.pdf')
    check(len(pdf.pages)==9 and all('安卓使用手册' in page.extract_text() for page in pdf.pages),'手册')
    check(rows[0]['certificate'] in ''.join(pdf.pages[7].extract_text().split()),'手册证书')
    helper=work_profile.contents()
    validate_archive(OUT/work_profile.KIT,helper)
    check(qa['workProfile']['helperSha256']==hash_file(helper['Darrio-Work.exe']),'已测试和打包的助手不一致')
    check(qa['fileScan']['pngSha256']==hash_file(FILES/'Darrio-rules.png'),'已识别的二维码图片与发布件不符')
    check(helper['DarrioWork.cs'].read_text('utf-8-sig')==work_profile.rendered(rows),'工作资料助手源码')
    check(helper['使用说明.txt'].read_text('utf-8-sig')==Path('docs/work-profile.txt').read_text('utf8'),'助手说明')
    check(details['workProfile']=={'file':work_profile.KIT,'sha256':hash_file(OUT/work_profile.KIT),
        'exeSha256':hash_file(helper['Darrio-Work.exe'])},'助手记录')
    validate_archive(OUT/source,{p.as_posix():p for p in source_files()})
    site_names=FRONT+['files/'+f for f in files+['SHA256SUMS.txt']]
    check(set(p.relative_to(SITE).as_posix() for p in SITE.rglob('*') if p.is_file())==set(site_names),'静态站清单')
    validate_archive(OUT/site_archive,{f:SITE/f for f in site_names})
    print('分发校验完成')
if __name__=='__main__':
    verify()
