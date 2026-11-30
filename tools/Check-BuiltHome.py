#!/usr/bin/env python3
"""Ensure the APK version matches the integrated source, including incremental builds."""
import argparse
import hashlib
import zipfile
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('tree',type=Path)
    parser.add_argument('out',type=Path)
    args=parser.parse_args()
    manifest=ET.parse(args.tree/'vendor/contour/home/AndroidManifest.xml').getroot()
    android='{http://schemas.android.com/apk/res/android}'
    expected=(manifest.attrib['package'],manifest.attrib[android+'versionCode'],manifest.attrib[android+'versionName'])
    apk=args.out/'target/product/fajita/system/product/priv-app/ContourHome/ContourHome.apk'
    if not apk.is_file(): apk=args.out/'target/product/fajita/system/product/app/ContourHome/ContourHome.apk'
    result=subprocess.run([str(args.tree/'prebuilts/sdk/tools/linux/bin/aapt2'),'dump','badging',str(apk)],capture_output=True,text=True,check=True)
    match=re.search(r"^package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'",result.stdout,re.MULTILINE)
    actual=match.groups() if match else None
    if actual!=expected:
        parser.exit(1,f'APK/source mismatch: expected {expected}, found {actual}. Do not install or release this artifact.\n')
    native = args.tree/'vendor/contour/home/native/arm64-v8a/libglitchos_dialog.so'
    if native.is_file():
        name = 'lib/arm64-v8a/libglitchos_dialog.so'
        with zipfile.ZipFile(apk) as archive:
            info = archive.getinfo(name)
            if (info.compress_type != zipfile.ZIP_STORED or
                    hashlib.sha256(archive.read(info)).digest() != hashlib.sha256(native.read_bytes()).digest()):
                parser.exit(1, 'Packaged ARM64 runtime differs from the verified library.\n')
            archive.getinfo('assets/dialog-licenses/llama.cpp.txt')
    print(f'APK_VERSION_VERIFIED: {expected[0]} {expected[2]} (code {expected[1]})')

if __name__=='__main__':main()
