#!/usr/bin/env python3
"""Host checks; not a substitute for a device alarm/OTA test."""
import argparse
from pathlib import Path
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET

ROOT=Path(__file__).resolve().parents[1]
MODULE=ROOT/'vendor/contour/home'
SRC=MODULE/'src/app/contouros/home'
ANDROID='{http://schemas.android.com/apk/res/android}'
PERMISSIONS={
    'android.permission.ACCESS_NETWORK_STATE',
    'android.permission.ACCESS_NOTIFICATION_POLICY',
    'android.permission.ACCESS_WIFI_STATE',
    'android.permission.BIND_APPWIDGET',
    'android.permission.BLUETOOTH_CONNECT',
    'android.permission.BLUETOOTH_PRIVILEGED',
    'android.permission.CHANGE_COMPONENT_ENABLED_STATE',
    'android.permission.CHANGE_WIFI_STATE',
    'android.permission.DELETE_PACKAGES',
    'android.permission.FOREGROUND_SERVICE',
    'android.permission.FOREGROUND_SERVICE_MICROPHONE',
    'android.permission.INTERNET',
    'android.permission.INSTALL_PACKAGES',
    'android.permission.PACKAGE_USAGE_STATS',
    'android.permission.POST_NOTIFICATIONS',
    'android.permission.POWER_SAVER',
    'android.permission.READ_PHONE_STATE',
    'android.permission.RECEIVE_BOOT_COMPLETED',
    'android.permission.RECORD_AUDIO',
    'android.permission.REQUEST_DELETE_PACKAGES',
    'android.permission.SCHEDULE_EXACT_ALARM',
    'android.permission.SYSTEM_ALERT_WINDOW',
    'android.permission.VIBRATE',
    'android.permission.WAKE_LOCK',
    'android.permission.WRITE_MEDIA_STORAGE',
    'android.permission.WRITE_SECURE_SETTINGS',
    'android.permission.WRITE_SETTINGS',
    'com.android.alarm.permission.SET_ALARM',
}
SDK_TESTS={'DialogPromptTest','ChoiceProfileTest','CloudPrivacyTest','CacheTrimProviderTest','ProviderKeyTest'}

def run(args):
    subprocess.run([str(a) for a in args],check=True)

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--android-jar',type=Path)
    parser.add_argument('--build-tools',type=Path)
    parser.add_argument('--output',type=Path)
    args=parser.parse_args()
    for path in MODULE.rglob('*.xml'): ET.parse(path)
    manifest=ET.parse(MODULE/'AndroidManifest.xml').getroot()
    permissions={n.attrib[ANDROID+'name'] for n in manifest.findall('uses-permission')}
    assert permissions==PERMISSIONS,permissions
    app=manifest.find('application')
    assert ANDROID+'usesCleartextTraffic' not in app.attrib
    assert app.get(ANDROID+'networkSecurityConfig')=='@xml/network_security_config'
    policy=ET.parse(MODULE/'res/xml/network_security_config.xml').getroot()
    assert policy.find('base-config').get('cleartextTrafficPermitted')=='false'
    exceptions=policy.findall('.//domain-config')
    assert len(exceptions)==1 and exceptions[0].get('cleartextTrafficPermitted')=='true'
    domains=exceptions[0].findall('domain')
    assert all(d.get('includeSubdomains')=='false' for d in domains)
    assert {d.text for d in domains}=={'localhost','127.0.0.1','::1','[::1]','192.168.1.2'}
    entries=[n for n in app if n.get(ANDROID+'name')=='.HomeSettingsActivity'
             or n.get(ANDROID+'targetActivity')=='.HomeSettingsActivity']
    assert len(entries)==13 and sum(n.tag=='activity-alias' for n in entries)==12
    for n in entries:
        assert n.get(ANDROID+'exported')=='true' and n.get(ANDROID+'permission')=='android.permission.WRITE_SECURE_SETTINGS',n.attrib
    print('PASS: 13 Settings entry points require WRITE_SECURE_SETTINGS, no global HTTP or wildcard domains',flush=True)
    for n in app:
        if n.tag not in ('activity','service','receiver'):continue
        name=n.attrib[ANDROID+'name'].lstrip('.')
        assert (SRC/(name+'.java')).is_file(),name
        if name in ('HomeActivity','HomeSettingsActivity'):
            assert n.attrib.get(ANDROID+'exported')=='true',name
        elif name in ('QuietTile','ShowScreenTile'):
            assert n.attrib.get(ANDROID+'exported')=='true' and n.attrib.get(ANDROID+'permission')=='android.permission.BIND_QUICK_SETTINGS_TILE',name
        elif name=='CareListener':
            assert n.attrib.get(ANDROID+'exported')=='true' and n.attrib.get(ANDROID+'permission')=='android.permission.BIND_NOTIFICATION_LISTENER_SERVICE',name
        elif name in ('ChoiceWizardActivity','CareReceiver'):
            assert n.attrib.get(ANDROID+'exported')=='true' and n.attrib.get(ANDROID+'permission')=='android.permission.WRITE_SECURE_SETTINGS',name
        elif name=='GlitchVpnService':
            assert n.attrib.get(ANDROID+'exported')=='true' and n.attrib.get(ANDROID+'permission')=='android.permission.BIND_VPN_SERVICE',name
        else:
            assert n.attrib.get(ANDROID+'exported')=='false',name
    print('PASS: XML, components, declared capabilities',flush=True)
    with tempfile.TemporaryDirectory(prefix='glitchos-test-') as temp:
        test=Path(temp)
        compiler=['javac'] if shutil.which('javac') else ['java','com.sun.tools.javac.Main']
        flags=['-source','8','-target','8','-Xlint:-options','-encoding','UTF-8']
        units=[SRC/(n+'.java') for n in ['TileSpec','TilePacking','OfflineCommand','PresenceMode','AssistantCue','GlitchSchedule','CharacterMood','MiniJson','ToolCatalog','CarePolicy','FinderPolicy','ReplyParagraphs','AppListFilter','AgePolicy','PerformancePolicy','VpnPolicy','WidgetCatalog','ActionQuoteGuard','MyataGamesEngine','DndCommand','SleepPattern','MeetingPlan','PlanRules','CareSources','RouteEstimate','PersonalNotes','NoteStore','ConversationRules','ModelCatalog','VerificationCodes','ScreenCaptureFiles','MintRootTransition']]
        pure_tests=[p for p in sorted((ROOT/'tests/app/contouros/home').glob('*Test.java')) if p.stem not in SDK_TESTS]
        run(compiler+flags+['-d',test]+units+pure_tests)
        for name in ['TilePackingTest','OfflineCommandTest','PresenceModeTest','AssistantCueTest','GlitchScheduleTest','CharacterMoodTest','AgentToolsTest','CarePolicyTest','FinderPolicyTest','AppListFilterTest','AgePolicyTest','PerformancePolicyTest','VpnPolicyTest','WidgetCatalogTest','ActionQuoteGuardTest','ReplyParagraphsTest','MyataGamesEngineTest','CareSourcesTest','MeetingPlanTest','SleepPatternTest','RouteEstimateTest','PersonalNotesTest','ModelCatalogTest','ScreenPrivacyTest','MintRootTransitionTest']:
            run(['java','-cp',test,'app.contouros.home.'+name])
        run(['java','-cp',test,'app.contouros.home.DndCommandTest',ROOT/'tests/fixtures/dnd-cases.tsv'])
        run(compiler+['-encoding','UTF-8','-d',test,ROOT/'tests/SourceSyntaxCheck.java'])
        run(['java','-cp',test,'SourceSyntaxCheck']+sorted(SRC.glob('*.java')))
    run(['python3','-m','unittest','discover','-s',ROOT/'tests','-p','test_*.py'])
    if args.android_jar or args.build_tools:
        if not args.android_jar or not args.build_tools:parser.error('Supply both SDK paths')
        build=(args.output or ROOT/'build/host-check').resolve()
        for folder in ['generated','dex']: (build/folder).mkdir(parents=True,exist_ok=True)
        aapt=args.build_tools/'aapt2' if (args.build_tools/'aapt2').is_file() else args.build_tools/'bin/aapt2'
        d8=args.build_tools/'lib/d8.jar' if (args.build_tools/'lib/d8.jar').is_file() else args.build_tools.parent/'lib/d8.jar'
        jar=args.android_jar
        run([aapt,'compile','--dir',MODULE/'res','-o',build/'resources.zip'])
        run([aapt,'link','-o',build/'resources.apk','-I',jar,'--manifest',MODULE/'AndroidManifest.xml','--java',build/'generated','-R',build/'resources.zip','--min-sdk-version','31','--target-sdk-version','35','--auto-add-overlay'])
        sources=sorted(SRC.glob('*.java'))+sorted((build/'generated').rglob('*.java'))
        # Compile into an empty directory so removed Java sources cannot leak into a later DEX.
        with tempfile.TemporaryDirectory(prefix='javac-', dir=build) as classes:
            run(compiler+flags+['-classpath',jar,'-d',classes]+sources)
            run(['java','sun.tools.jar.Main','--create','--file',build/'classes.jar','-C',classes,'.'])
        run(['java','-cp',d8,'com.android.tools.r8.D8','--lib',jar,'--min-api','31','--output',build/'dex',build/'classes.jar'])
        with tempfile.TemporaryDirectory(prefix='sdk-tests-', dir=build) as sdk_test_dir:
            sdk_cp=f"{build/'classes.jar'}:{jar}"
            sdk_test_files=[ROOT/'tests/app/contouros/home'/(n+'.java') for n in sorted(SDK_TESTS)]
            run(compiler+flags+['-classpath',sdk_cp,'-d',sdk_test_dir]+sdk_test_files)
            for name in sorted(SDK_TESTS):
                run(['java','-cp',f"{sdk_test_dir}:{sdk_cp}",'app.contouros.home.'+name])
        print('PASS: Android 35 resources, Java type check, SDK unit tests and D8. Device/Soong tests still required.',flush=True)

if __name__=='__main__':main()
