#!/usr/bin/env python3
"""Build a signed personal APK and publish it to the companion update directory."""
import hashlib, json, os, pathlib, secrets, subprocess
root = pathlib.Path(__file__).resolve().parent.parent
local = root / '.local'
local.mkdir(mode=0o700, exist_ok=True)
password_file = local/'signing-password'
keystore = local/'still.jks'
if not password_file.exists():
    password_file.write_text(secrets.token_hex(32)); password_file.chmod(0o600)
env = dict(os.environ, STILL_STORE_PASSWORD=password_file.read_text().strip(), STILL_KEYSTORE=str(keystore))
if not keystore.exists():
    subprocess.run(['keytool','-genkeypair','-keystore',str(keystore),'-storepass:env','STILL_STORE_PASSWORD','-keypass:env','STILL_STORE_PASSWORD','-alias','still','-keyalg','RSA','-keysize','3072','-validity','10000','-dname','CN=Still Personal'],env=env,check=True)
    keystore.chmod(0o600)
subprocess.run([str(root/'android/gradlew'),'-p',str(root/'android'),':app:assembleRelease','--console=plain'],env=env,check=True)
out = root/'android/app/build/outputs/apk/release'
metadata = json.loads((out/'output-metadata.json').read_text())
item = metadata['elements'][0]
apk = (out/item['outputFile']).read_bytes()
release = local/'releases'; release.mkdir(exist_ok=True)
(release/'still.apk.tmp').write_bytes(apk); (release/'still.apk.tmp').replace(release/'still.apk')
manifest = {'versionCode': item['versionCode'], 'versionName': item['versionName'], 'applicationId': metadata['applicationId'], 'sha256': hashlib.sha256(apk).hexdigest()}
(release/'latest.json.tmp').write_text(json.dumps(manifest)); (release/'latest.json.tmp').replace(release/'latest.json')
print('Published signed APK:',release/'still.apk')
print('Keep .local/still.jks and .local/signing-password backed up privately: future updates must use the same key.')
