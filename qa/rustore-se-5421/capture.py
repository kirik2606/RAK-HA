"""QA-only capture of an already signed APK; never build, sign or call a provider."""
import subprocess,time,os,pathlib,re,hashlib,xml.etree.ElementTree as ET,traceback,shutil
from PIL import Image
root=pathlib.Path(os.environ['RUNNER_TEMP']); out=root/'rustore-captures';out.mkdir(exist_ok=True)
pkg='ru.rak.ha.se';proven=[];w,h=1080,1920
def run(*a,timeout=60):return subprocess.check_output(list(map(str,a)),timeout=timeout,stderr=subprocess.STDOUT).decode(errors='replace').strip()
def adb(*a):return run('adb',*a)
def sh(*a):return adb('shell',*a)
def req(c,m):
 if not c:raise RuntimeError(m)
def ui():
 for i in range(5):
  try:
   sh('uiautomator','dump','/data/local/tmp/qa-store-ui.xml')
   return ET.fromstring(adb('exec-out','cat','/data/local/tmp/qa-store-ui.xml'))
  except (ET.ParseError,subprocess.CalledProcessError):time.sleep(.4)
 raise RuntimeError('No Android accessibility window')
def words(u):return [n.get('text','') for n in u.iter('node') if n.get('package')==pkg and n.get('text')]
def nodes(u,label,part=False,desc=False):
 for n in u.iter('node'):
  if n.get('package')!=pkg:continue
  if desc: fields=[n.get('content-desc','')]
  else:fields=[n.get('text',''),n.get('content-desc','')]
  if not any((label in f if part else f==label) for f in fields):continue
  v=list(map(int,re.findall(r'\d+',n.get('bounds',''))))
  if len(v)==4 and v[2]>v[0] and v[3]>v[1]:yield (n,v)
def scroll(down=True):
 sh('input','swipe','550', '1520' if down else '600','550','580' if down else '1500','410');time.sleep(.3)
def tap(label,part=False,desc=False,scrolls=0):
 for i in range(scrolls+1):
  u=ui(); hits=list(nodes(u,label,part,desc))
  if hits:
   n,v=hits[-1]; print('tap',label,flush=True)
   sh('input','tap',str((v[0]+v[2])//2),str((v[1]+v[3])//2));time.sleep(.65);return
  if i<scrolls:scroll()
 raise RuntimeError('Cannot find '+label+' : '+str(words(u)[:14]))
def see(label,part=True):
 for i in range(4):
  u=ui()
  if list(nodes(u,label,part)):return u
  time.sleep(.5)
 raise RuntimeError('Page did not show '+label+' : '+str(words(u)[:14]))
def shot(file,check):
 u=see(check); labels=words(u); req(any(x.startswith('RAK HA SE') for x in labels),'Wrong brand for '+file)
 focus=sh('dumpsys','window')+'\n'+sh('dumpsys','activity','activities')
 req(any(pkg in l for l in focus.splitlines() if 'mCurrentFocus' in l or 'mFocusedApp' in l or 'topResumedActivity' in l or 'mResumedActivity' in l),'Outside SE window '+file)
 p=out/(file+'.png')
 with p.open('wb') as f:subprocess.run(['adb','exec-out','screencap','-p'],stdout=f,check=True)
 im=Image.open(p).convert('RGB');req(im.size==(w,h),'wrong native screenshot dimensions')
 sample=im.resize((160,280));req(len(set(sample.getdata()))>90,'blank or protected screen; will not bypass')
 # Lossless PNG optimization only: no overlays, no fabricated UI.
 im.save(p,format='PNG',optimize=True);req(p.stat().st_size<3_000_000,'screenshot too large')
 proven.append((p.name,hashlib.sha256(p.read_bytes()).hexdigest(),check))
 print('capture',p.name,p.stat().st_size,flush=True)
def reset_settings():tap('Настройки',desc=True);see('Автомобиль и приложение')
def recover():
 sh('input','keyevent','4');time.sleep(.5)
def optional(f):
 try:f()
 except Exception as e:print('Optional screen not captured:',str(e)[:800],flush=True)
def main():
 print('SDK',sh('getprop','ro.build.version.sdk'),flush=True)
 sh('wm','size','1080x1920');sh('wm','density','300');sh('settings','put','system','font_scale','1.0')
 sh('settings','put','system','accelerometer_rotation','0');sh('settings','put','system','user_rotation','0')
 sh('svc','wifi','disable');sh('svc','data','disable');sh('input','keyevent','82')
 p=root/'se-prepared.apk';req(hashlib.sha256(p.read_bytes()).hexdigest()=='437af83703b90f8bc15ea1cbb7f16f3242ada0391045fe9e4597e560c3205126','wrong input APK')
 req('Success' in adb('install',p),'Install failed');dump=sh('dumpsys','package',pkg)
 req('versionName=5.4.21' in dump and 'versionCode=161 ' in dump,'wrong SE version')
 req('Status: ok' in sh('am','start','-W','-n',pkg+'/ru.rak.ha.MainActivity'),'no launcher');time.sleep(2)
 tap('Принимаю условия',scrolls=12)
 u=ui()
 if not list(nodes(u,'RAK HA SE · ДЕМОРЕЖИМ',True)):
  if list(nodes(u,'Добро пожаловать')):tap('Демонстрационный режим',scrolls=8)
  elif list(nodes(u,'Настройки')):tap('Настройки',desc=True);tap('Демонстрационный режим',scrolls=6)
 shot('01-Demo-Car','Демонстрационный режим')
 tap('Автомобиль · следующая карточка',part=True,desc=True,scrolls=3);shot('02-Demo-Sensors','Датчики · следующая карточка')
 tap('Шаблоны SMS',desc=True);shot('03-SMS-Templates','Деморежим · шаблоны SMS')
 reset_settings();shot('04-Demo-Settings','Автомобиль и приложение')
 tap('Виджеты',scrolls=6);shot('05-Widgets','Рабочий стол Android')
 reset_settings()
 def look():
  tap('Оформление',scrolls=6);shot('06-Appearance','Тема и акцентный цвет');reset_settings()
 optional(look)
 # Go back to the start of Settings after scrolling when needed.
 reset_settings();scroll(False);scroll(False)
 tap('Подключить мой автомобиль',scrolls=4);see('Выберите способ подключения')
 # Prefer a complete provider list; do not enter a connection, permission or credential screen.
 if not list(nodes(ui(),'ZONT',True)):scroll()
 shot('07-Providers','Призрак (Tecel)')
if __name__=='__main__':
 try:main()
 finally:
  (out/'capture-proof.txt').write_text('RAK HA SE signed APK 437af83703b90f8bc15ea1cbb7f16f3242ada0391045fe9e4597e560c3205126\nru.rak.ha.se versionName=5.4.21 versionCode=161. API 35. Native adb screencap at 1080x1920; no provider credentials, car or SMS commands.\n'+''.join(f'{name}  {h}  {label}\n' for name,h,label in proven))
