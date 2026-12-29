"""在无签名材料的独立副本重建五种 APK，逐文件比对正式版。"""
import argparse
import hashlib
import os
from pathlib import Path
import re
import shutil
import ssl
import subprocess
import tempfile
from zipfile import ZipFile

from release_io import ABIS, CERT, ROOT, RULE_HASH, check, hash_file, source_files
import json

# 本版本由 Compose 增量编译。保持源码文本不变，复现界面编译分组。
GROUPS = [
    ('Domain', 'ExtraProtocols', 'Gallery', 'Nodes', 'Photos', 'Updates',
     'Screens', 'Import', 'Store', 'NodeSchema', 'CoreSpec'),
    ('Devices', 'SettingsPage'),
    ('Screens', 'Theme'),
]
JAVA = Path('app/src/main/java/app/darrio/guard')
SIGNATURE = re.compile(r'^META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC))$', re.I)


def payload(apk):
    with ZipFile(apk) as archive:
        names = archive.namelist()
        check(len(names) == len(set(names)), f'{apk.name} 有重复条目')
        result = {}
        for name in names:
            if SIGNATURE.fullmatch(name):
                continue
            with archive.open(name) as stream:
                result[name] = hashlib.file_digest(stream, 'sha256').hexdigest()
        check(result.get('assets/routing-v2.json') == RULE_HASH, '分流原文不符')
        return result


def compile_copy(stage, offline):
    def gradle(task):
        run = [str(stage / 'gradlew.bat'), '--max-workers', '3', '--console=plain', '--quiet']
        if offline:
            run.append('--offline')
        subprocess.run(run + [':app:' + task], cwd=stage, check=True)

    check(not (stage / 'private').exists(), '仅允许无签名资料的临时工程')
    gradle('compileReleaseKotlin')
    files = {stage / JAVA / (name + '.kt') for group in GROUPS for name in group}
    data = {file: file.read_bytes() for file in files}
    # 仅在临时副本中用末尾空行触发同一批次的编译，打包前恢复每个输入字节。
    for path, raw in data.items():
        path.write_bytes(raw + b'\n')
    gradle('compileReleaseKotlin')
    for index, group in enumerate(GROUPS):
        for name in group:
            path = stage / JAVA / (name + '.kt')
            path.write_bytes(data[path] + (b'\n\n' if index == 0 and name == 'Screens' else b''))
        gradle('compileReleaseKotlin')
    check(all(path.read_bytes() == raw for path, raw in data.items()), '编译输入未恢复')
    for path in (stage / 'app/src/main').rglob('*'):
        if path.is_file():
            check(hash_file(path) == hash_file(ROOT / path.relative_to(stage)), path.name)
    gradle('assembleRelease')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apks', type=Path, help='包含五份正式 APK 的目录')
    parser.add_argument('--offline', action='store_true', help='仅使用已缓存的构建依赖')
    args = parser.parse_args()
    package_dir = args.apks.resolve(strict=True)
    info = json.loads(Path('docs/test-results.json').read_text('utf8'))
    check(set(ABIS) == set(info['sha256']), '版本报告缺少架构记录')
    fingerprint = hashlib.sha256(ssl.PEM_cert_to_DER_cert(CERT.read_text('ascii'))).hexdigest()
    tool = Path(os.environ['ANDROID_HOME']) / 'build-tools/36.0.0/apksigner.bat'
    originals = {}
    for abi in ABIS:
        name = f'Darrio-{info["version"]}-{abi}.apk'
        path = package_dir / name
        check(hash_file(path) == info['sha256'][abi], f'{name} 与测试报告不符')
        output = subprocess.check_output([str(tool), 'verify', '--verbose', '--print-certs', str(path)])
        check(b'Number of signers: 1' in output and
              b'certificate SHA-256 digest: ' + fingerprint.encode('ascii') in output, '发布证书不符')
        originals[abi] = payload(path)
    print('已核对五份正式包的摘要和签名，开始重建', flush=True)
    tmp = ROOT / '.work'
    tmp.mkdir(exist_ok=True)
    check(tmp.resolve() == tmp, '临时目录不能重定向')
    with tempfile.TemporaryDirectory(prefix='verify-', dir=tmp) as folder:
        stage = Path(folder)
        check(stage.resolve().parent == tmp, '临时目录位置异常')
        for path in source_files():
            dest = stage / path
            dest.parent.mkdir(exist_ok=True, parents=True)
            shutil.copyfile(path, dest)
        compile_copy(stage, args.offline)
        for abi, published in originals.items():
            path = stage / 'app/build/outputs/apk/release' / f'app-{abi}-release-unsigned.apk'
            built = payload(path)
            changed = [n for n in sorted(set(published) | set(built)) if published.get(n) != built.get(n)]
            check(not changed, f'{abi} 共 {len(changed)} 项差异，前 10 项为 {changed[:10]}')
            print(abi, len(built), '个非签名条目全部相同', flush=True)
    print('核对完成。临时副本已清除。')


if __name__ == '__main__':
    main()
