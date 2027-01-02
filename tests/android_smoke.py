"""Emulator test for the isolated API 33 variants or the two verified ARM64 releases."""
import io
import json
import zipfile
import os
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path
import re

signed = os.environ.get("E4_SIGNED") == "1"
# The fixture for the older version, then the version under test.
codes = re.findall(r"versionCode (\d+); versionName '([^']+)'", Path("app/build.gradle").read_text())
versions = dict(zip(("first","update"), codes, strict=True))
id = "io.github.russianranger.exile4android" + ("" if signed else ".debug")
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
        except ET.ParseError:
            pass
        except subprocess.CalledProcessError as err:
            if subprocess.run(["adb","get-state"],capture_output=True).returncode:
                raise RuntimeError("Emulator disconnected while looking for "+text) from err
        time.sleep(.4)
    save("failed")
    raise RuntimeError("UI did not expose "+text)

def reach(text):
    """Scrolls the page down until the text is on it."""
    for _ in range(7):
        try:
            adb("shell","uiautomator","dump","/sdcard/e4.xml")
            names=[t.attrib.get("text","").casefold() for t in ET.fromstring(adb("exec-out","cat","/sdcard/e4.xml")).iter("node")]
            if text.casefold() in names:return
        except (ET.ParseError,subprocess.CalledProcessError):
            continue
        adb("shell","input","swipe","1300","800","1300","300","400")
        time.sleep(.5)
    raise RuntimeError("Scrolling did not reveal "+text)

def click(name):
    adb("shell","input","tap",*find(name))
    time.sleep(.7)

def install(flavor):
    if signed:
        apk=Path("verified",f"Exile4Android-{versions[flavor][1]}-arm64.apk")
    else:
        apk=next(Path("app/build/outputs/apk",flavor,"debug").glob("*.apk"))
    result=adb("install","-r","-g",str(apk))
    if b"Success" not in result: raise RuntimeError(result)
    print(adb("shell","am","start","-n",id+"/io.github.russianranger.exile4android.Home"))
    find("Open setup")

def exported():
    """Saves a report with the system's file picker, and opens it."""
    click("Export diagnostics")
    click("Save")
    find("Diagnostics exported")
    # /sdcard is a symlink, so search inside it. This emulator is fresh and disposable.
    for _ in range(10):
        found=adb("shell","cd /sdcard && { find . -maxdepth 6 -type f -name 'Exile4Android-diagnostics-*' 2>/dev/null || true; }").decode().splitlines()
        if found:break
        time.sleep(.5)
    assert len(found)==1 and re.fullmatch(r"[.]/[A-Za-z0-9_ /-]+(?:[.]zip)?",found[0]), found
    # As one argument, because adb escapes the quotes of several.
    return zipfile.ZipFile(io.BytesIO(adb("exec-out","cat '/sdcard/"+found[0][2:]+"'")))

def recovery():
    adb("shell","wm","size","1080x1920")
    adb("shell","wm","density","390")
    adb("shell","settings","put","system","accelerometer_rotation","0")
    adb("shell","settings","put","system","user_rotation","1")
    adb("shell","wm","dismiss-keyguard")
    adb("shell","input","keyevent","KEYCODE_HOME")
    time.sleep(7)
    install("first")
    find("Path of Exile");save("home")
    click("Setup");find("1   Local server   ·   Setup required");save("setup")
    click("Backups");find("Your characters");click("Create profile");find("Test checkpoint 0")
    click("Snapshot");find("Snapshot verified");click("Advance");find("Test checkpoint 1")
    save("before-update")
    adb("shell","am","force-stop",id)
    install("update")
    find("Version  "+versions["update"][1])
    click("Backups");find("Test checkpoint 1");reach("Restore");click("Restore");click("Continue");find("Latest snapshot restored")
    click("Backups");find("Test checkpoint 0");save("restored")
    click("Roll back");click("Continue");find("Test checkpoint 1")
    click("Diagnostics");find("Export diagnostics");save("diagnostics")
    sdk=int(adb("shell","getprop","ro.build.version.sdk").decode().strip())
    print("API", sdk, "signed" if signed else "debug",
          "upgrade retained checkpoint and snapshot. Paired restore and rollback passed.")
    if signed:
        with exported() as z:
            assert z.testzip() is None and sorted(z.namelist())==["device.json","stages.txt"]
            device=json.loads(z.read("device.json"))
            assert device["testStep"]==1 and device["versionCode"]==int(versions["update"][0]) and device["sdk"]==sdk
            history=z.read("stages.txt").decode()
            for op in ["advance","backup","restore","rollback"]:
                assert op+" · OK" in history
            for marker in ["/data/","/storage/","auth.db","characters.db","content://"]:
                assert marker not in history
            print("Verified exported diagnostic archive, recorded version, stages, checkpoint and privacy checks.")

def evidence():
    if subprocess.run(["adb","get-state"],capture_output=True).returncode:
        (out/"disconnected.txt").write_text("ADB lost the hosted emulator during the UI test.")
    else:
        save("last")
        (out/"crash.txt").write_bytes(adb("logcat","-b","crash","-d","-t","100"))
        (out/"launch.txt").write_bytes(adb("logcat","-d","-t","1000","ActivityTaskManager:I","ActivityManager:I","AndroidRuntime:E","WindowManager:W","*:S"))

if __name__ == "__main__":
    try:
        recovery()
    finally:
        evidence()
