"""API 33 emulator test. No ARM64, game or private keys on this runner."""
import os
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path
import re

id = "io.github.russianranger.exile4android.debug"
out = Path("smoke")
out.mkdir(exist_ok=True)

def adb(*args):
    return subprocess.check_output(["adb",*args],timeout=80)

def save(name):
    (out/(name+".png")).write_bytes(adb("exec-out","screencap","-p"))

def find(text):
    deadline=time.monotonic()+40
    while time.monotonic()<deadline:
        try:
            adb("shell","uiautomator","dump","/sdcard/e4.xml")
            xml=adb("exec-out","cat","/sdcard/e4.xml")
            (out/"screen.xml").write_bytes(xml)
            root=ET.fromstring(xml)
            for t in root.iter("node"):
                if t.attrib.get("text","").casefold()==text.casefold():
                    x,y,r,b=map(int,re.findall(r"\d+",t.attrib["bounds"]))
                    return str((x+r)//2),str((y+b)//2)
        except (ET.ParseError,subprocess.CalledProcessError):
            pass
        time.sleep(.4)
    raise RuntimeError("UI did not expose "+text)

def click(name):
    adb("shell","input","tap",*find(name))
    time.sleep(.7)

def install(flavor):
    apk=next(Path("app/build/outputs/apk",flavor,"debug").glob("*.apk"))
    result=adb("install","-r","-g",str(apk))
    if b"Success" not in result: raise RuntimeError(result)
    print(adb("shell","am","start","-n",id+"/io.github.russianranger.exile4android.Home"))
    find("Open setup")

try:
    adb("shell","wm","size","1080x1920")
    adb("shell","wm","density","390")
    adb("shell","settings","put","system","accelerometer_rotation","0")
    adb("shell","settings","put","system","user_rotation","1")
    adb("shell","wm","dismiss-keyguard")
    adb("shell","input","keyevent","KEYCODE_HOME")
    time.sleep(7)
    install("first")
    find("Windows runtime");save("home")
    click("Setup");find("Local server   ·   Setup required");save("setup")
    click("Backups");click("Create profile");find("Test checkpoint 0")
    click("Snapshot");find("Restore");click("Advance");find("Test checkpoint 1")
    save("before-update")
    adb("shell","am","force-stop",id)
    install("update")
    find("Foundation  0.1.1")
    click("Backups");find("Test checkpoint 1");click("Restore");click("Continue")
    find("Test checkpoint 0");save("restored")
    click("Roll back");click("Continue");find("Test checkpoint 1")
    click("Diagnostics");find("Export diagnostics");save("diagnostics")
    print("API 33 debug upgrade retained checkpoint and snapshot. Paired restore and rollback passed.")
finally:
    save("last")
    (out/"crash.txt").write_bytes(adb("logcat","-b","crash","-d","-t","100"))
    (out/"launch.txt").write_bytes(adb("logcat","-d","-t","1000","ActivityTaskManager:I","ActivityManager:I","AndroidRuntime:E","WindowManager:W","*:S"))
