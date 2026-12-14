"""Run only on a disposable emulator. No network share or existing user data is used."""
from pathlib import Path
import json
import os
import secrets
import socket
import subprocess
import sys
import tempfile
import time
import urllib.request
import uuid

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
import build

serial = sys.argv[1]
if not serial.startswith("emulator-"):
    raise SystemExit('Supply an isolated Android emulator serial')
adb = [str(Path(os.environ['ANDROID_HOME'])/'platform-tools/adb.exe'), '-s', serial]
base = 'local.wifishare.app'
if subprocess.check_output(adb + ['shell','getprop','ro.kernel.qemu']).strip() != b'1':
    raise SystemExit('Expected an Android emulator')
apk = Path(sys.argv[2]).resolve() if len(sys.argv) > 2 else ROOT/'dist'/f'QingDrop-Android-{build.ANDROID_VERSION}-debug.apk'
for path in (apk, ROOT/'dist/QingDrop-tests.apk'):
    subprocess.run(adb+['install','--no-incremental','-r',str(path)],check=True, timeout=50)
with tempfile.TemporaryDirectory(dir=build.BUILD) as temp:
    sandbox = Path(temp)
    password = secrets.token_hex(5)
    with socket.socket() as s:
        s.bind(('127.0.0.1',0))
        port = s.getsockname()[1]
    for folder in ('shared','texts','ui'):
        (sandbox/folder).mkdir()
    sample = '传输 ' + uuid.uuid4().hex + '.bin'
    (sandbox/'shared'/sample).write_bytes(bytes(range(256)) * 49152)
    for name in ['app.js','desktop.js','index.html','app.css','desktop.css','icon.svg']:
        (sandbox/'ui'/name).write_bytes((ROOT/'ui'/name).read_bytes())
    meta = dict(app='wifishare', id=uuid.uuid4().hex, passwordRequired=True, name='Test PC')
    (sandbox/'ui/device.json').write_text(json.dumps(meta))
    config = sandbox/'server.conf'
    config.write_text(f'''[global]
  i: 127.0.0.1
  p: {port}
  ipa: 127.0.0.1/32
  usernames
  http-only
  no-dav
  no-thumb
  no-mtag-ff
  no-ansi
  ses-db: {sandbox/'sessions.db'}
  hist: {sandbox/'hist'}

[accounts]
  phone: {password}
[/]
  {sandbox/'shared'}
  accs:
    rw: phone
[/_text]
  {sandbox/'texts'}
  accs:
    rw: phone
[/_ui]
  {sandbox/'ui'}
  accs:
    r: *
''', encoding='utf-8')
    server = subprocess.Popen([sys.executable, build.fetch('copyparty.pyz'), '-c', config],
                              cwd=sandbox, stdout=subprocess.DEVNULL, stderr=subprocess.STDOUT)
    try:
        for _ in range(50):
            try:
                opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
                with opener.open(f'http://127.0.0.1:{port}/_ui/device.json', timeout=1) as r:
                    if json.load(r) == meta: break
            except OSError:
                time.sleep(.2)
        else:
            raise RuntimeError("Loopback test share did not launch")
        output = subprocess.run(adb+['shell','am','instrument','-w','-e','server',f'http://10.0.2.2:{port}',
            '-e','password',password,'local.wifishare.tests/local.wifishare.tests.ShareTest'],
            timeout=95, capture_output=True).stdout.decode('utf-8','replace')
        print(output.replace(password,'<test-only>'))
        if 'result=PASS' not in output or not list((sandbox/'texts').glob('*.txt')):
            raise RuntimeError("Android smoke test failed")
    finally:
        server.terminate()
        server.wait(10)
