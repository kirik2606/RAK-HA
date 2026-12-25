#!/usr/bin/env python3
"""Optional ordinary dashboard projector regressions; no Android transport, vehicle, command or CI."""
import argparse
from pathlib import Path
import subprocess
import tempfile

parser=argparse.ArgumentParser()
parser.add_argument("json_jar",type=Path)
args=parser.parse_args()
tests=Path(__file__).resolve().parent
src=tests.parents[1]/"app/src/main/java/ru/rak/ha"

with tempfile.TemporaryDirectory() as out:
    out=Path(out)
    # Remove only context-specific storage/access wrapper; projection code is exact.
    code=(src/"RakApiVehicle.java").read_text().split("    static final class Access")[0]
    code=code.replace("import android.content.Context;","").replace("import android.content.SharedPreferences;","")
    code=code.replace('    static String device(RakApiIdentity.Profile p) { return "rak-v1:" + p.clientId; }',"")
    (out/"RakApiVehicle.java").write_text(code+"}")
    extra=(src/"ExtraVehicleActions.java").read_text().splitlines()
    ids=next(line for line in extra if "static final String[] IDS" in line)
    known=next(line for line in extra if "static boolean known(" in line)
    (out/"ExtraVehicleActions.java").write_text("package ru.rak.ha; import java.util.Arrays; final class ExtraVehicleActions { "+ids+known+" }")
    classes="AutostartState VehicleSafety HaVehicleLinkSnapshot HaVehicleLink HaVehicleRefresh RakCommandObservation DirectCloudModel PandoraStreamState ZontGps TecelModel TecelTelemetry".split()
    subprocess.run(["java","-m","jdk.compiler/com.sun.tools.javac.Main","-cp",str(args.json_jar.resolve()),"-d",str(out),
                    str(out/"RakApiVehicle.java"),str(out/"ExtraVehicleActions.java"),str(tests/"DisplayWireRegressions.java"),str(tests/"DisplayTelemetryRegressions.java"),
                    *[str(src/(name+".java")) for name in classes]],check=True)
    subprocess.run(["java","-cp",str(out)+":"+str(args.json_jar.resolve()),"ru.rak.ha.DisplayWireRegressions"],check=True)

    subprocess.run(["java","-cp",str(out)+":"+str(args.json_jar.resolve()),"ru.rak.ha.DisplayTelemetryRegressions"],check=True)
