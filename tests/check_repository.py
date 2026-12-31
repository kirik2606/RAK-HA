#!/usr/bin/env python3
"""Offline repository consistency checks; never contacts a vehicle or external service."""
from pathlib import Path
import re
root = Path(__file__).resolve().parents[1]
app = root / "app"
java = app / "src/main/java/ru/rak/ha"
full_java = app / "src/full/java/ru/rak/ha"
assets = app / "src/main/assets"
for name in ("DISCLAIMER.md", "PRIVACY.md", "SECURITY.md"):
    assert (root / name).read_bytes() == (assets / name).read_bytes(), name
notices = (assets / "THIRD_PARTY_NOTICES.md").read_text()
assert (root / "LICENSE").read_text().strip() in notices
assert (root / "THIRD_PARTY_NOTICES.md").read_text().split("MIT License", 1)[1].strip() in notices
gradle = (app / "build.gradle").read_text()
version = re.search(r"versionName '([^']+)'", gradle).group(1)
actual_version = version
from release_versions import is_calendar
calendar_release = is_calendar(actual_version)
updater_only = actual_version == "5.4.26" or calendar_release
if updater_only:
    # v5.4.25 and v5.4.26 workflow contracts below are historical controls,
    # never evidence that this candidate was built, installed, or tested.
    import json
    from ci_release_scope import validate_calendar_candidate
    releases = json.loads((root / "COMPATIBILITY.json").read_text())["releases"]
    prior, patch = releases["5.4.25"], releases["5.4.26"]
    actual_code = int(re.search(r"versionCode (\d+)", gradle).group(1))
    if calendar_release:
        validate_calendar_candidate(releases, actual_version, actual_code)
    else:
        assert actual_code == patch["version_code"]
    assert patch["version_code"] == 166
    assert patch["previous_apk"] == "5.4.25" and patch["previous_apk_revision"] == "645c347b2cc1d00ff6a2133b9dc662422b43dcfc"
    assert all(patch[k] == prior[k] for k in ("integration", "rak_car", "android_api", "stable_integration", "release_verification"))
    assert patch["focused_verification"]["scope"] == "full-updater-lifecycle-only"
    assert patch["focused_verification"]["signed_upgrade_runs_per_variant"] == 1
    assert patch["focused_verification"]["full_previous_apk"] == "5.4.25"
    assert patch["focused_verification"]["se_previous_apk"] == "5.4.22"
    full_scope = (root / ".github/workflows/updater-lifecycle-verify-v5426.yml").read_text()
    store_scope = (root / ".github/workflows/store-updater-lifecycle-verify-v5426.yml").read_text()
    for scoped, job in ((full_scope, "full"), (store_scope, "store")):
        assert re.findall(r"(?m)^  ([a-z][a-z-]+):$", scoped.split("jobs:\n", 1)[1]) == [job]
        assert "branches: ['release/updater-lifecycle-v5426']" in scoped
        assert "git diff --exit-code HEAD^ HEAD -- app/src/main app/src/noSms app/src/androidTestNoSms" in scoped
        assert "gh release create" not in scoped and "contents: write" not in scoped
        assert "matrix:" not in scoped and "android-emulator-runner" not in scoped
    assert "tests/agent_qa/verify_updater.py" in full_scope
    assert "rak-release-unsigned-" in full_scope and "versionCode='166' versionName='5.4.26'" in full_scope
    assert "RAK-HA-SE-5.4.26-unsigned-check-" in store_scope and "--version-code 166" in store_scope
    assert "assembleRelease " not in store_scope
    assert 'if(candidateCode()>=166)updaterLifecycle(c)' in (app / "src/androidTest/java/ru/rak/ha/RakUpgradeProbe.java").read_text()
    version = "5.4.25"

legacy_workflow = (root / ".github/workflows/build.yml").read_text()
is_telemetry_review = version == "5.4.5-rc.1"
review_workflow = (root / ".github/workflows/telemetry-review.yml").read_text() if is_telemetry_review else ""
is_telemetry_stable = version == "5.4.5"
is_ui_ux_stable = version == "5.4.13"
is_retained_tecel_stable = version == "5.4.14"
is_inline_refresh_stable = version == "5.4.16"
is_tecel_idle_wake_stable = version == "5.4.25"
is_autostart_availability_stable = version == "5.4.24" or is_tecel_idle_wake_stable
is_audit_fixes_stable = version == "5.4.23" or is_autostart_availability_stable
is_field_consistency_stable = version == "5.4.22" or is_audit_fixes_stable
is_silent_deferred_stable = version == "5.4.21" or is_field_consistency_stable
is_post_command_stable = version == "5.4.20" or is_silent_deferred_stable
is_cache_read_stable = version in {"5.4.19","5.4.20","5.4.21","5.4.22","5.4.23","5.4.24","5.4.25"}
is_zont_gps_stable = version in {"5.4.18","5.4.19","5.4.20","5.4.21","5.4.22","5.4.23","5.4.24","5.4.25"}
is_tecel_timer_stable = version in {"5.4.17", "5.4.18","5.4.19","5.4.20","5.4.21","5.4.22","5.4.23","5.4.24","5.4.25"}
is_manual_tecel_stable = version in {"5.4.15", "5.4.16", "5.4.17", "5.4.18","5.4.19","5.4.20","5.4.21","5.4.22","5.4.23","5.4.24","5.4.25"}
is_nonpublishing_full = is_ui_ux_stable or is_retained_tecel_stable or is_manual_tecel_stable
is_telemetry_ux_stable = version == "5.4.12"
is_native_cached_stable = version in {"5.4.11", "5.4.12", "5.4.13", "5.4.14", "5.4.15", "5.4.16", "5.4.17", "5.4.18","5.4.19","5.4.20","5.4.21","5.4.22","5.4.23","5.4.24","5.4.25"}
is_tecel_recovery_stable = version == "5.4.10"
is_ha_vehicle_link_stable = version == "5.4.9"
is_dashboard_freshness_stable = version in {"5.4.8", "5.4.9", "5.4.10", "5.4.11", "5.4.12", "5.4.13", "5.4.14", "5.4.15", "5.4.16", "5.4.17", "5.4.18","5.4.19","5.4.20","5.4.21","5.4.22","5.4.23","5.4.24","5.4.25"}
is_tecel_autostart_stable = version in {"5.4.7", "5.4.8", "5.4.9", "5.4.10", "5.4.11", "5.4.12", "5.4.13", "5.4.14", "5.4.15", "5.4.16", "5.4.17", "5.4.18","5.4.19","5.4.20","5.4.21","5.4.22","5.4.23","5.4.24","5.4.25"}
is_autostart_stable = version in {"5.4.6", "5.4.7", "5.4.8", "5.4.9", "5.4.10", "5.4.11", "5.4.12", "5.4.13", "5.4.14", "5.4.15", "5.4.16", "5.4.17", "5.4.18","5.4.19","5.4.20","5.4.21","5.4.22","5.4.23","5.4.24","5.4.25"}
autostart_workflow_name = ("tecel-idle-wake-verify-v5425.yml" if is_tecel_idle_wake_stable else "autostart-availability-verify-v5424.yml" if is_autostart_availability_stable else "audit-fixes-verify-v5423.yml" if is_audit_fixes_stable else "data-consistency-verify-v5422.yml" if is_field_consistency_stable else "ha-deferred-verify-v5421.yml" if is_silent_deferred_stable else "tecel-command-verify-v5420.yml" if is_post_command_stable else "tecel-cache-verify-v5419.yml" if is_cache_read_stable else "zont-gps-verify-v5418.yml" if is_zont_gps_stable else "tecel-timer-verify-v5417.yml" if is_tecel_timer_stable else
                          "ha-inline-verify-v5416.yml" if is_inline_refresh_stable else
                          "tecel-manual-start-verify-v5415.yml" if is_manual_tecel_stable else
                          "tecel-retained-stable-v5414.yml" if is_retained_tecel_stable else
                          "ui-ux-stable-v5413.yml" if is_ui_ux_stable else
                          "telemetry-ux-stable-v5412.yml" if is_telemetry_ux_stable else
                          "native-cached-autostart-stable-v5411.yml" if is_native_cached_stable else
                          "tecel-recovery-stable-v5410.yml" if is_tecel_recovery_stable else
                          "ha-vehicle-availability-stable-v549.yml" if is_ha_vehicle_link_stable else
                          "vehicle-dashboard-stable-v548.yml" if is_dashboard_freshness_stable else
                          "tecel-autostart-stable.yml" if is_tecel_autostart_stable else "autostart-stable.yml")
autostart_stable_workflow = (root / ".github/workflows" / autostart_workflow_name).read_text() if is_autostart_stable else ""
telemetry_stable_workflow = (root / ".github/workflows/telemetry-stable.yml").read_text() if is_telemetry_stable else ""
workflow = legacy_workflow + review_workflow + telemetry_stable_workflow + autostart_stable_workflow
if is_telemetry_review:
    assert "gh release create" not in review_workflow and "contents: write" not in review_workflow
    assert "rak-signed-telemetry-review-5.4.5-rc.1" in review_workflow
    assert "signed-upgrade, visual-smoke" in review_workflow and "refs/heads/rc/5.4.5-rc.1" in review_workflow
# Stable release publication remains pinned to the existing stable train;
# the separate owner-approved Tecel RC has its own immutable prerelease tag.
assert "v5.4.4 " in workflow and "RAK-HA-v5.4.4.apk" in workflow
assert "v" + version + " " in workflow
if is_nonpublishing_full:
    code = "165" if is_tecel_idle_wake_stable else "164" if is_autostart_availability_stable else "163" if is_audit_fixes_stable else "162" if is_field_consistency_stable else "161" if is_silent_deferred_stable else "160" if is_post_command_stable else "159" if is_cache_read_stable else "158" if is_zont_gps_stable else "157" if is_tecel_timer_stable else "156" if is_inline_refresh_stable else "155" if is_manual_tecel_stable else "154" if is_retained_tecel_stable else "153"
    assert "candidate.apk" in autostart_stable_workflow and f"versionCode='{code}' versionName='{version}'" in autostart_stable_workflow
else:
    assert "RAK-HA-v" + version + ".apk" in workflow
# Parse the exact signed-upgrade staging block; a duplicated shell fragment must fail even without Gradle.
import subprocess
staging=workflow.split("- name: Package signed-upgrade inputs only when required",1)[1].split("        run: |\n",1)[1].split("\n      - ",1)[0]
assert 'python3 tests/ci_upgrade_plan.py stage' in staging and 'sha256sum probe-unsigned.apk source-sha previous-*.apk previous-*.sha256' in staging
subprocess.run(["bash","-n"],input=staging,text=True,check=True)
assert "com.microsoft.signalr:signalr:11.0.1" in gradle
tecel = (java / "TecelClient.java").read_text()
assert "HubConnectionBuilder.create(HUB)" in tecel
assert "TransportEnum.WEBSOCKETS" in tecel
assert "followRedirects(false)" in tecel and "retryOnConnectionFailure(false)" in tecel
assert 'CLIENT_TYPE=2695318341L' in tecel
assert "applicationId 'ru.rak.ha'" in gradle
assert "--ks-key-alias prizrak" in workflow and "PRIZRAK_SIGNING" in workflow
for f in (root / ".github/workflows").glob("*.yml"):
    for ref in re.findall(r"uses:\s*[^\s@]+@([^\s#]+)", f.read_text()):
        assert re.fullmatch(r"[a-f0-9]{40}", ref), (f.name, ref)
online = (java / "OnlineSettings.java").read_text()
assert 'confirmTecel(a,()->tecel(a))' in online and 'new TecelSetup' in online
assert 'if(OnlineSettings.external(settings)){WidgetExternal.command' in (java / "WidgetCommand.java").read_text()
assert "grant.foreground.getAsBoolean()" in (java / "WidgetExternal.java").read_text()
assert "SecureStorage.Kind.EXTERNAL" in (java / "ExternalSettings.java").read_text()
assert "confirmTecel(a,()->tecel(a))" in online
assert "https://tecel.ru/terms.html" in online and "https://tecel.ru/privacy.html" in online
full_platform=(full_java / "SmsPlatform.java").read_text()
assert 'SmsAddress.selection(aliases.length),aliases,"date DESC"' in full_platform
assert 'SmsPlatform.inbox(this,aliases)' in (java / "MainActivity.java").read_text()
assert "VehicleSafety.observe" in (java / "CloudScreen.java").read_text()
assert "VehicleSafety.observe" in (java / "WidgetTecel.java").read_text()
assert "VehicleSafety.guard(value)" in (java / "TecelModel.java").read_text()
# Normal status labels and command tiles follow the user accent; warnings remain semantic.
palette = (java / "AppPalette.java").read_text()
main = (java / "MainActivity.java").read_text()
cloud = (java / "CloudScreen.java").read_text()
widgets = (java / "VehicleWidgets.java").read_text()
assert "good=accent;" in palette and "good=l?" not in palette
assert "good=MainActivity.ACCENT" in cloud
assert "status.setTextColor(statusTone)" in cloud and "AppPalette.statusSurface(MainActivity.BG,statusTone)" in cloud
assert "int statusTone=ready&&" in cloud and "MainActivity.GOOD" not in cloud
assert "int tone=c.icon<=3?ACCENT:TEXT;" in main and "(j==10||j==12)?WARN" not in main
assert "int tone=MainActivity.ACCENT;" in cloud and "k==3||k==0?MainActivity.WARN" not in cloud
assert "smsPermissionStatus.setTextColor(ok?ACCENT:WARN)" in main
assert "success?MainActivity.ACCENT:MainActivity.WARN" in (java / "ActionBanner.java").read_text()
assert "int success=normal;" in widgets and "colors.good" not in widgets
# Approved B vehicle geometry, shared by dashboard and widget bitmap rendering.
diagram = (java / "VehicleDiagram.java").read_text()
assert "getHeight()/232f" in diagram
assert "metal(c,body()" in diagram and "metal(c,mirror()" in diagram
assert "outline(c,hood(),seam(4),1)" in diagram
assert "outline(c,trunk(),seam(5),1)" in diagram
assert "outline(c,front?frontSeam():rearSeam(),seam(i),.9f)" in diagram
assert "c.rotate(42,122,front?88:125)" in diagram
assert "Path lamp=headlight()" in diagram and "outline(c,tail()" in diagram
assert "ic_engine,160,37" in diagram and "160,112,stale" in diagram and "160,145,stale" in diagram
assert 'boolean running=engine==1&&!stale&&!engineOld' in diagram
assert 'return !stale&&!doorOld[i]&&"on".equals(states[i])' in diagram
# Disclosure and map are different controls; both retain native button semantics.
buttons = (java / "DashboardButtons.java").read_text()
assert "R.drawable.ic_list" in buttons and "R.drawable.ic_chevron_up" in buttons and "R.drawable.ic_chevron_down" in buttons
assert "R.drawable.ic_map_pin" in buttons and "Координаты недоступны" in buttons
assert "b.setEnabled(available)" in buttons and "AppPalette.statusSurface" in buttons
assert "DashboardButtons.disclosure(a,expanded)" in cloud and "DashboardButtons.setExpanded(a,expand,open)" in cloud
assert "DashboardButtons.map(a,mapCoordinates()!=null)" in cloud
assert "if(coordinates!=null){if(a.demo())DemoSession.map(a);else VehicleMap.open(a,coordinates);}" in cloud
assert "if(visible==0)data.addView" in cloud
assert "filler.setMargins(margin,0,margin,0)" in cloud
assert 'screenSubtitle.setMaxLines("cloud".equals(id)?2:1)' in main
# Demo and SMS widgets: explicit routing, independent command IDs and authorization.
demo = (java / "DemoSession.java").read_text()
smswidget = (java / "SmsWidget.java").read_text()
auth = (java / "WidgetActionActivity.java").read_text()
assert "HOLD_MS=1000" in (java / "HoldButton.java").read_text()
assert "DemoSession.online(key)" in cloud and "if(VehicleProfiles.drafting(p)||a.demo()||!ready" in cloud
assert "if(demo()){String raw=DemoSession.sms(cmd)" in main
assert "if(!haConfigured()&&!smsConfigured())settingsEntry(\"Демонстрационный режим\"" in main
assert "Выйти из деморежима" in main
assert "SmsDisplay.format(raw)" in main and "sms||success?3000:5000" in main
assert 'getString("cmd_"+id' in smswidget and "WidgetBinding.smsTarget" in smswidget
assert "SmsWidget.owns(this,smsId)" in auth and "sameSms()" in auth
assert "!confirmed" in auth and "prefs.contains(\"app_pin_mac\")&&!authorized" in auth
assert "SmsWidgetTransport.send" in auth
assert "SmsManager" not in demo and "VehicleWidgets.publish" not in demo
# Configurable read-only slots: four around the vehicle, six on the second page.
hold = (java / "MetricHold.java").read_text()
assert "HOLD_MS=1000" in hold and "pick.open(slot)" in hold
assert "ACTION_CANCEL" in hold and "ACTION_POINTER_DOWN" in hold and "getScaledTouchSlop()" in hold
assert "HERO_COUNT=6" in cloud and "CAR_DEFAULTS" in cloud
assert "metric_slot:" in cloud and 'a.demo()?"demo"' in cloud
assert "slotEntity(key)!=null" in cloud and "По умолчанию" in cloud and "Поиск датчика" in cloud
assert "heroCards.size()!=HERO_COUNT" in cloud
if is_nonpublishing_full:
    assert "renderCarMetrics(nativeHa,wall);" in cloud and "currentNativeDiagramField(" in cloud
else:
    assert "renderCarMetrics();" in cloud
assert "metricAt(float x,float y)" in diagram and "customMetrics(" in diagram
assert "cancelMetricHolds();if(pausedAt" in cloud and "cancelMetricHolds();heroLayoutKey" in cloud
assert "SmsManager" not in hold and "WidgetCommand" not in hold
# Always-on touch protection and narrowly scoped command/PIN changes.
touch = (java / "SafeTouch.java").read_text()
gate = (java / "AppGate.java").read_text()
dialog = (java / "UiDialog.java").read_text()
manifest = (app / "src/main/AndroidManifest.xml").read_text()
assert "HIDE_OVERLAY_WINDOWS" in manifest and "setHideOverlayWindows(true)" in touch
assert "FLAG_WINDOW_IS_OBSCURED" in touch and "FLAG_WINDOW_IS_PARTIALLY_OBSCURED" in touch and "ACTION_CANCEL" in touch
assert "touchGuard.dispatch" in main and "touchGuard.dispatch" in auth
assert "SafeTouch.ProtectedDialog" in dialog and auth.count("new SafeTouch.ProtectedDialog(")==2
for protected_method in ("showConfirmation", "showPin"):
    protected_body=auth.split("void "+protected_method+"(){",1)[1]
    assert protected_body.index("new SafeTouch.ProtectedDialog(") < protected_body.index("dialog.show()"), protected_method
assert "void showChoice()" not in auth and "void showConfirmation()" in auth and "void showPin()" in auth
assert 'configure(hold&&!c.confirmOnly,confirm,sendNow)' in main
assert 'SmsProtocol.body(' in main and 'SmsProfile.MODEL' in main
assert 'SmsProtocol.body(' in (full_java / "SmsWidgetTransport.java").read_text()
assert 'smsConfig.same(SmsWidget.config(this,smsId))' in auth
assert "PinPolicy.valid" in gate and "PinPolicy.delayMs(count)" in gate and "PinPolicy.valid" in auth
assert "BIOMETRIC_WEAK" not in gate+auth and "BIOMETRIC_STRONG" in gate and "BIOMETRIC_STRONG" in auth
assert "new InputFilter.LengthFilter(4)" in (java / "SecretField.java").read_text()
assert "tire(c,112,34,126,65)" in diagram and "rect(c,l,t,r,b,5,0xff000000)" in diagram
assert "tests/audit_dependencies.py" in workflow
# Exactly six default slots; alternatives cannot increase the number of views.
hero_defaults = re.search(r'HERO_DEFAULTS=\{([^}]+)\}', cloud).group(1)
assert len(re.findall(r'"[^"]+"', hero_defaults)) == 6
assert "if(a.demo())return HERO_DEFAULTS.clone()" in cloud
assert "HERO_ALTERNATES" in cloud and "for(int i=0;i<HERO_COUNT;i++)" in cloud
assert "new CenteredGlyph(icon,a.dp(8))" in buttons
assert "setIncludeFontPadding(false)" in buttons and "Gravity.CENTER" in buttons
assert "fm.ascent=Math.min(original.ascent,t)" in buttons and "fm.descent=Math.max(original.descent,b)" in buttons
# Read-only inventory is presentation-filtered without changing command paths.
assert 'HERO_DEFAULTS={"battery_voltage","fuel_level","odometer","temperature","gsm_level","engine_temperature"}' in cloud
assert 'HERO_ALTERNATES={"outside_temperature","speed"}' in cloud
assert 'boolean dashboardSensor(JSONObject e){return slotSensor(e);}' in cloud
visibility = (java / "SensorVisibility.java").read_text()
assert 'if(RakSensorCatalog.extra(id))return false;' in visibility
assert '"latitude","longitude"' in visibility and '"gps","alarm"' in visibility
assert 'shown.contains(id)||defaultVisible(id)' in visibility
assert 'SensorVisibility.visible(p,visibilityPref(),id)' in cloud
assert 'SensorVisibility.choose(' in cloud and 'SensorVisibility.choose(' in (java / "ArchivedSensorSettings.java").read_text()
assert 'case 6:return 8;default:return 7;' in cloud
assert 'Integer.parseInt(m[2])<=5' not in cloud
assert 'boolean slotSensor(JSONObject e)' in cloud and 'return belongs(e)&&(id.startsWith("sensor.")||id.startsWith("binary_sensor.")||id.startsWith("device_tracker."))' in cloud
assert 'c.dashboardSensor(e)' in (java / "HistoryScreen.java").read_text()
assert 'c.dashboardSensor(entity)' in (java / "HistoryClient.java").read_text()
assert 'if(dashboardSensor(e)&&!hiddenRakSensor(e))ss.add(e)' in cloud and 'if(m==null)return 7' in cloud
assert 'for(JSONObject e:displayEntities())if(dashboardSensor(e)&&!hiddenRakSensor(e))ss.add(e)' in cloud
assert 'for(int group=0;group<DASHBOARD_GROUPS.length;group++)' in cloud
assert 'if(s==null||!valid(s.optString("state","")))return "—"' in cloud
assert 'if(group==0&&n>0)' in cloud and 'animateMetric(val,"all:"+id,muted)' in cloud
assert '"Дополнительные данные GPS","Другие датчики"' in cloud and '"Служебные данные"' not in cloud
# Update security and lifecycle: no archive parsing on the installer/UI path.
updates = (full_java / "AppUpdates.java").read_text()
policy = (java / "UpdatePolicy.java").read_text()
assert "OPERATION_MS=150000L, UI_WAIT_MS=180000L" in policy
assert "import android.os.SystemClock;" in updates
assert "LOCK.tryLock(200,TimeUnit.MILLISECONDS)" in updates and "synchronized(LOCK)" not in updates
assert "onStopped(){abort();" in updates and "running.cancel()" in updates
assert "callTimeout(Math.max(1,remaining),TimeUnit.MILLISECONDS)" in updates
assert "getPackageArchiveInfo" in updates and "signed(p)&&signed(own)" in updates
assert "code(p)>code(own)" in updates and '"sha256:"+hex(hash.digest())' in updates
assert 'new File(folder(c),"release-"+v+".apk")' in updates and "android.system.Os.rename" in updates
assert "dest.delete()" not in updates
assert 'putString("manual_work_id",request.getId().toString()).putLong("manual_started"' in updates
assert "cancelWorkById" in updates and "UpdatePolicy.expired" in updates
assert 'putLong("bytes",bytes).putLong("total",total).putLong("rate",rate)' in updates
assert 'a.startActivity(i);p.edit().putBoolean("install_prompted_"+v,true)' in updates
assert "verified(" not in updates[updates.index(" static void launchInstaller("):updates.index(" Result finish(")]
assert "verified(" not in updates[updates.index(" static void show("):]
assert "getPackageArchiveInfo" not in updates[updates.index(" static void show("):]
assert "getWorkInfoById" in updates and "query.cancel(false)" in updates
if updater_only:
    assert 'getBoolean("auto_open_installer",false)' in updates and "a.hasWindowFocus()" in updates
    assert "settle(a,id," in updates and "settle(getApplicationContext(),getId().toString()" in updates
    assert "onViewAttachedToWindow(View v){update.start();}" in updates
    assert "notifyProgress(c,id,phase,bytes,total)" in updates and "clearProgress(c,id)" in updates

# Explicit single-contact selection; display name is not an identity or permission.
sender_name = (java / "SmsSenderName.java").read_text()
assert 'DEFAULT="Сигнализация"' in sender_name and 'SmsAddress.normalize(x).equals(SmsAddress.normalize(y))' in sender_name
assert "READ_CONTACTS" not in manifest
contact_picker=(full_java/"SmsContactPicker.java").read_text()
# MainActivity delegates the explicit picker intent to SmsContactPicker.
assert "Intent pick=SmsContactPicker.intent()" in main and "startActivityForResult(pick,PICK_SMS_CONTACT)" in main
assert "new Intent(Intent.ACTION_PICK).setDataAndType(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)" in contact_picker
assert "new Intent(Intent.ACTION_GET_CONTENT).setType(ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)" in full_platform and "SmsPlatform.contactFallback()" in main
assert '!"content".equals(uri.getScheme())' in contact_picker and "PackageManager.PERMISSION_GRANTED" in contact_picker
assert "if(number.isEmpty()||c.moveToNext())" in contact_picker and "SmsPhoneInput.contact(" in contact_picker
assert "ContactsContract.AUTHORITY.equals(uri.getAuthority())" in contact_picker and "checkUriPermission" in contact_picker
assert "resolver.query(uri,new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER,ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME}" in contact_picker
assert "SmsContactPicker.read(this,data)" in main and "SmsPhoneInput.attach(phone)" in main
assert "applyPickedSmsContact();previewSmsSender()" in main and 'TextView sender=text(smsSender(),13,ACCENT)' in main
assert 'remove(key.apply("sms_contact_number")).remove(key.apply("sms_contact_name"))' in main
assert 'text("Демо · Призрак' not in main and 'sender=text("Призрак"' not in main
assert "SmsSenderName.same(n,smsDraftNumber)" in main
# Right-side navigation needs room for every tab; fallback keeps ordinary bottom placement.
rail = (java / "NavigationPane.java").read_text()
assert "new NavigationPane(this,contentHost,nav)" in main
assert "height>=railHeight" in rail and "navigation.setRail(rail)" in rail
assert rail.index("addView(content)") < rail.index("addView(navigation)")
assert "width-navWidth-owner.dp(12)" in rail and "height-navHeight-owner.dp(8)" in rail
assert "navigation.preferredWidth()" in rail and "navigation.preferredHeight()" in rail
assert "width-navWidth" in rail and "(height-navHeight)/2:height-navHeight" in rail
# Visual-only command waiting and neutral completion.
hold_button = (java / "HoldButton.java").read_text()
assert "SPIN_MS=1000, STRIPE_MS=1500, COMPLETION_MS=1000" in hold_button
assert "new WaitingGlyph()" in hold_button and "drawCommandVisual(c)" in hold_button
assert "postInvalidateOnAnimation()" in hold_button and "MotionUi.enabled()" in hold_button
assert 'if(!commandWaiting&&progress>0)' in hold_button
assert "if(group==waitingGroup){tile.setEnabled(false);tile.setAlpha(1f)" in cloud
assert "tile.showCommandWaiting(" in cloud and "tile.showCommandCompletion(completionAt)" in cloud
assert "pendingAction=null;if(old!=null){finishWaitingVisual(old.key)" in cloud
assert "final Runnable actionTimeout=this::onActionTimeout;" in cloud
# Inspect the entire timeout method, including the read-only result wording.
timeout_body = cloud.split("void expireAction(long now){",1)[1].split("\n boolean starlineDirect()",1)[0]
assert "if(rakCommand!=null)rakCommand.close();" in timeout_body
assert "clearAction();" in timeout_body and timeout_body.index("rakCommand.close()") < timeout_body.index("clearAction()")
assert 'if(pendingAction==null)return;' in timeout_body
assert 'pendingAction.deadline-now' in timeout_body and 'remaining>0' in timeout_body
assert 'a.banner("Выполнение не подтверждено"' in timeout_body
assert "void endAction(boolean success,String title,String detail){if(pendingAction==null)return;" in cloud and "a.banner(title,detail,success)" in cloud
assert "ui.postDelayed(demoWaitEnd,1400)" in cloud and "void detach(){resetWaitingVisual();" in cloud
assert "void pause(){resetWaitingVisual();" in cloud
# Fixed semantic status colors and direct, factual progress.
link_status = (java / "LinkStatus.java").read_text()
assert "OFFLINE=0xffe34d4d, CONNECTING=0xffe5b728, ONLINE=0xff27b765" in link_status
assert "LinkStatus.color(ready,connecting,initialData,!direct||tecelFresh(),connection)" in cloud
assert "LinkStatus.cloudLabel(sourceName,dotColor)" in cloud
assert "boolean showAgeWarning(String id){return !CustomSensors.custom(id)&&displayStale(id);}" in cloud
assert "if(CustomSensors.custom(id))return name;" in cloud
assert "dot.setBounds(0,0,a.dp(8),a.dp(8))" in cloud and "status.setCompoundDrawables(dot,null,null,null)" in cloud
assert 'worker.getId().toString().equals(id)' in updates and 'dailyBusy||liveManual?worker.visibleProgress' in updates
assert 'progress("Скачивание "+v+"…",0,declared,0)' in updates
assert 'last==0||now-last>=80||n==declared' in updates
assert 'progress("Проверка цифровой подписи…",n,declared,rate)' in updates
assert 'progress("APK скачан и проверен",n,declared,rate)' in updates
if updater_only:
    assert 'readyDisplayAt' not in updates and 'dailyReadyAt' not in updates
else:
    assert 'SystemClock.elapsedRealtime()-readyDisplayAt>=900' in updates
    assert 'SystemClock.elapsedRealtime()-dailyReadyAt<900' in updates
assert "handler.postDelayed(this,100)" in updates
# Startup retains the branded first cycle, uses real initial resolution and local geometry.
startup = (java / "StartupCover.java").read_text()
assert "CYCLE_MS=1200,FADE_MS=280,LAYOUT_STABLE_MS=120" in startup and "MAX_WAIT_MS=6000" in startup
assert "if(canClose(elapsed,resolved,resolved&&layoutReady(now),MotionUi.enabled()))" in startup
assert "elapsed>=MAX_WAIT_MS||resolved&&stable&&(!motion||elapsed>=CYCLE_MS)" in startup
assert "void rendered(boolean initialResolved,String currentStage)" in startup and "startup.rendered(startupResolved(),startupStage());" in cloud
assert "tecelSeen.containsKey(selected)" in cloud and "hasDisplayCache()||blocked" in cloud
assert "panes.isLaidOut()" in startup and "!panes.layoutKey.isEmpty()" in startup
assert "geometry(hiddenContent,17)" in startup and "now-stableSince>=LAYOUT_STABLE_MS" in startup
assert "addOnPreDrawListener(layoutObserver)" in startup and "removeOnPreDrawListener(layoutObserver)" in startup
assert "removeCallbacks(tick);removeLayoutObserver();" in startup
assert "if(reload)showStartup();" in cloud
assert "now-pausedAt>=RESUME_COVER_IDLE_MS)&&!hasDisplayCache()" in cloud
assert 'direct(p)?ready?"":"Подключение "' in cloud
assert "Получение данных" not in cloud
assert "showStartup();startupSeen=startup!=null&&!startup.disposed;" in cloud
assert 'if(a.demo()||startupSeen)return;' in cloud and "RESUME_COVER_IDLE_MS=30000" in cloud
# Last-known snapshots are display-only and do not enter command state.
snapshot = (java / "DashboardSnapshot.java").read_text()
assert "c.dashboardSensor(e)" in snapshot and "values.keySet().retainAll(next.keySet())" in snapshot
assert "c.states.put" not in snapshot and "c.entities.put" not in snapshot
if is_autostart_stable:
    assert 'RakApiVehicle.autostartAction(rakAutostartFields,rakCaps,System.currentTimeMillis()):state.action()' in cloud and 'AutostartState autostartStatus()' in cloud
    assert 'DirectCloudModel.manualEngineAction(v,provider,System.currentTimeMillis(),SystemClock.elapsedRealtime())!=expected' in (java / "DirectCloudApi.java").read_text()
else:
    assert cloud.count('if(!ready||!independentTecel()&&!"on".equals(stateOf("binary_sensor","connection")))') == 2
assert 'dynamicCommand(commandGroup(KEYS[i]))==i&&manualClosedAction(i)' in cloud
if is_native_cached_stable:
    assert 'if(independent!=independentTecel()||!unchanged' in cloud and 'nativeIntent.current(rakNativeAutostart,' in cloud
else:
    assert 'if(independent!=independentTecel()||!usableCommand(expected)' in cloud
assert 'setFixedView(content)' in (java / "HistoryScreen.java").read_text()
assert 'new ListView(a)' in (java / "HistoryScreen.java").read_text()
assert '"Показать ещё' not in (java / "HistoryScreen.java").read_text()
assert '"vehicle:local:"' in (java / "ServiceReminders.java").read_text()
# Incremental read-only history and shared dialog spacing.
history = (java / "HistoryScreen.java").read_text()
history_client = (java / "HistoryClient.java").read_text()
history_chart = (java / "HistoryChart.java").read_text()
assert "HistoryLogic.Batch" in history and "cache.clear()" in history and "attempt<2" in history and "batch.split()" in history
assert "batch.cursor" in history and "retryable(Exception e)" in history_client and "TooLarge" in history_client
assert "coveredEnd" in history_chart and "DashPathEffect" in history_chart and "ACTION_MOVE" in history_chart
assert '"min: "' in history_chart and '"avg: "' in history_chart and '"    max: "' in history_chart
assert "spaceButtons(a,card)" in dialog and "narrowActions" in dialog and "DesignTokens.GAP" in dialog
# Secure storage: all credential consumers use one purpose-bound API; biometric proof is cryptographic.
storage = (java / "SecureStorage.java").read_text()
bio_key = (java / "BiometricKey.java").read_text()
sms_transport = (full_java / "SmsWidgetTransport.java").read_text()
widget_transport = (java / "WidgetTransport.java").read_text()
tecel_client = (java / "TecelClient.java").read_text()
assert "setKeySize(256)" in storage and "setRandomizedEncryptionRequired(true)" in storage
assert "setUserAuthenticationRequired(true)" in storage and "AUTH_DEVICE_CREDENTIAL" in storage and "AUTH_BIOMETRIC_STRONG" in storage
assert "StrongBoxUnavailableException" in storage and "getSecurityLevel()" in storage
assert "updateAAD" in storage and "MessageDigest.isEqual(bytes,check)" in storage and "if(!ed.commit())" in storage
assert "SecureStorage.readText" in main+cloud and "SecureStorage.read" in online
assert "RakDashboard" in cloud and "RakCommandJob" in cloud
scenario_ui=(java / "RakScenarioScreen.java").read_text()
assert "RakDynamicScenarioEditor" in scenario_ui and "Редактирование существующего сценария" in scenario_ui
assert "createDynamic(spec,fresh,true)" in scenario_ui and "copyDynamic(id,n,fresh,true)" in scenario_ui
assert "disableScenario" in scenario_ui and "deleteScenario" in scenario_ui and "scenarioResults" in scenario_ui
assert "config/device_registry/list" not in cloud and "call_service" not in cloud
assert "/api/websocket" not in cloud and "/api/history/period" not in history_client
assert "RakApiVehicle.field(id)" in history_client and "range_limited_by_ownership" in history_client
assert "SecureStorage.readProfileText" in sms_transport and "RakApiVehicle.Access" in widget_transport
assert "/api/states" not in widget_transport and "/api/websocket" not in widget_transport
assert "executeConfirmedCommand" in (java / "WidgetCommand.java").read_text()
assert "MainActivity.KEY" not in sms_transport+widget_transport+online and "AES/GCM/NoPadding" not in main+cloud+online+sms_transport+widget_transport
assert "BiometricKey.operation()" in gate and "BiometricKey.operation()" in auth and "BiometricKey.verify(result)" in gate and "BiometricKey.verify(result)" in auth
assert "setInvalidatedByBiometricEnrollment(true)" in bio_key and "setUserAuthenticationParameters(0,KeyProperties.AUTH_BIOMETRIC_STRONG)" in bio_key
assert "PBKDF2WithHmacSHA256" in gate and "app_pin_version" in gate
assert "SecureStorage.checkAccess(context,SecureStorage.Kind.TECEL)" in tecel_client and "void start()" in tecel_client
assert "SecureStorage.checkAccess(this,k)" in auth and "systemPending" in auth and "systemPending" in gate
# Confirmed read-only Tecel archive and shared bounded date selection.
journal = (java / "VehicleJournal.java").read_text()
calendar = (java / "HistoryRange.java").read_text()
assert '"GetEvents2"' in tecel_client and '"search_date_begin"' in tecel_client and '"search_date_end"' in tecel_client
assert 'VehicleJournal.excluded(kind)' in tecel_client and 'historyResult(new JSONObject().put("result",result))' in tecel_client and 'invokeAsync("GetEvents2"' in tecel_client and 'cancelHistory' in history
assert 'HistoryScreen.sensorAllowed(this)' in cloud and 'HistoryCalendar' in history
assert 'count>7' in calendar and 'last.isAfter(today)' in calendar and '"Поездки"' in history
assert 'significant_changes_only' not in history_client
assert 'Команда автозапуска через HA' in journal and 'Начало поездки (по датчикам)' in journal
# Pure Java feature checks: no credentials, network or vehicle access.
import subprocess
import tempfile
with tempfile.TemporaryDirectory() as output:
    subprocess.run(["javac", "-d", output, str(java / "HistoryLogic.java"), str(java / "ServicePolicy.java"), str(java / "SecretEnvelope.java"), str(java / "HistoryRange.java"), str(java / "VehicleJournal.java"), str(root / "tests/JournalChecks.java"), str(root / "tests/HistoryChecks.java"), str(root / "tests/ServiceChecks.java"), str(root / "tests/SecureStorageChecks.java")], check=True)
    for check in ("HistoryChecks", "ServiceChecks", "SecureStorageChecks", "JournalChecks"):
        subprocess.run(["java", "-cp", output, "ru.rak.ha." + check], check=True)
print("RAK repository consistency checks passed")

# Compile in one producer job; emulators and publication consume same-run artifacts.
for checked_workflow, package_job, package_end in [(legacy_workflow, "build", "safety-and-lint")] + (
    [(review_workflow, "signed-review-artifact", "safety-and-lint")] if is_telemetry_review else []
):
    for job, end in ((package_job, package_end), ("android-api-v2", "signed-upgrade"), ("signed-upgrade", "visual-smoke"), ("visual-smoke", None)):
        body = checked_workflow.split("\n  " + job + ":\n", 1)[1]
        if end:
            body = body.split("\n  " + end + ":\n", 1)[0]
        assert "tests/gradle_ci.sh" not in body, job
        assert "sha256sum --check SHA256SUMS" in body, job
        assert "source-sha" in body, job
    assert "needs: [release-needed, safety-and-lint]" in checked_workflow

# Full release gates are mandatory; no skipped-job workaround or cross-run APK reuse.
assert "needs: [release-needed, history-secrets, safety-and-lint, dependency-review, android-api-v2, signed-upgrade, visual-smoke]" in workflow
assert "needs: [release-needed, safety-and-lint, history-secrets]" in workflow
assert "needs.release-needed.outputs.publish == 'true' || needs.release-needed.outputs.scope == 'full'" in workflow
assert "python3 tests/test_ci_scope.py" in workflow

# 1.0.2 read-only expansion; hiding cannot alter live authorization or command model.
assert 'sensor_visibility:' in cloud and 'hiddenRakSensor(e)' in cloud
assert 'if(ready&&!a.demo()&&!OnlineSettings.direct(p))return RakApiVehicle.displayProjection(s);' in cloud
assert 'lastKnownValue(key,field)' in (java / "RakApiVehicle.java").read_text()
assert 'c.states.get(id)' in snapshot and 'RakApiVehicle.displayProjection(s)' in snapshot
assert 'RakApiVehicle.textField(key)' in history_client
assert 'RakApiVehicle.id("serial_no")' in snapshot

assert 'action.accepted=true;action.rakBaseline=job.baseline' in cloud
assert 'RakCommandObservation.confirmed' in cloud
assert 'a.banner("Команда RAK HA",result,false)' not in cloud

assert 'addSpacedButton(a(),body,b)' in scenario_ui
assert 'RakScenarioScreen.addSpacedButton(a,parent,b)' in (java / 'RakDynamicScenarioEditor.java').read_text()

# 1.0.4 dynamic catalog: primitive rendering only and explicit operation boundaries.
schema = (java / "RakScenarioSchema.java").read_text()
dynamic = (java / "RakDynamicScenarioEditor.java").read_text()
api_session = (java / "RakApiSession.java").read_text()
assert 'scenario_schema_version' in schema and 'if(!caps.has("scenario_schema_version"))return UNSUPPORTED' in schema
assert 'RakDynamicScenarioEditor' in scenario_ui and 'legacyForm()' not in scenario_ui
assert not (java / 'RakScenarioEditor.java').exists() and not (java / 'RakScenarioSpec.java').exists()
for operation in ("schema", "create_dynamic", "get_dynamic", "copy_dynamic", "enable_dynamic"):
    assert '"scenario.' + operation + '"' in api_session
for action in ("start", "stop", "guard_on", "guard_off", "notify"):
    assert '"' + action + '"' not in dynamic
assert "fresh(s,current)" in scenario_ui and "requireUnchanged" in scenario_ui
assert "warning.equals(fresh.warning" in scenario_ui
assert "scenario.create_dynamic" not in dynamic and "call_service" not in dynamic
for obsolete in ("1.0.0", "1.0.1", "1.0.2", "1.0.3", "1.0.4", "1.0.5", "1.0.6"):
    assert "server: '" + obsolete + "'" not in workflow
# The tracked compatibility registry is the source of truth for release support.
import json
compatibility = json.loads((root / "COMPATIBILITY.json").read_text())
assert compatibility["schema_version"] == 1
is_candidate = "-rc." in version
current = compatibility["releases"][version]
assert current["version_code"] == (165 if updater_only else int(re.search(r"versionCode (\d+)", gradle).group(1)))
assert current["integration"] and len(current["integration"]) == len({row["version"] for row in current["integration"]})
if not is_candidate:
    assert current["stable_integration"]["version"] == ("2.0.17" if is_tecel_idle_wake_stable else "2.0.16" if is_autostart_availability_stable else "2.0.15" if is_audit_fixes_stable else "2.0.14" if is_field_consistency_stable else "2.0.13" if is_tecel_timer_stable else "2.0.12" if is_manual_tecel_stable else "2.0.11" if is_retained_tecel_stable else "2.0.10" if is_ui_ux_stable or is_telemetry_ux_stable else "2.0.9" if is_native_cached_stable else "2.0.8" if is_tecel_autostart_stable else "2.0.7" if is_autostart_stable else "2.0.6" if is_telemetry_stable else "2.0.5")
    assert re.fullmatch(r"[a-f0-9]{40}", current["stable_integration"]["revision"])
    assert ".stable_integration.revision" in workflow
assert current["android_api"] == ["29", "35", "36", "37.0"]
for row in current["integration"]:
    assert re.fullmatch(r"[a-f0-9]{40}", row["revision"])
expected_matrix = {(api, row["version"], row["revision"]) for api in current["android_api"] for row in current["integration"]}
actual_matrix = [(api, "2.0.5", revision) for api, revision in re.findall(r"(?m)^          - api: '?([\d.]+)'?\n            revision: ([a-f0-9]{40})$", workflow)]
candidate_matrix = re.findall(r"(?m)^          - api: '?([\d.]+)'?\n            server: '([^']+)'\n            revision: ([a-f0-9]{40})\n            extra_candidate: true$", workflow)
if "release_verification" in current:
    from ci_release_scope import gateway_matrix
    # The registry remains complete, but ordinary release jobs are bounded by
    # the explicit current verification scope. Historical audits are separate.
    current_lanes = gateway_matrix(current, "release")
    historical_lanes = gateway_matrix(current, "historical")
    assert candidate_matrix == [], "Do not duplicate the validated matrix in YAML"
    assert len(current_lanes) == len(current["android_api"]) * len(current["release_verification"]["gateway_versions"]) <= 12
    assert len(historical_lanes) == len(current["android_api"]) * len(current["integration"])
    assert {(str(x["api"]), x["server"], x["revision"]) for x in historical_lanes} == expected_matrix
    expected_matrix = {(api, server, revision) for api, server, revision in expected_matrix if server in current["release_verification"]["gateway_versions"]}
    candidate_matrix = [(str(x["api"]), x["server"], x["revision"]) for x in current_lanes]
    assert "include: ${{ fromJSON(needs.exact-candidate.outputs.gateway_matrix) }}" in workflow
    assert "github.event_name == 'push' || (github.event_name == 'workflow_dispatch' && inputs.audit_historical == true)" in workflow
    assert "python3 -B tests/test_ci_release_scope.py" in workflow and 'test "$AUDIT_HISTORICAL" = true' in workflow
    assert "RAK_OFFLINE_VISUAL_DEDICATED: '1'" in workflow
    assert "test_visual_smoke.sh" in workflow and "verify_tecel_retained_android.sh" in workflow
if is_telemetry_review:
    assert len(candidate_matrix) == len(expected_matrix) and set(candidate_matrix) == expected_matrix, "Telemetry review CI matrix differs from COMPATIBILITY.json"
    assert {row["version"] for row in current["integration"]} == {"2.0.5", "2.0.6rc1"}
    assert "RAK_SERVER_VERSION: ${{ matrix.server }}" in review_workflow
elif is_telemetry_stable:
    assert len(candidate_matrix) == len(expected_matrix) and set(candidate_matrix) == expected_matrix, "Telemetry stable CI matrix differs from COMPATIBILITY.json"
    assert {row["version"] for row in current["integration"]} == {"2.0.5", "2.0.6"}
    assert {row["version"] for row in current["rak_car"]} == {"2.0.3", "2.0.4"}
    assert "RAK_SERVER_VERSION: ${{ matrix.server }}" in telemetry_stable_workflow
    assert "tests/stage_telemetry_review_upgrade.py" in telemetry_stable_workflow
    assert "previous: ['5.4.4', '5.4.5-rc.1']" in telemetry_stable_workflow
    assert "test_signed_upgrade.sh" in telemetry_stable_workflow and "signed-upgrade, visual-smoke" in telemetry_stable_workflow
elif is_autostart_stable:
    if is_inline_refresh_stable:
        expected_matrix = {(api,server,revision) for api,server,revision in expected_matrix if server=="2.0.12"}
        evidence=current["runtime_verification_base"]
        assert evidence=={"revision":"6f1e20f8e4c0b818e548bda336a6a4a70264a246","run_id":50891937269,
                          "attempt":1,"verified_jobs":42,"app_src_tree":"4bae4acbd73075a7cd04aec4d8f51ba50de9b4f2"}
        assert all(str(evidence[k]) in autostart_stable_workflow for k in ("revision","run_id","app_src_tree"))
    assert len(candidate_matrix) == len(expected_matrix) and set(candidate_matrix) == expected_matrix, "Autostart CI matrix differs from COMPATIBILITY.json"
    if is_tecel_autostart_stable:
        expected_versions={"2.0.7", "2.0.8", "2.0.9"} if is_native_cached_stable else {"2.0.7", "2.0.8"}
        expected_car_versions = {"2.0.5", "2.0.6"}
        if is_nonpublishing_full or is_telemetry_ux_stable:
            expected_versions.add("2.0.10")
            expected_car_versions.add("2.0.7")
        if is_retained_tecel_stable or is_manual_tecel_stable:
            expected_versions.add("2.0.11")
            expected_car_versions.add("2.0.8")
        if is_manual_tecel_stable:
            expected_versions.add("2.0.12")
            expected_car_versions.add("2.0.9")
        if is_tecel_timer_stable:
            expected_versions.add("2.0.13")
            expected_car_versions.add("2.0.10")
            assert "tecel-cross-layer-exact:" in autostart_stable_workflow and "tecel-next-product-contracts:" in autostart_stable_workflow
        if is_zont_gps_stable:
            expected_car_versions.add("2.0.11")
            if is_cache_read_stable: expected_car_versions.add("2.0.12")
            if is_post_command_stable: expected_car_versions.add("2.0.13")
            assert "ZontGpsChecks.run();" in (app / "src/androidTest/java/ru/rak/ha/DirectCloudChecks.java").read_text()
            assert "Zont.test_real_native_pair" in autostart_stable_workflow
        if is_field_consistency_stable:
            expected_versions.add("2.0.14")
            expected_car_versions.add("2.0.14")
        if is_audit_fixes_stable:
            expected_versions.add("2.0.15")
            expected_car_versions.update({"2.0.16","2.0.17"})
        if is_autostart_availability_stable:
            expected_versions.add("2.0.16")
            expected_car_versions.update({"2.0.18","2.0.19"})
        if is_tecel_idle_wake_stable:
            expected_versions.add("2.0.17")
            expected_car_versions.add("2.0.20")
        assert {row["version"] for row in current["integration"]} == expected_versions
        assert {row["version"] for row in current["rak_car"]} == expected_car_versions
        assert "tests/stage_native_phase_fixture.py" in autostart_stable_workflow
        assert "matrix.car_revision" in autostart_stable_workflow
        if is_dashboard_freshness_stable:
            prior = "5.4.24" if is_tecel_idle_wake_stable else "5.4.23" if is_autostart_availability_stable else "5.4.22" if is_audit_fixes_stable else "5.4.21" if is_field_consistency_stable else "5.4.20" if is_silent_deferred_stable else "5.4.19" if is_post_command_stable else "5.4.18" if is_cache_read_stable else "5.4.17" if is_zont_gps_stable else "5.4.16" if is_tecel_timer_stable else "5.4.15" if is_inline_refresh_stable else "5.4.14" if is_manual_tecel_stable else "5.4.13" if is_retained_tecel_stable else "5.4.12" if is_ui_ux_stable else "5.4.11" if is_telemetry_ux_stable else "5.4.10" if is_native_cached_stable else "5.4.9" if is_tecel_recovery_stable else "5.4.8" if is_ha_vehicle_link_stable else "5.4.7"
            feature = "release/tecel-idle-wake-v5425" if is_tecel_idle_wake_stable else "release/autostart-availability-v5424" if is_autostart_availability_stable else "release/audit-fixes-v5423" if is_audit_fixes_stable else "release/data-consistency-v5422" if is_field_consistency_stable else "release/ha-deferred-v5421" if is_silent_deferred_stable else "release/tecel-post-command-v5420" if is_post_command_stable else "release/verified-tecel-cache-v5419" if is_cache_read_stable else "release/verified-zont-gps-v5418" if is_zont_gps_stable else "release/verified-tecel-timer-v5417" if is_tecel_timer_stable else "release/verified-ha-refresh-v5416" if is_inline_refresh_stable else "fix/tecel-manual-start-request-20261221" if is_manual_tecel_stable else "feature/verified-tecel-stable-v5414" if is_retained_tecel_stable else "feature/verified-android-inset-v5413" if is_ui_ux_stable else "feature/telemetry-ux-v5412" if is_telemetry_ux_stable else "feature/native-cached-autostart-v5411" if is_native_cached_stable else "feature/tecel-recovery-v5410" if is_tecel_recovery_stable else "feature/vehicle-data-availability-v549" if is_ha_vehicle_link_stable else "feature/dashboard-freshness-v548"
            assert f"previous: ['{prior}']" in autostart_stable_workflow and current["previous_apk"] == prior
            assert f"git/ref/heads/{feature}" in autostart_stable_workflow
            if not is_nonpublishing_full:
                assert f"git/ref/heads/rc/{version}" in autostart_stable_workflow
            if is_ha_vehicle_link_stable or is_tecel_recovery_stable or is_native_cached_stable:
                assert "HaVehicleLinkChecks" in autostart_stable_workflow
            if is_tecel_recovery_stable:
                assert all(x in autostart_stable_workflow for x in ("TecelRecoveryChecks", "TecelDirectTimerChecks"))
            if is_nonpublishing_full:
                assert "Verify the exact reviewed Android product bytes" in autostart_stable_workflow
                assert "Package exact unsigned release and inventory" in autostart_stable_workflow
                assert "gh release create" not in autostart_stable_workflow and "contents: write" not in autostart_stable_workflow
                checks_only_refs = f"['{feature}']"
                if is_manual_tecel_stable and not (is_inline_refresh_stable or is_tecel_timer_stable):
                    checks_only_refs = f"['{feature}', 'fix/ha-manual-refresh-inline-20261221']"
                assert f"branches: {checks_only_refs}" in autostart_stable_workflow
                for name, script in (("native-fold","test_fold_layout_ci.sh"),("native-rail","test_short_navigation_ci.sh"),("native-mechanics","test_android_mechanics_evidence.sh fixed")):
                    geometry = ((root / ".github/workflows/tecel-manual-start-verify-v5415.yml").read_text()
                                if is_inline_refresh_stable and name != "native-fold" else autostart_stable_workflow)
                    body=geometry.split("\n  "+name+":\n",1)[1]
                    body=re.split(r"\n  [a-z][a-z-]+:\n",body,maxsplit=1)[0]
                    assert script in body and "sha256sum --check SHA256SUMS" in body and "source-sha" in body
                    assert "rak-debug-fixture-${{ github.run_id }}" in body and "tests/gradle_ci.sh" not in body
            else:
                assert "Resolve approved exact CI and verify immutable unsigned release archive" in autostart_stable_workflow
                assert "filter=latest" in autostart_stable_workflow and "rak-release-unsigned-$checked" in autostart_stable_workflow
            assert "source-sha" in autostart_stable_workflow
            previous=compatibility["releases"][prior]
            if is_native_cached_stable:
                assert (current["integration"][:-1] if is_field_consistency_stable else current["integration"] if is_ui_ux_stable or is_inline_refresh_stable or is_zont_gps_stable else current["integration"][:-1]) == previous["integration"]
                assert current["stable_integration"] == current["integration"][-1]
                if is_ui_ux_stable:
                    assert current["stable_integration"] == previous["stable_integration"]
                    assert previous["apk_revision"] == "1f02494a341f7587a424ebe2fce0d6d70537cc6c"
                assert "NativeCachedAutostartChecks" in autostart_stable_workflow
                assert current["android_api"] == previous["android_api"]
                if is_manual_tecel_stable:
                    assert (current["rak_car"][:-1] if is_tecel_idle_wake_stable else current["rak_car"][:-2] if is_audit_fixes_stable else current["rak_car"][:-1] if is_field_consistency_stable else current["rak_car"] if is_inline_refresh_stable or is_silent_deferred_stable else current["rak_car"][:-1]) == previous["rak_car"]
                    assert (current["previous_apk_revision"] if is_audit_fixes_stable else previous["apk_revision"]) == ("ae0201c48514947adf6be3ea980dca7c2dbfd52f" if is_tecel_idle_wake_stable else "6f9a4a9dad5eaaab793117db3e7967ac994430bb" if is_autostart_availability_stable else "1ecedb227a47cae34ea07180084c13bf8af77953" if is_audit_fixes_stable else "a043c5a127118018107678b70df3351b969f4ba4" if is_field_consistency_stable else "54ca9725d4132b1f13cde1fa8338c2580d47dc6c" if is_silent_deferred_stable else "1681de6bf06dbfdd37178a8b5992b4c61e57bb6a" if is_post_command_stable else "c044215d33cc86ec4f9f6fa9a755549acb5eb2a2" if is_cache_read_stable else "f072a9b800cbbf9412e925880edc4ebe47d79716" if is_zont_gps_stable else "a0f196897215521df08ea58774e0dc8ee2ad86e9" if is_tecel_timer_stable else "1b3f666e894db0e814d69b5f62b7cacf982a1a66" if is_inline_refresh_stable
                        else "25e4778cf8f6ae17cf08150e62c9f725f1697c72")
                    assert "PRIZRAK_SIGNING" not in autostart_stable_workflow and "secrets." not in autostart_stable_workflow
                    assert "test_signed_upgrade.sh" in autostart_stable_workflow and "RAK_DISPOSABLE_SIGNER=1" in autostart_stable_workflow
                elif is_retained_tecel_stable:
                    assert current["rak_car"][:-1] == previous["rak_car"]
                    assert previous["apk_revision"] == "5511ade330bf9f40a7973617f2f8c1d5f8b0d77e"
                    assert all(proof in autostart_stable_workflow for proof in ("HEAD:app/src/main", "50737291248", "native-retained-contract"))
                elif is_telemetry_ux_stable:
                    assert current["rak_car"][:-1] == previous["rak_car"]
                    assert previous["apk_revision"] == "780959d73dc4ebc02c388bcfd78584b3543fd1a6"
                else:
                    assert current["rak_car"] == previous["rak_car"]
            else:
                for key in ("integration", "stable_integration", "android_api", "rak_car"):
                    assert current[key] == previous[key]
        else:
            assert "previous: ['5.4.6']" in autostart_stable_workflow
            assert "git/ref/heads/feature/verified-tecel-autostart-v547" in autostart_stable_workflow
            assert "git/ref/heads/rc/5.4.7" in autostart_stable_workflow
    else:
        assert {row["version"] for row in current["integration"]} == {"2.0.6", "2.0.7"}
        assert {row["version"] for row in current["rak_car"]} == {"2.0.4", "2.0.5"}
        assert "previous: ['5.4.5', '5.4.6-rc.1']" in autostart_stable_workflow
        assert "git/ref/heads/feature/verified-autostart-v546" in autostart_stable_workflow
    if not is_manual_tecel_stable:
        assert "tests/ci_upgrade_plan.py stage" in autostart_stable_workflow
    if not is_nonpublishing_full:
        assert f"refs/heads/rc/{version}' && github.event_name" in autostart_stable_workflow
else:
    assert candidate_matrix == []
    assert "Integration 2.0.5 Stable" in workflow
    assert len(actual_matrix) == len(expected_matrix) and set(actual_matrix) == expected_matrix, "CI matrix differs from COMPATIBILITY.json"
assert "RAK_EXTRA_ACTION_CANDIDATE: '1'" in workflow
assert current["previous_apk"] in compatibility["releases"]
if is_candidate:
    assert re.fullmatch(r"[a-f0-9]{40}", compatibility["releases"][current["previous_apk"]]["apk_revision"])
    assert "fromJSON(needs.release-needed.outputs.upgrade_previous)" in workflow
    assert "tests/ci_upgrade_plan.py stage" in workflow
else:
    assert "RAK_UPGRADE_MODE" in workflow
    assert "tests/ci_upgrade_plan.py stage" in workflow
    assert "RAK_UPGRADE_BASELINES" in workflow
if is_candidate:
    assert current["channel"] == "prerelease"
    if is_telemetry_review:
        assert current["previous_apk"] == "5.4.4"
        assert {row["version"] for row in current["rak_car"]} == {"2.0.3", "2.0.4-rc.1"}
        assert "test_signed_upgrade.sh" in review_workflow
        assert "bash tests/run_android_api_ci.sh" in review_workflow
        assert "telemetry_audit" in (root / "tests/run_android_api_ci.sh").read_text()
    else:
        assert "refs/heads/dev/5.4.2-stable-candidate" in workflow
        assert "v" + version + " " in workflow and "--prerelease" in workflow
        assert current["rak_car"][0]["version"] == "2.0.1-rc.20"
elif not is_nonpublishing_full:
    assert "refs/heads/rc/" + version in workflow
assert "https://rak-feedback.kirik19942606.workers.dev/?project=RAK-HA" in (java / "MainActivity.java").read_text()
assert "previous-stable.apk" in workflow and "previous-current.apk" in workflow
if is_nonpublishing_full:
    assert "gh release create" not in autostart_stable_workflow and "refs/heads/rc/" not in autostart_stable_workflow
else:
    assert ("--prerelease" in workflow and "--latest=true" in workflow) if is_candidate else ("--latest=true" in workflow and "gh release create v" + version in workflow)
assert "for(JSONObject e:displayEntities())if(slotSensor(e))" in cloud and "slotAllowed(" not in cloud
assert "slotOptionKey(e)" in cloud and "dashboardValue(e,s,m)" in cloud
assert "github.event_name != 'pull_request'" in workflow

# 4.7.4: offline export, route isolation and secret-free diagnostics.
connection_log=(java/"RakConnectionLog.java").read_text()
pair_settings=(java/"RakPairingScreen.java").read_text()
profiles=(java/"RakApiProfiles.java").read_text()
assert "getNoBackupFilesDir()" in connection_log and "65536" in connection_log
assert "getMessage()" not in connection_log and "printStackTrace" not in connection_log
assert "ACTION_CREATE_DOCUMENT" in main and "RakConnectionLog.write" in main
assert "Скачать логи" in pair_settings and "Очистить логи" in pair_settings
assert "RakApiSession.connectAt" in profiles and "session.capabilities()" in profiles
assert "5000,15000,30000,60000,120000" in cloud

# 5.0 HTTPS transport gate: no legacy mobile wire, no trust-all or automatic HTTP retry.
transport=(java/"RakApiTransport.java").read_text()
wire=(java/"RakApiWire.java").read_text()
identity=(java/"RakApiIdentity.java").read_text()
assert "/api/rak_ha/v2/" in wire and "/api/rak_ha/v1/" not in wire
assert "SSLEngine" not in transport and "newWebSocket" not in transport and "X-RAK-Session" in transport
assert "retryOnConnectionFailure(false)" in transport and "followRedirects(false)" in transport
# Route race is restricted to anonymous admission. Pairing/address edits and auth stay single-route.
assert "LOCAL_PRIORITY_MS=200" in transport and "newFixedThreadPool(2" in transport
assert "results.submit(lan);results.submit(wan)" in transport and "lan.abandonBeforeConnection()" in transport
assert "lan.abandonUnless(winner);wan.abandonUnless(winner)" in transport
assert "RakApiTransport.openRaced(" in (java/"RakApiSession.java").read_text()
assert "RakApiTransport.openPreferred(" in identity
assert "AUTH_CHALLENGE" not in transport and "RACE_FALLBACK" in transport
assert 'json.getInt("pairing_version") != 2' in identity


# 5.1: LAN permission is checked before a session; no server or security downgrade.
assert "compileSdk 37" in gradle and "targetSdk 37" in gradle and "minSdk 29" in gradle
assert "android.permission.ACCESS_LOCAL_NETWORK" in (app/"src/main/AndroidManifest.xml").read_text()
assert "RakLanPermission.REQUEST" in main and "requestPermissions" in pair_settings
assert "trace.localPermissionMissing()" in transport and "trace.begin(LAN_PERMISSION)" in transport
assert "local_network_permission" in connection_log and "LAN_PERMISSION" in connection_log
assert "setCentered()" in pair_settings and "showApprovalDialog()" in pair_settings
assert "UiInsets.apply(getWindow(),bannerHost,true)" in main
assert "UiInsets.apply(a.getWindow(),scroll,true)" in gate

assert "registerDefaultNetworkCallback" in cloud and "unregisterNetworkCallback" in cloud
assert "onLinkPropertiesChanged" in cloud and "onCapabilitiesChanged" in cloud
assert "ACCESS_FINE_LOCATION" not in (app/"src/main/AndroidManifest.xml").read_text()
assert "ACCESS_COARSE_LOCATION" not in (app/"src/main/AndroidManifest.xml").read_text()

# Active profile isolation and RC channel checks.
vehicles=(java/"VehicleProfiles.java").read_text()
assert "putString(ACTIVE,target).putLong(EPOCH" in vehicles and "synchronized(SecureStorage.class)" in vehicles
assert "VehicleProfiles.credentialPrefixes(p)" in storage and "VehicleProfiles.anyCredential" in storage
assert "VehicleProfiles.scope(p)" in cloud and "VehicleProfiles.choose(a)" in cloud
assert "trashButton(a,id" in vehicles and "confirmRemove(a,id,true)" in vehicles and "confirmRemove(a,id,false)" in vehicles
assert "VehicleProfiles.current(prefs,vehicleProfile)" in auth and "VehicleProfiles.token(c)" in widgets
assert "VehicleProfiles.token(c)" in smswidget and "VehicleProfiles.current" in (java/"RakApiVehicle.java").read_text()
assert "VehicleProfiles.current" in (java/"WidgetRefreshWork.java").read_text()
assert "UpdatePolicy.candidate(current)" in updates and 'j.optBoolean("prerelease")' in updates and "releases/latest" in updates

# Pandora's Android login must require only the account credentials; no user-supplied token/client fields.
assert 'api.pandoraLogin(user,pass);' in (java / 'ExternalSettings.java').read_text()
assert 'JSONObject pandoraLogin(String username,String password)' in (java / 'DirectCloudApi.java').read_text()
external_settings = (java / 'ExternalSettings.java').read_text()
assert 'api.starApplication(id,secret)' in external_settings and 'config.value("STARLINE_APP_ID")' not in external_settings and 'config.value("STARLINE_APP_SECRET")' not in external_settings
assert 'api.zontToken(user,pass,config.value("ZONT_CLIENT_EMAIL"))' in external_settings
assert 'field("Свой App ID",false)' in external_settings and 'field("Свой App Secret",true)' in external_settings and 'field("Собственный токен"' not in external_settings
assert not (app / "src/release/assets/rak_provider_config.json").exists(), "Do not commit distribution configuration"
assert 'secrets.STARLINE_APP_SECRET' not in workflow and 'secrets.STARLINE_APP_ID' not in workflow and 'generate_provider_config.py' in workflow

# Both source pickers must use the same validated catalog, and the real UI probe must exercise all new providers.
assert 'OnlineSettings.validSource(newSource)' in vehicles and 'SETUP_SOURCES=(VariantFeatures.SMS||VariantFeatures.COMPOSER)?new String[]{"ha","tecel","pandora","starline","zont","sms"}:new String[]{"ha","tecel","pandora","starline","zont"}' in vehicles
assert 'SETUP_LABELS' in vehicles and 'Только SMS' in vehicles
assert 'ed.putString("direct_provider",newSource)' in vehicles
online_ui = (java/'OnlineSettings.java').read_text()
assert 'chooseSource(a,false)' in online_ui and 'chooseSource(a,true)' in online_ui
assert 'connectionSources(includeHa)' in online_ui and 'connectionLabels(providers)' in online_ui
assert 'VehicleProfiles.current(a.prefs,profile)' in online_ui
assert 'void settingsBack(Runnable action){}' in main and 'settingsTrail.removeLast()' in main
assert 'retainDirect(c,e)' in snapshot and 'values.keySet().retainAll(next.keySet())' in snapshot
assert 'oldSpeed(displayState(id),System.currentTimeMillis())' in cloud


assert 'diagram.updateFields(doors,offline,doorOld,lock,lockOld,guard,guardOld' in cloud
assert 'manualTecelGuard' in cloud and 'fieldAt(selected,"guard")<=action.started' in cloud

# 5.4: UI changes must retain profile and refresh isolation.
binding=(java/"WidgetBinding.java").read_text()
assert "WidgetBinding.invalidate(p,ed,target)" in vehicles
assert "WidgetBinding.permitted(prefs,widgetId)" in auth and "WidgetBinding.permitted(settings,id)" in widgets
assert "VehicleProfiles.drafting(p)" in cloud and "VehicleProfiles.drafting(prefs)" in main
assert "WidgetRead.markQueued(c)" in (java/"WidgetRefreshWork.java").read_text()
assert "WidgetRead.clearQueued(c)" in (java/"WidgetRefreshWork.java").read_text()
assert "widget_button_loading" in widgets and "widget_guard_loading" in widgets and "MotionUi.enabled()" in widgets
assert "ConnectionHelp.attach(a,provider)" in external_settings

# RC2 candidate validation never deletes old direct credentials until a read-only account list succeeds.
tecel_setup=(java/"TecelSetup.java").read_text()
assert "validationOnly" in tecel_client and "if(validationOnly){close();listener.devices(list);return;}" in tecel_client
assert "edit.commitDirect" in tecel_setup and "if(!current())" in tecel_setup
assert "replaceTecel(" not in online and "new TecelSetup" in online

assert 'ArchivedVehicleSettings.show(a,id)' in vehicles and 'smsSettingsFor(target)' in main
assert 'SecureStorage.writeProfile' in main and 'static synchronized void writeProfile' in storage

profile_widget=(java/'ProfileWidgetRead.java').read_text()
assert 'SecureStorage.readProfileText' in profile_widget and 'VehicleProfiles.swap' not in profile_widget
# The unified authorization guard is mandatory for every direct Tecel command.
tecel_command_guard=tecel_client.split("String commandBlockReason(String device,String key){",1)[1].split("boolean confirmedCommandAvailable(",1)[0]
for required_guard in ("explicitReadOnly", "closed", "!listed", "!handshake", "!watchConfirmed", "watchRequest>=0", "!commands.isEmpty()", "!hubConnected()", "restriction(context)", "!limit.isEmpty()", "!watchedDevice(id)", "controlDenied.contains(id)", "streamStartRights.denied(id)", "TecelModel.manualCapability", "explicitCommandGrant.getAsBoolean()", "device.equals(selectedOnly)"):
    assert required_guard in tecel_command_guard, required_guard
assert "return commandBlockReason(device,key).isEmpty();" in tecel_client.split("boolean confirmedCommandAvailable(String device,String key){",1)[1].split("int manualSessionCommand(",1)[0]
assert "return c!=null&&c.getConnectionState()==HubConnectionState.CONNECTED;" in tecel_client.split("boolean hubConnected()",1)[1].split("void postLater",1)[0]
tecel_command_body=tecel_client.split("int command(String device,String key)throws Exception{",1)[1]
assert tecel_command_body.index("if(!confirmedCommandAvailable(device,key))") < tecel_command_body.index("invokeAsync(target,")
assert 'ProfileWidgetRead.cache(c,pinned)' in widgets and 'archived&&!ProfileWidgetCommand.supported(route)?-1:allowedAction' in widgets

profile_command=(java/'ProfileWidgetCommand.java').read_text()
assert 'ProfileWidgetCommand.dispatch' in auth and 'SecureStorage.checkProfileAccess' in auth
assert 'executeConfirmedCommand' in profile_command and 'VehicleProfiles.swap' not in profile_command
assert 'online_identity' in auth and 'online_identity' in widgets

profile_tecel=(java/'ProfileTecelCommand.java').read_text()
assert 'explicitCommandGrant.getAsBoolean()' in (java/'TecelClient.java').read_text()
assert 'VehicleSafety.observe' in profile_tecel and 'attempted.set(true)' in profile_tecel and 'VehicleProfiles.swap' not in profile_tecel

profile_edit=(java/'ProfileConnectionEdit.java').read_text()
assert 'SecureStorage.writeProfile' in profile_edit and 'VehicleProfiles.swap' not in profile_edit
assert 'archived_online_settings' in main and 'edit.current()' in external_settings

profile_pair=(java/'ProfileRakPairing.java').read_text()
assert 'SecureStorage.writeProfile' in profile_pair and 'session.capabilities()' in profile_pair and 'VehicleProfiles.swap' not in profile_pair
assert 'scoped.promote' in (java/'RakPairingScreen.java').read_text()

assert 'createDraft(a.prefs,id,source,a.page)' in vehicles and 'promoteDetachedDraft' in vehicles and 'discardDetachedDraft' in vehicles
assert 'VehicleProfiles.draftId(prefs)' in main

assert 'open_widget_target' in widgets and 'processWidgetOpen' in main
assert 'connectionForm.save(out)' in main and 'connectionForm.secret(pin)' in main

assert 'ArchivedSensorSettings.show' in main and 'ProfileWidgetRead.Route route=archivedRoute' in scenario_ui

assert "ConnectionProgress.set(progress,true)" in tecel_setup and "ConnectionProgress.set(progress,false)" in tecel_setup


# 5.4.1: calculated sensors remain a presentation-only projection; no computed
# values can enter the trusted live registry or server history/command paths.
custom = (java/"CustomSensors.java").read_text()
assert "customSensors.append(shown)" in cloud and "rawDisplayEntities()" in cloud
assert "c.entities.get(b.id)" in custom and "c.states.get(b.id)" in custom
assert "c.entities.put(" not in custom and "c.states.put(" not in custom
assert "Циклическая зависимость" in custom and "Нет числового значения" in custom
assert '"custom_sensors:"' in vehicles and '"sensor_precision:"' in vehicles
assert "SensorPrecisionSettings" in cloud and "SensorPrecisionSettings" in widgets and "SensorPrecisionSettings" in history
assert "SensorCalculationChecks" in workflow
assert "gh release create v5.4.4 " in workflow and "--latest=true" in workflow
assert 'git/ref/heads/rc/5.4.4' in workflow and 'test "$(gh api' in workflow
assert "sync-main-5-4-2:" not in workflow  # historical one-off synchronization only

# Tested Tecel maintainer guidance: ordinary mobile subscription and stable IDs.
tecel_setup = (java / "TecelSetup.java").read_text()
assert 'watched=watchTarget(list,selectedOnly!=null?selectedOnly:listener.selectedDevice())' in tecel
assert 'target.equals(String.valueOf(id))){result.put(id);break;}' in tecel
assert 'String selectedDevice(){return current()?selected:"";}' in cloud
assert '!device.equals(selected)||!devices.containsKey(device)' in cloud
assert 'long id=d==null?-1:d.optLong("device_id",-1)' in tecel_setup
assert 'edit.commitDirect("tecel",device,name' in tecel_setup
assert 'json("device_ids",watched)' in tecel and 'keep_offline' not in tecel
cloud_identity = (java / "CloudScreen.java").read_text()
assert 'String id=String.valueOf(n)' in cloud_identity and 'devices.put(id,obj("id",id' in cloud_identity
assert 'Math.min(60000,5000L<<Math.min(attempt++,4))' in cloud_identity

# Initial Tecel observation is selected-device/session scoped; only one bounded recovery.
assert 'initialTecelAcknowledged(session)' in cloud and 'clearInitialTecel();closeHistory()' in cloud
assert 'client.initialSnapshot(device,()->session==gen' in cloud and 'initialTecelRetry' not in cloud
assert 'initialObservation.acknowledge(postNow());listener.subscriptionConfirmed()' in tecel
assert 'initialObservation.reserveFallback(admitted)' in tecel
assert 'directStartupPending()' in cloud and 'TecelModel.vehicleTelemetry(state)' in tecel
initial_policy = (java / 'LinkStatus.java').read_text().split('boolean reserveFallback(boolean eligible)',1)[1].split('\n  }',1)[0]
assert 'return eligible;' in initial_policy and 'initialObservation.lacksDashboardState()' in tecel and 'scheduleInitial(initialRecovery);' in tecel
assert 'listener.subscriptionConfirmed()' in tecel and 'watchRequest<0&&commands.isEmpty()&&!historyBusy()' in tecel

assert 'HUB=BASE+"/prod/das/Control"' in tecel
assert '"/prod/das/Control".equals(path)||"/prod/das/Control/negotiate".equals(path)' in tecel

assert 'manual_command_actions' in (java / 'RakApiVehicle.java').read_text()
assert 'controlDenied.contains(id)' in tecel
assert '&&"Disconnected".equals(manualSessionStates.get(id))' not in tecel

assert "confirmedCommandAvailable" in (java/"WidgetTecel.java").read_text() and "confirmedCommandAvailable" in profile_tecel
assert "choose_guard" not in widgets and "showChoice()" not in auth
assert "tecel_session_independent" in cloud and "LinkStatus.cloudColor" in cloud

assert "boolean actionStale=independent?!valid||failed:stale;" in widgets
assert widgets.count("archived&&!ProfileWidgetCommand.supported(route)?-1:allowedAction") == 3
assert widgets.count("busy||i<0?read(c,id,kind):launch(c,id,ACTIONS[i],selected)") == 2
assert "LinkStatus.sessionLabel(v)" in cloud

assert "void chooseHaManual(" not in cloud and "void chooseUnknown(" not in cloud
assert "boolean enabled=k>=0&&usableCommand(k)" in cloud
if is_autostart_stable:
    assert 'LinkStatus.observationRecent(p.getLong("autostart_checked",0),now)' in widgets
    # Both widget layouts consume the same action that is re-authorized before transport.
    assert "group==0?desiredAction(0,actionStale,guard,engine):shownEngine" in widgets
    assert "TecelStartAttempts.blocksWidgetStart" in widgets and "TecelStartAttempts.veto" in widgets
    for filename in ("WidgetTecel.java", "ProfileTecelCommand.java"):
        transport=(java/filename).read_text()
        assert "TecelStartAttempts.reserve" in transport and "client.boundHumanStartSupported" in transport
else:
    assert "desiredAction(group,actionStale,guard,commandEngine)" in widgets

ha_finished=cloud.split("void rakCommandFinished(",1)[1].split("void resetSource(",1)[0]
assert "a.notice(result)" not in ha_finished
assert 'endAction(false,"Команда не выполнена",result)' in ha_finished
assert "actionTimeout.run();return;" in ha_finished
assert "forgetCommandFeedback" not in cloud

# RC9: one notification per ready version and one form error.
assert "last_notified_ready_version" in updates
assert "stopWaiting(msg,true,true);a.notice(msg)" not in external_settings
assert "showInterruptedFeedback" not in cloud and "rememberCommandFeedback" not in cloud and "command_feedback" not in cloud
assert "Стоп означает отмену автозапуска" not in cloud

# RC9: widgets share the same observed-state confirmation, no intermediate acceptance.
widget_command=(java/"WidgetCommand.java").read_text()
assert "RakCommandObservation.confirmed" in widget_command
assert "WidgetCommand.observeHa" in profile_command
assert "RakApiVehicle.result(response)" not in widget_command+profile_command
assert "session.state()" in widget_command.split("static boolean observeHa(",1)[1].split("static void execute(",1)[0]
assert "executeConfirmedCommand" not in widget_command.split("static boolean observeHa(",1)[1].split("static void execute(",1)[0]
assert "resultSuccess?" in widgets and "Проверьте авто" in widgets

assert "5.4.2-rc.8" in workflow and "previous-rc8.sha256" in workflow
assert "5.4.2-rc.9" in workflow and "previous-rc9.sha256" in workflow

# RC10 -> stable candidate: foreground resume refreshes live sessions and retries dead ones.
assert "if(external!=null){" in cloud and "else external.refresh();" in cloud
assert "else rakLive.refresh();" in cloud and "tecel.refreshSnapshot(selected);" in cloud
assert "boolean running()" in (java/"RakDashboard.java").read_text()
assert "extraActionsButton.setVisibility(View.GONE)" in main
assert "ExtraVehicleActions.editorAvailable(this)?View.VISIBLE:View.GONE" in cloud
extra_actions=(java/"ExtraVehicleActions.java").read_text()
assert "editorAvailable(CloudScreen c)" in extra_actions
assert "surface.setStroke" in extra_actions and "Переместить выше" in extra_actions
assert 'getBoolean(visibilityPref()+\":hide_missing\",true)' in cloud
assert 'getBoolean(pref+\":hide_missing\",true)' in (java/"ArchivedSensorSettings.java").read_text()
assert 'star("device/"+id+"/ctrls_library",null)' in (java/"DirectCloudApi.java").read_text()
assert "STARLINE_CONTROL_TTL_MS" in (java/"DirectCloudApi.java").read_text()
assert 'return known==6?"Всё закрыто":"";' in cloud
if is_nonpublishing_full:
    assert 'doorStatusSummary(open,known,!nativeHa&&doorsCached)' in cloud
    assert "if(doorOld[i])continue;" in cloud  # stale door members never hide a separate, current open one
else:
    assert 'doorStatusSummary(open,known,doorsCached)' in cloud

# RC10 -> stable candidate UX and transport regressions.
assert 'return known==6?"Всё закрыто":"";' in cloud
assert 'extraActionsButton.setVisibility(ExtraVehicleActions.editorAvailable(this)?View.VISIBLE:View.GONE)' in cloud
assert 'star("device/"+id+"/ctrls_library",null)' in (java/"DirectCloudApi.java").read_text()
assert 'STARLINE_CONTROL_TTL_MS' in (java/"DirectCloudApi.java").read_text()

# First foreground read is independent of route changes; honor pending backoff and security.
assert "checkRoute();ensureForegroundConnection();" in cloud
assert "ui.hasCallbacks(retry)" in cloud
assert "if(activeNetwork()!=null)connect();" in cloud
external_live=(java/"ExternalCloudSession.java").read_text()
if is_autostart_stable:
    assert "ReadRecovery.minimumWait" in external_live and "ReadRecovery.coldDelay" in external_live and "initialPandoraReads<3" in external_live
    assert 'ReadRecovery.savedDevice(saved,selection)' in cloud and 'device.equals(c.p.getString("external_device",""))' in external_live
    assert 'ReadRecoveryChecks' in autostart_stable_workflow
    dashboard=(java/"RakDashboard.java").read_text()
    assert 'refreshProviderAfterSnapshot(s,caps,state,stateAllowed)' in dashboard and '"vehicle_refresh_available"' in dashboard
    assert 'call("vehicle.refresh",null)' in (java/"RakApiSession.java").read_text() and 'HaVehicleRefreshChecks' in autostart_stable_workflow
else:
    assert "readStarted?" in external_live and "initialPandoraReads<3" in external_live
assert "schedule(10000)" in external_live

assert 'api/devices/wakeup' in (java/'DirectCloudApi.java').read_text()
assert 'reservePandoraWake()' in external_live and '300000L' in external_live
assert 'external.manualRefresh()' in cloud

# RC13: command reads are bounded and never repeat vehicle control.
assert "rakLive!=null)startBurst()" in cloud
assert "pendingAction.sentWall=System.currentTimeMillis();pendingAction.request=tecel.command(device,key)" in cloud
assert "source.refreshAfterCommand(device)" not in cloud and "pendingAction==awaiting" not in cloud
assert "if(post==attempt&&ok&&!closed)armPost(attempt)" in tecel_client
assert "p.window.readAt(t)" in tecel_client and "readSnapshot(p.device,p)" in tecel_client
post_clock=(java/"TecelAfterCommand.java").read_text()
assert all(x in post_clock for x in ("count>=2", "count==0?5000:15000", "last+10000", "at<started+20000"))
assert all("postConfirmed(request)" in text and "postReadCurrent(" in text for text in
           ((java/"WidgetTecel.java").read_text(),(java/"ProfileTecelCommand.java").read_text()))

if is_autostart_stable:
    assert "startCommandReads();" in external_live and "AutostartState.acceptPostCommandRead" in external_live
    assert "reads<3" in (java / "AutostartState.java").read_text()
else:
    assert "startCommandReads();" in external_live and "commandReads>=3" in external_live
assert "cachedLocation" in (java/"RakDashboard.java").read_text()

cloud_screen = (java / "CloudScreen.java").read_text()
assert 'LinkStatus.cloudLabel(sourceName,dotColor)+(direct||dotColor!=LinkStatus.ONLINE?"":(" · "+(backupRoute?"удалённо":"локально")))' in cloud_screen
widgets = (java / "VehicleWidgets.java").read_text()
assert 'v.setTextViewText(BUTTON_LABELS[group],pending?"Ожидание…":label);' in widgets

assert "RAK HA 5.4.2 Stable" in (root / "docs/RELEASE_5.4.2.md").read_text()
