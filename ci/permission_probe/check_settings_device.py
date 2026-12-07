"""Open each special-access entry from each existing diagnostic app and record the actual UI."""
import argparse
import json
from pathlib import Path
import shlex
import subprocess
import time
import xml.etree.ElementTree as ET

ROOT=Path(__file__).resolve().parents[2]
PACKAGE='io.github.isxlan0.permissionprobe'
ACTIONS={
    'all-files':'android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION',
    'overlay':'android.settings.action.MANAGE_OVERLAY_PERMISSION',
    'write-settings':'android.settings.action.MANAGE_WRITE_SETTINGS',
    'unknown-sources':'android.settings.MANAGE_UNKNOWN_APP_SOURCES',
    'usage':'android.settings.USAGE_ACCESS_SETTINGS',
    'alarms':'android.settings.REQUEST_SCHEDULE_EXACT_ALARM',
    'fullscreen':'android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT',
    'notification-policy':'android.settings.NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS',
    'battery':'android.settings.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS',
    'app-details':'android.settings.APPLICATION_DETAILS_SETTINGS',
}
TITLES={
    'all-files':'所有文件访问权限', 'overlay':'显示在其他应用的上层',
    'write-settings':'可修改系统设置', 'unknown-sources':'安装未知应用',
    'usage':'有权访问应用使用情况数据的应用', 'alarms':'闹钟和提醒',
    'fullscreen':'全屏通知', 'notification-policy':'模式访问权限', 'battery':'省电策略',
    'app-details':'应用信息',
}


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial',required=True)
    parser.add_argument('--users',nargs='+',type=int,choices=(0,999,998,997,996,995,994),default=(0,999,998,997,996,995,994))
    parser.add_argument('--entries',nargs='+',choices=ACTIONS,default=list(ACTIONS))
    args=parser.parse_args();adb=['adb','-s',args.serial]
    output=ROOT/'build/permission-probe/settings-ui';output.mkdir(parents=True,exist_ok=True)
    def shell(command,root=False):
        result=subprocess.run(adb+['shell','su -c '+shlex.quote(command) if root else command],capture_output=True,text=True,encoding='utf-8',errors='replace',timeout=40)
        if result.returncode:raise RuntimeError(result.stdout+result.stderr)
        return result.stdout
    results=json.loads((output/'results.json').read_text(encoding='utf-8')) if (output/'results.json').exists() else {}
    for user in args.users:
        current=results.setdefault(str(user),{})
        for name in args.entries:
            # CLEAR_TASK creates a new probe activity; no process stop is needed
            # for this read-only entry check and can race the following launch.
            shell(f'rm -f /data/user/{user}/{PACKAGE}/files/report.json',True)
            shell(f'am start -W --user {user} -f 0x10008000 -a android.intent.action.MAIN -c android.intent.category.LAUNCHER '
                  f'-n {PACKAGE}/.ProbeActivity --ez android.intent.extra.xspace_userid_selected true '
                  f'--ei android.intent.extra.picked_user_id {user} --es settings {ACTIONS[name]}')
            nodes=[];events=[];xml='<hierarchy/>'
            for _ in range(8):
                shell('rm -f /data/local/tmp/miapp-settings-smoke.xml')
                shell('uiautomator dump /data/local/tmp/miapp-settings-smoke.xml')
                try:
                    xml=shell('cat /data/local/tmp/miapp-settings-smoke.xml')
                    nodes=list(ET.fromstring(xml).iter('node'))
                    report=json.loads(shell(f'cat /data/user/{user}/{PACKAGE}/files/report.json',True))
                    events=report.get('events',[])
                except (RuntimeError,json.JSONDecodeError):continue
                if events or any(TITLES[name] in n.get('text','') and n.get('package') in ('com.android.settings','com.miui.securitycenter') for n in nodes):break
                time.sleep(.3)
            (output/f'{user}-{name}.xml').write_text(xml,encoding='utf-8')
            current[name]={'settingsVisible':any(TITLES[name] in n.get('text','') and n.get('package') in ('com.android.settings','com.miui.securitycenter') for n in nodes),
                           'events':events,'texts':[n.get('text') for n in nodes if n.get('text')]}
            (output/'results.json').write_text(json.dumps(results,ensure_ascii=False,indent=2),encoding='utf-8')
            print(f'{user} {name}: '+json.dumps(current[name],ensure_ascii=False),flush=True)


if __name__=='__main__':main()
