#!/usr/bin/env python3
"""Native black-box ergonomics evidence for offline demo; never tap a vehicle command."""
import json
import re
import subprocess as sp
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

PACKAGE = "ru.rak.ha"
BODY = Path(sys.argv[1])
MODE = sys.argv[2]
assert MODE in ("stable", "rail", "combined")
FONT_SCALE = ("1.5",)
NAV = {"Авто", "SMS", "Входящие", "Настройки"}
ENGINE = {"Автозапуск", "Отменить запуск", "Двигатель"}
LOCK = {"Закрыть", "Открыть", "Открыть / закрыть"}

def adb(*args, dump=False):
    return sp.check_output(["adb",*args], text=not dump, timeout=22)

def shell(*args):
    return adb("shell",*args).strip()

def bounds(node):
    rect = [int(x) for x in re.findall(r"-?\d+", node.get("bounds",""))]
    return rect if len(rect)==4 else [0]*4

def clip(rect, frame):
    l,t,r,b = rect
    x,y,v,w = frame
    return [max(l,x),max(t,y),min(r,v),min(b,w)]

def area(rect):
    return max(0,rect[2]-rect[0])*max(0,rect[3]-rect[1])

def size(rect):
    return [max(0,rect[2]-rect[0]),max(0,rect[3]-rect[1])]

def dump():
    for _ in range(5):
        try:
            outcome=shell("uiautomator","dump","--compressed","/data/local/tmp/rak-audit-ui.xml")
            if "dumped to:" in outcome:
                return ET.fromstring(adb("exec-out","cat","/data/local/tmp/rak-audit-ui.xml",dump=True))
        except (ET.ParseError,sp.SubprocessError):
            pass
        time.sleep(.25)
    raise RuntimeError("Could not read stable native Android tree")

def nodes(tree):
    return [n for n in tree.iter("node") if n.get("package")==PACKAGE and area(bounds(n))]

def caption(node):
    return (node.get("text") or "").strip()

def take(name):
    screenshot=adb("exec-out","screencap","-p",dump=True)
    assert screenshot.startswith(b"\x89PNG\r\n\x1a\n")
    (BODY/f"{name}.png").write_bytes(screenshot)

def tap_legal(node):
    assert caption(node).lower()=="принимаю условия" and node.get("clickable")=="true"
    l,t,r,b=bounds(node)
    shell("input","tap",str((l+r)//2),str((t+b)//2))

def viewport(all_nodes):
    frames=[bounds(n) for n in all_nodes if "ScrollView" in n.get("class","") or n.get("scrollable")=="true"]
    frames=[r for r in frames if r[0]<330 and r[2]-r[0]>=100 and r[3]-r[1]>=40]
    if not frames:
        return None
    return min(frames,key=lambda r:(r[0],-area(r)))

def controls(all_nodes,frame,labels):
    return sorted(
        [(caption(n),clip(bounds(n),frame),n.get("enabled")=="true") for n in all_nodes
            if caption(n) in labels and n.get("clickable")=="true" and area(clip(bounds(n),frame))],
        key=lambda n:(-area(n[1]),n[0]),
    )

def metrics(tree):
    all_nodes=nodes(tree)
    frame=viewport(all_nodes)
    if not frame:
        raise RuntimeError("Native left scroll viewport missing")
    nav={caption(n):bounds(n) for n in all_nodes if caption(n) in NAV and n.get("clickable")=="true"}
    dashboard=any("деморежим" in caption(n).lower() for n in all_nodes)
    assert dashboard and "Настройки" not in {caption(n) for n in all_nodes if n.get("clickable")!="true" and n.get("class")=="android.widget.TextView" and bounds(n)[1]<125}, "Not the offline demo dashboard"
    return {"viewport":frame,"viewport_dp":size(frame)[1]/2,"fixed_nav":nav,
            "engine":controls(all_nodes,frame,ENGINE),"lock":controls(all_nodes,frame,LOCK)}

def full(group):
    return any(enabled and min(size(rect))>=96 for _,rect,enabled in group)

def min32(group):
    return any(enabled and min(size(rect))>=64 for _,rect,enabled in group)

def ready(seconds=45):
    deadline=time.monotonic()+seconds
    while time.monotonic()<deadline:
        state=dump()
        ns=nodes(state)
        consent=[n for n in ns if caption(n).lower()=="принимаю условия" and n.get("clickable")=="true"]
        if consent:
            tap_legal(consent[0])
        elif viewport(ns) and any("деморежим" in caption(n).lower() for n in ns):
            return state
        elif any("услов" in caption(n).lower() for n in ns) and viewport(ns):
            l,t,r,b=viewport(ns)
            shell("input","swipe",str((l+r)//2),str(t+int((b-t)*.84)),str((l+r)//2),str(t+int((b-t)*.18)),"365")
        time.sleep(.35)
    summary=[{"label":caption(n),"clickable":n.get("clickable"),"bounds":bounds(n)}
             for n in nodes(state) if caption(n)]
    raise RuntimeError("Fresh app did not enter its offline demo: "+json.dumps(summary,ensure_ascii=False))

def scenario(scale):
    shell("am","force-stop",PACKAGE)
    assert shell("pm","clear",PACKAGE)=="Success"
    shell("settings","put","system","font_scale",scale)
    shell("wm","density","320")
    shell("wm","size","1440x640")
    shell("am","start","-W","-n",PACKAGE+"/.MainActivity")
    label=MODE+"-font-"+scale.replace(".","")
    take(label+"-first-run")
    onboarding = {"short_first_run_completed": True}
    try:
        ready(seconds=24)
    except RuntimeError as blocked:
        # Keep the actual first-run blockage as evidence, not a skipped scenario or a
        # product claim. Seed demo through normal UI in a tall window for scroll geometry.
        onboarding={"short_first_run_completed":False,"trace":str(blocked)}
        take(label+"-short-onboarding-blocked")
        print("SHORT_FIRST_RUN "+json.dumps({"mode":MODE,"scale":scale,**onboarding},ensure_ascii=False),flush=True)
        shell("am","force-stop",PACKAGE)
        shell("wm","size","720x1600")
        shell("am","start","-W","-n",PACKAGE+"/.MainActivity")
        ready()
        take(label+"-tall-demo-ready")
        shell("am","force-stop",PACKAGE)
        shell("wm","size","1440x640")
        shell("am","start","-W","-n",PACKAGE+"/.MainActivity")
        ready()
    else:
        print("SHORT_FIRST_RUN "+json.dumps({"mode":MODE,"scale":scale,**onboarding},ensure_ascii=False),flush=True)
    state=metrics(dump())
    take(label+"-initial")
    history=[]
    displacement=0
    first32=None
    first48=None
    for i in range(15):
        have32=min32(state["engine"]) and min32(state["lock"])
        have48=full(state["engine"]) and full(state["lock"])
        row={**state,"gesture":i,"finger_travel_dp":displacement/2,"both_32dp":have32,"both_48dp":have48}
        history.append(row)
        print("SHORT_AUTO "+json.dumps({"mode":MODE,"scale":scale,**row},ensure_ascii=False),flush=True)
        if have32 and first32 is None:
            first32=i
            take(label+"-first32")
        if have48:
            first48=i
            take(label+"-first48")
            break
        if i==14:
            take(label+"-limit")
            break
        l,t,r,b=state["viewport"]
        x=l+(r-l)*(1 if i%2==0 else 4)//5
        y=t+(b-t)*7//8
        travel=(b-t)*2//3
        assert t<y-travel<y<b
        shell("input","swipe",str(x),str(y),str(x),str(y-travel),"330")
        displacement+=travel
        state=metrics(dump())
    (BODY/f"{label}.json").write_text(json.dumps({"mode":MODE,"scale":float(scale),"first_32dp_at":first32,
        "first_48dp_at":first48,"onboarding":onboarding,"history":history},ensure_ascii=False,indent=2)+"\n")
    return first32,first48

BODY.mkdir(parents=True,exist_ok=True)
assert "Disabled" in shell("svc","wifi","disable") or shell("settings","get","global","wifi_on")=="0"
shell("svc","data","disable")
for scale in FONT_SCALE:
    first32,first48=scenario(scale)
    print("SHORT_AUTO_RESULT",MODE,scale,first32,first48,flush=True)
