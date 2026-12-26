#!/usr/bin/env python3
"""Opt-in local test, not a CI lane. Arguments: org.json, okhttp, okio, Kotlin stdlib JARs."""
import argparse, os, re, subprocess, tempfile
from pathlib import Path
p=argparse.ArgumentParser()
p.add_argument('jars',nargs='+',type=Path)
args=p.parse_args()
tests=Path(__file__).resolve().parent
src=tests.parents[1]/'app/src/main/java/ru/rak/ha'
def method(text,name):
    hit=re.search(r'^\s*(?:(?:private|public|protected|final)\s+)*static\s+[\w.<>,\[\]]+\s+'+re.escape(name)+r'\s*\(',text,re.M)
    if not hit: raise ValueError(name)
    i=text.index('{',hit.end());braces=1
    while braces:
        i+=1;braces+=(text[i]=='{')-(text[i]=='}')
    return text[hit.start():i+1]
with tempfile.TemporaryDirectory() as tmp:
    out=Path(tmp);api=(src/'RakApiVehicle.java').read_text()
    fields=api[api.index('static final String REMOTE_PHASE'):api.index('private RakApiVehicle()')]
    wire='available value typedValue unit observed measured timestamp sourcePacket proofMeasured directEvidence presentation lastKnownValue id field fields'.split()
    (out/'RakApiVehicle.java').write_text('package ru.rak.ha; import org.json.*; import java.util.*; final class RakApiVehicle {'+fields+'\n'.join(method(api,n) for n in wire)+'\n}')
    (out/'SystemClock.java').write_text('package android.os; public class SystemClock{public static long elapsedRealtime(){return System.nanoTime()/1000000;}}')
    (out/'Bitmap.java').write_text('package android.graphics; public class Bitmap {}')
    (out/'BitmapFactory.java').write_text('package android.graphics; public class BitmapFactory{public static class Options {public boolean inJustDecodeBounds;public int outWidth,outHeight;} public static Bitmap decodeByteArray(byte[] x,int y,int z,Options o){return null;}public static Bitmap decodeByteArray(byte[] x,int y,int z){return null;}}')
    classes='DirectCloudModel PandoraStreamState ZontGps TecelModel TecelTelemetry VehicleSafety AutostartState WidgetFieldView HaVehicleLinkSnapshot HaVehicleLink HaVehicleRefresh RakCommandObservation DirectCloudApi PandoraAuth PandoraWakePolicy PandoraNeutralNotice'.split()
    cp=os.pathsep.join(str(j.resolve()) for j in args.jars)
    subprocess.run(['java','-m','jdk.compiler/com.sun.tools.javac.Main','-cp',cp,'-d',tmp,*[str(x) for x in out.glob('*.java')],str(tests/'PandoraNoticeChecks.java'),*[str(src/(n+'.java')) for n in classes]],check=True)
    subprocess.run(['java','-cp',tmp+os.pathsep+cp,'ru.rak.ha.PandoraNoticeChecks'],check=True)
