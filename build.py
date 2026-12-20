"""Build either client on Windows. All downloaded runtime files are hash-pinned."""
import argparse
from hashlib import sha256
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import sys
import tempfile
import urllib.request
import zipfile
from xml.etree import ElementTree


ROOT = Path(__file__).resolve().parent
VERSION = '1.3.1'
ANDROID_VERSION = VERSION
OUT = ROOT / 'dist'
CACHE = Path(os.getenv('WIFISHARE_CACHE', ROOT / '.cache'))
BUILD = ROOT / '.build'
CSC = Path(os.environ.get('WINDIR', 'C:/Windows')) / 'Microsoft.NET/Framework64/v4.0.30319/csc.exe'
PARTY = 'https://github.com/9001/copyparty/releases/download/v1.20.29/'
DEPS = {
    'copyparty.exe': (PARTY + 'copyparty.exe', '8f8b1d1b5a7a85d7b0621749e0acd9bce1578ae92c6e595bf8d17f95ae522d8b'),
    'copyparty.pyz': (PARTY + 'copyparty.pyz', '41c40c2e30a04c5b80a7c5d1a29440a1124787f81cba92aec7fb6c33867035d7'),
    'webview2.zip': ('https://api.nuget.org/v3-flatcontainer/microsoft.web.webview2/1.0.4370.26/microsoft.web.webview2.1.0.4370.26.nupkg',
                     '1c0dacac84b70109b3fd42f90c53a0ba942abc3a87590d7a4e0ccd86e4a06cf4')
}


def run(*args, **kwargs):
    subprocess.run([str(a) for a in args], cwd=ROOT, check=True, **kwargs)


def digest(path):
    return sha256(path.read_bytes()).hexdigest()


def fetch(name):
    path = CACHE / name
    url, expected = DEPS[name]
    if not path.is_file():
        CACHE.mkdir(parents=True, exist_ok=True)
        print('Downloading', name, flush=True)
        with urllib.request.urlopen(url, timeout=60) as response:
            data = response.read()
        if sha256(data).hexdigest() != expected:
            raise ValueError('Unexpected download hash: ' + name)
        path.write_bytes(data)
    if digest(path) != expected:
        raise ValueError('Invalid cached dependency: ' + name)
    return path


def windows(temp, test):
    stage = temp / 'payload'
    stage.mkdir()
    for name in ('copyparty.exe', 'copyparty.pyz'):
        shutil.copy2(fetch(name), stage / name)
    source = ROOT / 'windows'
    shutil.copy2(source / 'app.ico', stage)
    shutil.copy2(source / 'simple-head.html', stage)
    shutil.copy2(ROOT / 'licenses/Copyparty.txt', stage / 'Copyparty-LICENSE.txt')
    shutil.copy2(ROOT / 'THIRD_PARTY.md', stage)
    shutil.copy2(ROOT / 'LICENSE', stage)
    (stage / 'ui').mkdir()
    for name in ['index.html', 'app.js', 'app.css', 'desktop.js', 'desktop.css', 'icon.svg']:
        shutil.copy2(ROOT / 'ui' / name, stage / 'ui' / name)
    refs = ['System.Windows.Forms', 'System.Drawing', 'System.Management', 'System.Web.Extensions']
    args = ['/reference:' + name + '.dll' for name in refs]
    with zipfile.ZipFile(fetch('webview2.zip')) as archive:
        for component in ('Core', 'WinForms'):
            name = 'Microsoft.Web.WebView2.' + component + '.dll'
            (stage / name).write_bytes(archive.read('lib/net462/' + name))
            args.append('/reference:' + str(stage / name))
        (stage / 'WebView2Loader.dll').write_bytes(archive.read('runtimes/win-x64/native/WebView2Loader.dll'))
        for name in ('LICENSE.txt', 'NOTICE.txt'):
            (stage / ('WebView2-' + name)).write_bytes(archive.read(name))
    common = [CSC, '/nologo', '/platform:x64', '/codepage:65001', '/optimize+']
    gui = ['/target:winexe', '/win32icon:' + str(source / 'app.ico'), '/win32manifest:' + str(source / 'app.manifest')]
    run(*common, *gui, *args, '/out:' + str(stage / 'QingDrop.Host.exe'), source / 'Host.cs', source / 'Product.cs')
    payload = temp / 'payload.zip'
    with zipfile.ZipFile(payload, 'w', zipfile.ZIP_DEFLATED) as archive:
        for path in sorted(stage.rglob('*')):
            if path.is_file():
                archive.write(path, path.relative_to(stage).as_posix())
    result = OUT / f'QingDrop-Windows-{VERSION}.exe'
    run(*common, *gui, '/reference:System.Windows.Forms.dll', '/reference:System.IO.Compression.dll',
        '/reference:System.IO.Compression.FileSystem.dll', '/resource:' + str(payload) + ',payload.zip',
        '/out:' + str(result), source / 'Bootstrap.cs', source / 'Product.cs')
    if test:
        exe = stage / 'HostBehaviourTests.exe'
        run(*common, *args, '/target:exe', '/main:HostBehaviourTests', '/out:' + str(exe),
            source / 'Host.cs', ROOT / 'tests/HostBehaviourTests.cs')
        run(exe, temp / 'test-data', stage, sys.executable)
    return result


def android(temp, instrumentation=False):
    sdk = Path(os.environ['ANDROID_HOME'])
    jdk = Path(os.environ['JAVA_HOME']) / 'bin'
    tools = sdk / 'build-tools/36.0.0'
    android_jar = sdk / 'platforms/android-36/android.jar'
    source = ROOT / ('tests/android' if instrumentation else 'android')
    manifest = source / 'AndroidManifest.xml'
    if not instrumentation:
        version = ElementTree.parse(manifest).getroot().get('{http://schemas.android.com/apk/res/android}versionName')
        if version != ANDROID_VERSION:
            raise ValueError('Android versionName mismatch')
    for name in ('gen', 'classes', 'dex'):
        (temp / name).mkdir()
    res = temp / 'resources.zip'
    unsigned = temp / 'unsigned.apk'
    link = [tools / 'aapt2.exe', 'link', '-o', unsigned, '--manifest', manifest, '-I', android_jar]
    if instrumentation:
        sources = [source / 'ShareTest.java']
    else:
        run(tools / 'aapt2.exe', 'compile', '--dir', source / 'res', '-o', res)
        link.extend(['--java', temp / 'gen', res])
        sources = list((source / 'src').rglob('*.java'))
    run(*link)
    run(jdk / 'javac.exe', '-encoding', 'UTF-8', '--release', '8', '-Xlint:-options', '-classpath',
        android_jar, '-d', temp / 'classes', *sources, *(temp / 'gen').rglob('*.java'))
    jar = temp / 'classes.jar'
    run(jdk / 'jar.exe', 'cf', jar, '-C', temp / 'classes', '.')
    run(tools / 'd8.bat', '--lib', android_jar, '--min-api', '29', '--output', temp / 'dex', jar)
    with zipfile.ZipFile(unsigned, 'a', zipfile.ZIP_DEFLATED) as archive:
        for dex in (temp / 'dex').glob('*.dex'):
            archive.write(dex, dex.name)
    aligned = temp / 'aligned.apk'
    run(tools / 'zipalign.exe', '-f', '4', unsigned, aligned)
    env = os.environ.copy()
    key = env.get('WIFI_SIGN_KEY')
    if key:
        if not env.get('WIFI_SIGN_PASS') or not Path(key).is_file():
            raise ValueError('Release signing requires WIFI_SIGN_KEY and WIFI_SIGN_PASS')
    else:
        if env.get('WIFI_SIGN_PASS'):
            raise ValueError('Set WIFI_SIGN_KEY for release signing')
        key = BUILD / 'debug.jks'
        env['WIFI_SIGN_PASS'] = 'android'
        if not key.exists():
            run(jdk / 'keytool.exe', '-genkeypair', '-keystore', key, '-alias', 'wifishare',
                '-keyalg', 'RSA', '-keysize', '3072', '-validity', '3650', '-storepass:env', 'WIFI_SIGN_PASS',
                '-keypass:env', 'WIFI_SIGN_PASS', '-dname', 'CN=Local debug build', env=env)
    suffix = '' if os.getenv('WIFI_SIGN_KEY') else '-debug'
    result = OUT / ('QingDrop-tests.apk' if instrumentation else f'QingDrop-Android-{ANDROID_VERSION}{suffix}.apk')
    run(tools / 'apksigner.bat', 'sign', '--ks', key, '--ks-key-alias', 'wifishare', '--ks-pass',
        'env:WIFI_SIGN_PASS', '--key-pass', 'env:WIFI_SIGN_PASS', '--v4-signing-enabled', 'false', '--out',
        result, aligned, env=env)
    run(tools / 'apksigner.bat', 'verify', '--print-certs', result)
    return result


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('target', choices=['windows', 'android', 'both', 'instrumentation'], nargs='?', default='both')
    parser.add_argument('--test', action='store_true', help='Run Windows tests on isolated data')
    opt = parser.parse_args()
    OUT.mkdir(exist_ok=True)
    BUILD.mkdir(exist_ok=True)
    files = []
    if opt.target in ('windows', 'both'):
        with tempfile.TemporaryDirectory(dir=BUILD) as temp:
            files.append(windows(Path(temp), opt.test))
    if opt.target in ('android', 'both', 'instrumentation'):
        with tempfile.TemporaryDirectory(dir=BUILD) as temp:
            files.append(android(Path(temp), opt.target == 'instrumentation'))
    for path in files:
        print(digest(path), path.name)
