"""Black-box smoke test of the published APK on a clean Android emulator."""
import pathlib
import re
import subprocess
import time
import xml.etree.ElementTree as ET

OUT = pathlib.Path("qa-output")
def adb(*args):
    return subprocess.check_output(["adb", *args], timeout=35)
def tree():
    adb("shell", "uiautomator", "dump", "/sdcard/qa.xml")
    return adb("shell", "cat", "/sdcard/qa.xml")
def nodes(data):
    return list(ET.fromstring(data).iter("node"))
def find(labels, timeout=35):
    until = time.monotonic() + timeout
    while time.monotonic() < until:
        try:
            for n in nodes(tree()):
                if any(n.attrib.get(k, "").strip() in labels for k in ("text", "content-desc")):
                    return n
        except (ET.ParseError, subprocess.SubprocessError):
            pass
        time.sleep(1)
    raise AssertionError(f"Missing UI label: {labels}")
def tap(labels):
    n = find(labels)
    coords = list(map(int, re.findall(r"\d+", n.attrib["bounds"])))
    adb("shell", "input", "tap", str((coords[0]+coords[2])//2), str((coords[1]+coords[3])//2))
def capture(name):
    (OUT / (name+".xml")).write_bytes(tree())
    (OUT / (name+".png")).write_bytes(adb("exec-out","screencap","-p"))
def require_running():
    assert adb("shell","pidof","com.osorio.freemanga").strip(), "App process not running"

# Handle a possible notification permission prompt on first startup.
time.sleep(3)
try:
    tap({"Don't allow", "Don’t allow", "No permitir", "Não permitir"})
except AssertionError:
    pass
find({"Home","Inicio","Início"})
require_running()
capture("01-home")
adb("shell","dumpsys","gfxinfo","com.osorio.freemanga","reset")
tap({"Account","Cuenta","Conta"})
find({"Profile","Perfil"})
capture("02-account")
tap({"Settings","Ajustes","Configurações"})
tap({"APK updates","Actualizaciones de la APK","Atualizações do APK"})
find({"Installed build: 70","Compilación instalada: 70","Compilação instalada: 70"})
capture("03-installed-build")
tap({"Close","Cerrar","Fechar"})
tap({"Library","Biblioteca"})
find({"Favorites","Favoritos"})
capture("04-library")
tap({"Home","Inicio","Início"})
find({"Feed"})
capture("05-return-home")
# Manual swipe, then Back: capture actual resulting UI.
adb("shell","input","swipe","850","650","150","650","350")
time.sleep(1)
capture("06-swipe")
adb("shell","input","keyevent","4")
time.sleep(1)
require_running()
capture("07-back")
print("PASS: installed build 70, launch, account/settings, version label, library and home navigation, swipe/back process survival")
