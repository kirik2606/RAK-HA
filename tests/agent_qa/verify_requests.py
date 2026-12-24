#!/usr/bin/env python3
"""Opt-in agent session; no CI jobs, network or real vehicle. Pass a local org.json:json:20250517 jar."""
import argparse, os, re, subprocess, tempfile
from pathlib import Path
p=argparse.ArgumentParser()
p.add_argument('json_jar',type=Path);p.add_argument('--gps-fixture',type=Path);args=p.parse_args()
tests=Path(__file__).resolve().parent
src=tests.parents[1]/'app/src/main/java/ru/rak/ha'
def method(text,name):
    hit=re.search(r'^\s*(?:(?:private|public|protected|final)\s+)*static\s+[\w.<>,\[\]]+\s+'+re.escape(name)+r'\s*\(',text,re.M)
    if not hit: raise ValueError(name)
    start=hit.start();i=text.index('{',hit.end());braces=1
    while braces:
        i+=1;braces+=(text[i]=='{')-(text[i]=='}')
    return text[start:i+1]
with tempfile.TemporaryDirectory() as tmp:
    out=Path(tmp);api=(src/'RakApiVehicle.java').read_text()
    # Extract the real JSON projection (the untested part is its Android storage/transport).
    fields=api[api.index('static final String REMOTE_PHASE'):api.index('private RakApiVehicle()')]
    wire=['available','value','typedValue','unit','observed','measured','timestamp','sourcePacket','proofMeasured','directEvidence','presentation','lastKnownValue','id','field','fields']
    (out/'RakApiVehicle.java').write_text('package ru.rak.ha; import org.json.*; import java.util.*; final class RakApiVehicle {'+fields+'\n'.join(method(api,n) for n in wire)+'\n}')
    classes='DirectCloudModel PandoraStreamState ZontGps TecelModel TecelTelemetry VehicleSafety AutostartState WidgetFieldView HaVehicleLinkSnapshot HaVehicleLink HaVehicleRefresh RakCommandObservation'.split()
    subprocess.run(['java','-m','jdk.compiler/com.sun.tools.javac.Main','-cp',str(args.json_jar),'-d',tmp,str(out/'RakApiVehicle.java'),str(tests/'ProviderStateRegressions.java'),str(tests/'ExternalManualStartChecks.java'),*[str(src/(n+'.java')) for n in classes]],check=True)
    subprocess.run(['java','-cp',tmp+os.pathsep+str(args.json_jar),'ru.rak.ha.ExternalManualStartChecks'],check=True)
    if args.gps_fixture:
        (out/'VehicleMap.java').write_text('package ru.rak.ha; final class VehicleMap {'+method((src/'VehicleMap.java').read_text(),'coordinates')+'}')
        (out/'GpsWireReplay.java').write_text('package ru.rak.ha; public final class GpsWireReplay {public static void main(String[] args)throws Exception{ZontGatewayWireChecks.run(java.nio.file.Files.readString(java.nio.file.Path.of(args[0])),VehicleMap::coordinates);System.out.println("Exact ZONT wire fixture PASS");}}')
        probe=tests.parents[1]/'app/src/androidTest/java/ru/rak/ha/ZontGatewayWireChecks.java'
        subprocess.run(['java','-m','jdk.compiler/com.sun.tools.javac.Main','-cp',tmp+os.pathsep+str(args.json_jar),'-d',tmp,str(out/'VehicleMap.java'),str(out/'GpsWireReplay.java'),str(probe)],check=True)
        subprocess.run(['java','-cp',tmp+os.pathsep+str(args.json_jar),'ru.rak.ha.GpsWireReplay',str(args.gps_fixture)],check=True)
    subprocess.run(['java','-cp',tmp+os.pathsep+str(args.json_jar),'ru.rak.ha.ProviderStateRegressions'],check=True)
    (out/'SystemClock.java').write_text('package android.os; public class SystemClock{public static volatile long time;public static long elapsedRealtime(){return time;}}')
    jobs=out/'jobs';jobs.mkdir()
    subprocess.run(['java','-m','jdk.compiler/com.sun.tools.javac.Main','-cp',str(args.json_jar),'-d',str(jobs),
                    str(out/'SystemClock.java'),str(tests/'CommandLifecycleRegressions.java'),str(tests/'RecoveryChecks.java'),
                    *[str(src/(n+'.java')) for n in ('RakCommandJob','VehicleReadScope','HaObservationRecovery')]],check=True)
    for name in ('CommandLifecycleRegressions','RecoveryChecks'):
        subprocess.run(['java','-cp',str(jobs)+os.pathsep+str(args.json_jar),'ru.rak.ha.'+name],check=True)
