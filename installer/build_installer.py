"""Create a native jpackage app image and DMG/EXE. Run on the target OS, JDK 21.
Only verified stock JMeter archive and pinned upstream overlay are accepted.
"""
import argparse,hashlib,os,pathlib,platform,shutil,subprocess,sys,tarfile,urllib.request
ROOT=pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/"scripts"))
from package_plugin import UPSTREAM_SHA256, ARTIFACT_NAME, BRIDGE_VERSION, jmeter_version,sha256
from run_standalone import validate_artifact
JMETER_SHA512='5978a1a35edb5a7d428e270564ff49d2b1b257a65e17a759d259a9283fc17093e522fe46f474a043864aea6910683486340706d745fcdf3db1505fd71e689083'
JMETER_URL='https://archive.apache.org/dist/jmeter/binaries/apache-jmeter-5.6.3.tgz'
UPSTREAM_URL='https://github.com/QAInsights/jmeter-ai/releases/download/v4.1.1/jmeter-agent-4.1.1.jar'
NAME='JMeter MCP'
# CFBundleVersion requires a nonzero first component; this is the installer build version only.
INSTALLER_VERSION='1.14.2'
def run(*cmd): subprocess.run([str(x) for x in cmd],check=True)
def digest(p,algo):
 with p.open('rb') as f:return hashlib.file_digest(f,algo).hexdigest()
def download(url,p,algo,expected):
 if p.exists():
  if digest(p,algo)!=expected:raise ValueError(f'Unexpected cached digest: {p.name}')
  return
 tmp=p.with_suffix(p.suffix+'.part')
 with urllib.request.urlopen(url,timeout=120) as r, tmp.open('xb') as dest:shutil.copyfileobj(r,dest)
 if digest(tmp,algo)!=expected:tmp.unlink();raise ValueError('Downloaded dependency digest mismatch')
 tmp.rename(p)
def main():
 p=argparse.ArgumentParser(description=__doc__)
 p.add_argument('--output',type=pathlib.Path,required=True)
 p.add_argument('--java-home',type=pathlib.Path,default=os.environ.get('JAVA_HOME'))
 p.add_argument('--jmeter-archive',type=pathlib.Path);p.add_argument('--feather-wand-jar',type=pathlib.Path)
 p.add_argument('--plugin-jar',type=pathlib.Path,help='Optional already-built verified overlay; otherwise compile from current source')
 p.add_argument('--image-only',action='store_true');p.add_argument('--package-existing-image',action='store_true')
 a=p.parse_args();system=platform.system();assert system in ('Darwin','Windows'),'Native macOS or Windows required'
 java=a.java_home.resolve();out=a.output.resolve();exe='.exe' if system=='Windows' else ''
 def tool(name):return java/'bin'/(name+exe)
 image_dir=out/'image';image=image_dir/(NAME+'.app' if system=='Darwin' else NAME)
 def package():
  assert image.is_dir()
  pkgdir=out/'packages';pkgdir.mkdir(exist_ok=False)
  if system=='Darwin':
   # hdiutil packages the native jpackage app without Finder/osascript automation.
   # Useful in CI and restricted desktop sessions; drag-to-Applications alias is local.
   disk_source=out/'dmg-content';disk_source.mkdir(exist_ok=False)
   shutil.copytree(image,disk_source/image.name,symlinks=True)
   (disk_source/'Applications').symlink_to('/Applications',target_is_directory=True)
   run('/usr/bin/hdiutil','create','-volname',NAME,'-srcfolder',disk_source,'-fs','HFS+','-format','UDZO',pkgdir/'JMeter MCP.dmg')
  else:
   run(tool('jpackage'),'--type','exe','--app-image',image,'--dest',pkgdir,'--name',NAME,'--app-version',INSTALLER_VERSION,'--vendor','JMeter MCP community','--win-per-user-install','--win-menu','--win-shortcut','--win-menu-group','JMeter MCP','--install-dir','JMeter MCP Program','--verbose','--win-upgrade-uuid','464e4384-14a0-4a31-9e01-d8cc53424a11')
  files=list(pkgdir.glob('*.dmg' if system=='Darwin' else '*.exe'));assert len(files)==1
  pkg=files[0]; platform_name='macos' if system=='Darwin' else 'windows'; arch={'aarch64':'arm64','arm64':'arm64','AMD64':'x64','x86_64':'x64'}.get(platform.machine(),platform.machine());target=pkgdir/f'JMeter-MCP-{BRIDGE_VERSION}-{platform_name}-{arch}{pkg.suffix}';pkg.rename(target);pkg=target; checksum=pkg.with_name(pkg.name+'.sha256');checksum.write_text(sha256(pkg)+'  '+pkg.name+'\n')
  print('Installer:',pkg.name,'SHA-256:',sha256(pkg),flush=True)
 if a.package_existing_image: package();return
 if out.exists():raise FileExistsError('Choose new output; never overwrite prior builds')
 out.mkdir(parents=True);cache=out/'dependencies';cache.mkdir()
 tgz=a.jmeter_archive.resolve() if a.jmeter_archive else cache/'apache-jmeter-5.6.3.tgz'
 if not a.jmeter_archive: download(JMETER_URL,tgz,'sha512',JMETER_SHA512)
 if digest(tgz,'sha512')!=JMETER_SHA512:raise ValueError('Stock JMeter SHA-512 mismatch')
 extract=out/'stock';extract.mkdir()
 with tarfile.open(tgz,'r:gz') as archive:
  # Verified archive; safe filter also rejects unsafe entries.
  archive.extractall(extract,filter='data')
 jm=extract/'apache-jmeter-5.6.3'; assert jmeter_version(jm)=='5.6.3'
 jar=a.plugin_jar.resolve() if a.plugin_jar else out/'plugin'/ARTIFACT_NAME
 if not a.plugin_jar:
  feather=a.feather_wand_jar.resolve() if a.feather_wand_jar else cache/'jmeter-agent-4.1.1.jar'
  if not a.feather_wand_jar:download(UPSTREAM_URL,feather,'sha256',UPSTREAM_SHA256)
  run(sys.executable,ROOT/'scripts/package_plugin.py','--jmeter-home',jm,'--feather-wand-jar',feather,'--output',jar.parent,'--javac',tool('javac'))
 validate_artifact(jar)
 stage=out/'input';stage.mkdir()
 shutil.copytree(jm,stage/'jmeter')
 shutil.copy2(jar,stage/'jmeter/lib/ext'/ARTIFACT_NAME)
 # Keep genuinely clean stock engine for optional native worker adapter.
 shutil.copytree(jm,stage/'stock-jmeter')
 helpers=stage/'helpers';helpers.mkdir()
 for f in ('distributed_lab.py','worker_inventory.py','package_plugin.py','compatibility.py'):shutil.copy2(ROOT/'scripts'/f,helpers/f)
 shutil.copy2(ROOT/'LICENSE',helpers/'LICENSE')
 shutil.copy2(ROOT/'browser/record-har.cjs',helpers/'record-har.cjs')
 shutil.copytree(ROOT/'fixtures',helpers/'fixtures',ignore=shutil.ignore_patterns('__pycache__','*.pyc'))
 classes=out/'classes';classes.mkdir()
 # Use the three verified JMeter Jackson jars, already bundled in the stock distribution.
 jackson=sorted((stage/'jmeter/lib').glob('jackson-*.jar'))
 assert len(jackson)==3 and all(p.name in {'jackson-annotations-2.16.1.jar','jackson-core-2.16.1.jar','jackson-databind-2.16.1.jar'} for p in jackson)
 run(tool('javac'),'--release','17','-encoding','UTF-8','-cp',os.pathsep.join(map(str,jackson)),'-d',classes,ROOT/'installer/Launcher.java',ROOT/'installer/McpBridge.java')
 mf=out/'launcher.mf'
 # Manifest continuation lines keep the JVM classpath valid without copying dependencies.
 paths=' '.join('jmeter/lib/'+x.name for x in jackson)
 manifest='Manifest-Version: 1.0\nMain-Class: Launcher\n'
 line='Class-Path: '+paths
 while len(line)>70:
  manifest+=line[:70]+'\n';line=' '+line[70:]
 manifest+=line+'\n\n';mf.write_text(manifest,encoding='ascii')
 run(tool('jar'),'--create','--file',stage/'launcher.jar','--manifest',mf,'-C',classes,'.')
 # A console-capable companion executable inside the same application: one MCP command.
 bridge_cfg=out/'bridge.properties';bridge_cfg.write_text('arguments=--mcp\n'+('win-console=true\nwin-menu=false\nwin-shortcut=false\n' if system=='Windows' else ''))
 runtime=out/'runtime'
 run(tool('jlink'),'--add-modules','ALL-MODULE-PATH','--strip-debug','--no-man-pages','--no-header-files','--output',runtime)
 image_dir.mkdir()
 args=['--type','app-image','--name',NAME,'--app-version',INSTALLER_VERSION,'--input',stage,'--main-jar','launcher.jar','--main-class','Launcher','--runtime-image',runtime,'--dest',image_dir,'--vendor','JMeter MCP community','--description','Experimental local Apache JMeter MCP integration']
 args+=['--add-launcher','JMeter MCP Bridge='+str(bridge_cfg)]
 if system=='Darwin':args+=['--mac-package-identifier','io.github.bharathbk07.jmetermcp','--mac-package-name','JMeter MCP']
 run(tool('jpackage'),*args)
 print('Created native app image:',image,flush=True)
 if not a.image_only:package()
if __name__=='__main__':main()
