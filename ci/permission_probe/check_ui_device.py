"""Exercise real Settings switches and permission dialogs for the diagnostic package only."""
import argparse
import json
from pathlib import Path
import re
import shlex
import subprocess
import time
import xml.etree.ElementTree as ET

ROOT=Path(__file__).resolve().parents[2]
PACKAGE='io.github.isxlan0.permissionprobe'


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial',required=True)
    parser.add_argument('--users',type=int,nargs='+',choices=(0,999,998,997,996,995,994),default=(0,999,998,997,996,995,994))
    args=parser.parse_args();adb=['adb','-s',args.serial]
    output=ROOT/'build/permission-probe/live-ui';output.mkdir(parents=True,exist_ok=True)

    def shell(command,root=False):
        result=subprocess.run(adb+['shell','su -c '+shlex.quote(command) if root else command],
                              capture_output=True,text=True,encoding='utf-8',errors='replace',timeout=35)
        if result.returncode:raise RuntimeError(result.stdout+result.stderr)
        return result.stdout

    def launch(user,extra=''):
        shell(f'am start -W --user {user} -f 0x10008000 -a android.intent.action.MAIN -c android.intent.category.LAUNCHER '
              f'-n {PACKAGE}/.ProbeActivity --ez android.intent.extra.xspace_userid_selected true '
              f'--ei android.intent.extra.picked_user_id {user} '+extra)

    def nodes(label,ready):
        result=[]
        for _ in range(10):
            shell('rm -f /data/local/tmp/miapp-permission-ui.xml')
            shell('uiautomator dump /data/local/tmp/miapp-permission-ui.xml')
            try:xml=shell('cat /data/local/tmp/miapp-permission-ui.xml')
            except RuntimeError:continue
            (output/(label+'.xml')).write_text(xml,encoding='utf-8')
            result=list(ET.fromstring(xml).iter('node'))
            if ready(result):return result
            time.sleep(.5)
        return result

    def tap(node):
        x1,y1,x2,y2=map(int,re.findall(r'\d+',node.get('bounds')))
        shell(f'input tap {(x1+x2)//2} {(y1+y2)//2}')

    def fresh(user):
        shell(f'am force-stop --user {user} {PACKAGE}',True)
        time.sleep(1)
        shell(f'rm -f /data/user/{user}/{PACKAGE}/files/report.json',True)
        launch(user)
        for attempt in range(60):
            try:
                data=json.loads(shell(f'cat /data/user/{user}/{PACKAGE}/files/report.json',True))
                if data['user']==user:return data
            except (RuntimeError,json.JSONDecodeError):pass
            if attempt==25:launch(user)
            time.sleep(.3)
        raise RuntimeError(f'Missing app report for {user}')

    def modes():
        return {str(user):shell(f'cmd appops get --user {user} {PACKAGE} MANAGE_EXTERNAL_STORAGE',True).strip()
                for user in (0,999,998,997,996,995,994)}

    results=json.loads((output/'results.json').read_text(encoding='utf-8')) if (output/'results.json').exists() else {}
    subprocess.run(adb+['install','--user','0','-r',str(ROOT/'dist/permission-probe.apk')],check=True)
    for user in (999,998,997,996,995,994):shell(f'pm install-existing --user {user} {PACKAGE}',True)
    def switch_ready(ns):return any(n.get('resource-id')=='com.android.settings:id/switchWidget' for n in ns)
    # Reset this one test package to make before/after identity assertions unambiguous.
    for user in (0,999,998,997,996,995,994):
        shell(f'cmd appops set --uid --user {user} {PACKAGE} MANAGE_EXTERNAL_STORAGE default',True)
        shell(f'cmd appops set --user {user} {PACKAGE} MANAGE_EXTERNAL_STORAGE default',True)
    for user in args.users:
        launch(user,'--es settings android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION')
        switch=next((n for n in nodes(f'all-files-before-{user}',switch_ready) if n.get('resource-id')=='com.android.settings:id/switchWidget'),None)
        if switch is None or switch.get('checked')!='false':raise AssertionError(f'All-files Settings missing for {user}')
        tap(switch);time.sleep(.3);allowed=modes()
        for other,state in allowed.items():
            if ('Uid mode: MANAGE_EXTERNAL_STORAGE: allow' in state)!=(int(other)==user):
                raise AssertionError(f'Wrong permission UID: target {user}, actual {other}: {state}')
        report=fresh(user)
        if not report['special']['allFiles'] or not report['files'].get('ownerDocumentRead',False):
            raise AssertionError(f'UI grant did not allow actual document read for {user}')
        results[str(user)]={'allFilesUiGrant':True,'uidIsolation':True,'directDocumentRead':True,'appOps':allowed}
        launch(user,'--es settings android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION')
        switch=next(n for n in nodes(f'all-files-allowed-{user}',switch_ready) if n.get('resource-id')=='com.android.settings:id/switchWidget')
        if switch.get('checked')!='true':raise AssertionError('UI did not retain grant')
        tap(switch);report=fresh(user)
        if report['special']['allFiles'] or report['files'].get('ownerDocumentRead',False):raise AssertionError('UI revoke did not revoke file access')
        results[str(user)]['allFilesUiRevoke']=True
        shell(f'pm revoke --user {user} {PACKAGE} android.permission.CAMERA',True)
        shell(f'pm clear-permission-flags --user {user} {PACKAGE} android.permission.CAMERA user-set user-fixed',True)
        launch(user,'--es request android.permission.CAMERA')
        dialog=nodes(f'camera-{user}',lambda ns:any(n.get('text')=='仅在使用中允许' for n in ns))
        allow=next((n for n in dialog if n.get('text')=='仅在使用中允许'),None)
        if allow is None:raise AssertionError(f'Camera runtime dialog missing for {user}')
        tap(allow);report=fresh(user)
        if not any(p['permission']=='android.permission.CAMERA' and p['granted'] for p in report['permissions']):raise AssertionError('Camera UI grant failed')
        results[str(user)]['cameraDialogAndGrant']=True
        # Leave the diagnostic app ready for another manual permission prompt.
        shell(f'pm revoke --user {user} {PACKAGE} android.permission.CAMERA',True)
        shell(f'pm clear-permission-flags --user {user} {PACKAGE} android.permission.CAMERA user-set user-fixed',True)
        (output/'results.json').write_text(json.dumps(results,ensure_ascii=False,indent=2),encoding='utf-8')
        print(f'PASS user {user}: actual Settings page, isolated UID toggle, document read/revoke, camera dialog/grant',flush=True)


if __name__=='__main__':main()
